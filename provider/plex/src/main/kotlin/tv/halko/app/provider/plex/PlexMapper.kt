// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import okhttp3.HttpUrl
import tv.halko.app.core.model.Artwork
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.core.model.plainText

/** Converts Plex metadata into Halko's model. Image URLs carry the token so any image loader can fetch them. */
internal class PlexMapper(
    val source: SourceId,
    val base: HttpUrl,
    private val token: String,
    val sizes: tv.halko.app.provider.ArtworkSizes = tv.halko.app.provider.ArtworkSizes(),
) {
    fun item(m: PlexMetadata): MediaItem {
        val type = mediaType(m.type)
        val isEpisode = type == MediaType.EPISODE
        val isSeason = type == MediaType.SEASON
        val watched = when (type) {
            MediaType.SHOW, MediaType.SEASON ->
                m.leafCount != null && m.leafCount > 0 && m.viewedLeafCount == m.leafCount
            else -> (m.viewCount ?: 0) > 0
        }
        return MediaItem(
            ref = MediaRef(source, m.ratingKey),
            type = type,
            title = m.title,
            year = m.year,
            overview = plainText(m.summary),
            artwork = Artwork(
                // Episode cards use the show poster; the episode still is the thumb.
                poster = image(if (isEpisode) m.grandparentThumb ?: m.thumb else m.thumb, sizes.posterWidth, sizes.posterHeight),
                backdrop = image(m.art ?: m.grandparentArt, sizes.backdropWidth, sizes.backdropHeight),
                thumb = if (isEpisode) image(m.thumb, sizes.thumbWidth, sizes.thumbHeight) else null,
                // Logos keep their transparency only as PNG.
                logo = m.images.firstOrNull { it.type == "clearLogo" }?.url?.let { image(it, sizes.logoWidth, sizes.logoHeight, png = true) },
            ),
            externalIds = externalIds(m.guids.map { it.id }),
            watchState = WatchState(
                watched = watched,
                positionMs = m.viewOffset ?: 0,
                durationMs = m.duration,
                lastWatchedAtEpochMs = m.lastViewedAt?.times(1000),
            ),
            showTitle = when {
                isEpisode -> m.grandparentTitle
                isSeason -> m.parentTitle
                else -> null
            },
            seasonNumber = when {
                isEpisode -> m.parentIndex
                isSeason -> m.index
                else -> null
            },
            episodeNumber = if (isEpisode) m.index else null,
            showRef = when {
                isEpisode -> m.grandparentRatingKey
                isSeason -> m.parentRatingKey
                else -> null
            }?.let { MediaRef(source, it) },
            runtimeMs = m.duration,
            contentRating = m.contentRating,
            addedAtEpochMs = m.addedAt?.times(1000),
            genres = m.genres.map { it.tag }.filter { it.isNotBlank() },
            rating = (m.audienceRating ?: m.rating)?.takeIf { it > 0 },
            ratings = PlexDetails.ratings(m),
            resolution = m.media.maxByOrNull { (it.width ?: 0) * (it.height ?: 0) }
                ?.let { tv.halko.app.core.model.MediaVersion(width = it.width, height = it.height).resolutionLabel },
            edition = m.media.firstNotNullOfOrNull { it.editionTitle?.takeIf { t -> t.isNotBlank() } },
            hdr = hdr(m),
            audio = audio(m),
            // Streams come with item detail only; listings leave these out.
            subtitles = m.media.any { md -> md.parts.any { p -> p.streams.any { it.streamType == 3 } } },
            versionCount = m.media.size.takeIf { it > 0 },
            bitrateKbps = if (type == MediaType.MOVIE) m.media.mapNotNull { it.bitrate }.maxOrNull()?.takeIf { it > 0 } else null,
            unwatchedCount = if (type == MediaType.SHOW || type == MediaType.SEASON) {
                m.leafCount?.let { it - (m.viewedLeafCount ?: 0) }?.takeIf { it > 0 }
            } else null,
        )
    }

    /** From the best file's video stream (item detail); Plex listings don't carry it. */
    private fun hdr(m: PlexMetadata): String? {
        val video = best(m)?.parts?.firstOrNull()?.streams?.firstOrNull { it.streamType == 1 } ?: return null
        return if (video.dolbyVision) "DV" else tv.halko.app.core.model.hdrBadge(video.colorTrc)
    }

    /** Atmos and DTS:X from the audio stream's title when present, else the file's codec and channels. */
    private fun audio(m: PlexMetadata): String? {
        val media = best(m) ?: return null
        val stream = media.parts.firstOrNull()?.streams?.firstOrNull { it.streamType == 2 }
        val title = stream?.displayTitle?.lowercase().orEmpty()
        if ("atmos" in title) return "Atmos"
        if ("dts:x" in title || "dts-x" in title) return "DTS:X"
        return tv.halko.app.core.model.audioBadge(media.audioCodec ?: stream?.codec, (media.audioChannels ?: stream?.channels)?.toString())
    }

    private fun best(m: PlexMetadata): PlexMedia? = m.media.maxByOrNull { (it.width ?: 0) * (it.height ?: 0) }

    /** Server-side resized image, or null when Plex has no artwork. */
    fun image(path: String?, width: Int, height: Int, png: Boolean = false): String? {
        if (path.isNullOrBlank()) return null
        return base.newBuilder()
            .encodedPath("/photo/:/transcode")
            .addQueryParameter("width", width.toString())
            .addQueryParameter("height", height.toString())
            .addQueryParameter("minSize", "1")
            .addQueryParameter("upscale", "1")
            .addQueryParameter("url", path)
            .apply { if (png) addQueryParameter("format", "png") }
            .addQueryParameter("X-Plex-Token", token)
            .build()
            .toString()
    }

    companion object {
        fun mediaType(plexType: String): MediaType = when (plexType) {
            "movie" -> MediaType.MOVIE
            "show" -> MediaType.SHOW
            "season" -> MediaType.SEASON
            "episode" -> MediaType.EPISODE
            "collection" -> MediaType.COLLECTION
            else -> MediaType.OTHER
        }

        private val IMDB_ID = Regex("tt\\d+")

        /** A positive id written in digits only ("+7" and "-1" are not ids). */
        private fun number(value: String): Long? =
            value.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.toLongOrNull()?.takeIf { it > 0 }

        /** Parses Plex `Guid` entries such as `imdb://tt0111161`, `tmdb://278`, `tvdb://81189`. */
        fun externalIds(guids: List<String>): ExternalIds {
            var imdb: String? = null
            var tmdb: Long? = null
            var tvdb: Long? = null
            for (g in guids) {
                val scheme = g.substringBefore("://", missingDelimiterValue = "")
                val value = g.substringAfter("://")
                // An empty or malformed id is skipped, and never replaces a good one read before it.
                when (scheme) {
                    "imdb" -> value.takeIf { IMDB_ID.matches(it) }?.let { imdb = it }
                    "tmdb" -> number(value)?.let { tmdb = it }
                    "tvdb" -> number(value)?.let { tvdb = it }
                }
            }
            return ExternalIds(imdb = imdb, tmdb = tmdb, tvdb = tvdb)
        }
    }
}
