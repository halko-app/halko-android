// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import tv.halko.app.core.model.Artwork
import tv.halko.app.core.model.AudioInfo
import tv.halko.app.core.model.CastMember
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.MediaVersion
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.SubtitleInfo
import tv.halko.app.core.model.TitleDetails
import tv.halko.app.core.model.Trailer
import tv.halko.app.core.model.VideoRange
import tv.halko.app.core.model.WatchState
import tv.halko.app.core.model.audioBadge
import tv.halko.app.core.model.hdrBadge
import tv.halko.app.core.model.plainText
import tv.halko.app.provider.ArtworkSizes
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.Instant
import java.time.OffsetDateTime

/** Turns Jellyfin / Emby items into Halko's model. Image URLs need no sign-in on either server. */
internal class JellyfinMapper(
    private val source: SourceId,
    private val base: HttpUrl,
    private val sizes: ArtworkSizes,
) {
    fun type(raw: String?): MediaType = when (raw) {
        "Movie" -> MediaType.MOVIE
        "Series" -> MediaType.SHOW
        "Season" -> MediaType.SEASON
        "Episode" -> MediaType.EPISODE
        "BoxSet" -> MediaType.COLLECTION
        else -> MediaType.OTHER
    }

    fun library(i: JfItem): Library? {
        val type = when (i.collectionType) {
            "movies" -> MediaType.MOVIE
            "tvshows" -> MediaType.SHOW
            else -> return null // music, books, photos, live TV, playlists, collections
        }
        return Library(MediaRef(source, i.id), i.name ?: "Library", type)
    }

    fun item(i: JfItem): MediaItem {
        val type = type(i.type)
        val episode = type == MediaType.EPISODE
        val season = type == MediaType.SEASON
        val runtime = i.runTimeTicks?.div(TICKS_PER_MS)
        val user = i.userData
        val best = i.mediaSources.maxByOrNull { s -> s.video()?.let { (it.width ?: 0) * (it.height ?: 0) } ?: 0 }
        val video = best?.video()
        return MediaItem(
            ref = MediaRef(source, i.id),
            type = type,
            title = i.name ?: "Untitled",
            year = i.year,
            overview = plainText(i.overview)?.takeIf { it.isNotBlank() },
            artwork = artwork(i),
            externalIds = ids(i.providerIds),
            watchState = WatchState(
                watched = user?.played == true,
                positionMs = (user?.positionTicks ?: 0) / TICKS_PER_MS,
                durationMs = runtime,
                lastWatchedAtEpochMs = epochMs(user?.lastPlayed),
            ),
            showTitle = i.seriesName.takeIf { episode || season },
            seasonNumber = if (episode) i.seasonNumber else if (season) i.indexNumber else null,
            episodeNumber = if (episode) i.indexNumber else null,
            runtimeMs = runtime,
            contentRating = i.officialRating,
            addedAtEpochMs = epochMs(i.dateCreated),
            genres = i.genres,
            rating = i.communityRating?.takeIf { it > 0 },
            ratings = ratings(i),
            resolution = MediaVersion(width = video?.width ?: i.width, height = video?.height ?: i.height).resolutionLabel,
            showRef = if (episode || season) i.seriesId?.let { MediaRef(source, it) } else null,
            hdr = video?.let { hdrRaw(it) }?.let { hdrBadge(it) },
            audio = best?.audio()?.let { a -> audioBadgeFor(a) },
            subtitles = best?.streams?.any { it.type == "Subtitle" } == true,
            versionCount = (i.mediaSourceCount ?: i.mediaSources.size.takeIf { it > 0 }),
            showStatus = i.status?.takeIf { type == MediaType.SHOW },
            unwatchedCount = user?.unplayedCount?.takeIf { (type == MediaType.SHOW || season) && it > 0 },
        )
    }

    fun details(i: JfItem): TitleDetails = TitleDetails(
        ratings = ratings(i),
        genres = i.genres,
        studio = i.studios.firstNotNullOfOrNull { it.name },
        tagline = plainText(i.taglines.firstOrNull { it.isNotBlank() }),
        releaseDate = i.premiereDate?.take(10),
        directors = i.people.filter { it.type == "Director" }.mapNotNull { it.name },
        writers = i.people.filter { it.type == "Writer" }.mapNotNull { it.name },
        cast = i.people.filter { it.type == "Actor" || it.type == "GuestStar" }.mapNotNull { p ->
            p.name?.let { CastMember(it, p.role?.takeIf { r -> r.isNotBlank() }, p.id?.let { id -> p.imageTag?.let { tag -> image(id, "Primary", tag, sizes.photoWidth) } }) }
        },
        versions = i.mediaSources.map(::version),
        trailer = i.remoteTrailers.firstNotNullOfOrNull { youtubeId(it.url) }?.let { Trailer(youtubeId = it) },
    )

    fun version(s: JfMediaSource): MediaVersion {
        val v = s.video()
        return MediaVersion(
            label = s.name?.takeIf { it.isNotBlank() },
            width = v?.width,
            height = v?.height,
            videoCodec = v?.codec,
            videoRange = when (hdrBadge(v?.let { hdrRaw(it) })) {
                "DV" -> VideoRange.DOLBY_VISION
                "HDR10+" -> VideoRange.HDR10_PLUS
                "HDR10", "HDR" -> VideoRange.HDR10
                "HLG" -> VideoRange.HLG
                else -> VideoRange.SDR
            },
            frameRate = v?.frameRate?.let { "%.3f".format(it).trimEnd('0').trimEnd('.') },
            bitDepth = v?.bitDepth,
            container = s.container,
            bitrateKbps = s.bitrate?.div(1000)?.toInt(),
            sizeBytes = s.size,
            durationMs = s.runTimeTicks?.div(TICKS_PER_MS),
            audio = s.streams.filter { it.type == "Audio" }.map { AudioInfo(it.language, it.codec, it.channels, it.title) },
            subtitles = s.streams.filter { it.type == "Subtitle" }.map { SubtitleInfo(it.language, it.codec, it.forced, it.external) },
        )
    }

    /**
     * Community rating is TMDB's score with Jellyfin's and Emby's default metadata; critic rating is Rotten
     * Tomatoes (from OMDb).
     */
    fun ratings(i: JfItem): List<Rating> = listOfNotNull(
        i.communityRating?.takeIf { it > 0 }?.let { Rating(Rating.Source.TMDB, it.toFloat()) },
        i.criticRating?.takeIf { it > 0 }?.let { Rating(Rating.Source.RT_CRITIC, it.toFloat()) },
    )

    fun artwork(i: JfItem): Artwork {
        val type = type(i.type)
        val poster = when {
            type == MediaType.EPISODE || (type == MediaType.SEASON && i.imageTags["Primary"] == null) ->
                i.seriesId?.let { id -> i.seriesPrimaryTag?.let { image(id, "Primary", it, sizes.posterWidth) } }
            else -> i.imageTags["Primary"]?.let { image(i.id, "Primary", it, sizes.posterWidth) }
        } ?: i.imageTags["Primary"]?.takeIf { type != MediaType.EPISODE }?.let { image(i.id, "Primary", it, sizes.posterWidth) }
        val backdrop = i.backdropTags.firstOrNull()?.let { image(i.id, "Backdrop", it, sizes.backdropWidth, index = 0) }
            ?: i.parentBackdropItemId?.let { id -> i.parentBackdropTags.firstOrNull()?.let { image(id, "Backdrop", it, sizes.backdropWidth, index = 0) } }
        val thumb = when (type) {
            MediaType.EPISODE -> i.imageTags["Primary"]?.let { image(i.id, "Primary", it, sizes.thumbWidth) }
            else -> i.imageTags["Thumb"]?.let { image(i.id, "Thumb", it, sizes.thumbWidth) }
                ?: i.parentThumbItemId?.let { id -> i.parentThumbTag?.let { image(id, "Thumb", it, sizes.thumbWidth) } }
        } ?: backdrop
        val logo = i.imageTags["Logo"]?.let { image(i.id, "Logo", it, sizes.logoWidth) }
            ?: i.parentLogoItemId?.let { id -> i.parentLogoTag?.let { image(id, "Logo", it, sizes.logoWidth) } }
        return Artwork(poster = poster, backdrop = backdrop, thumb = thumb, logo = logo)
    }

    fun image(itemId: String, kind: String, tag: String, width: Int, index: Int? = null): String =
        base.newBuilder()
            .addPathSegment("Items").addPathSegment(itemId).addPathSegment("Images").addPathSegment(kind)
            .apply { if (index != null) addPathSegment(index.toString()) }
            .addQueryParameter("tag", tag)
            .addQueryParameter("maxWidth", width.toString())
            .addQueryParameter("quality", "90")
            .build().toString()

    companion object {
        fun ids(p: Map<String, String>): ExternalIds {
            fun get(key: String) = p.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value?.takeIf { it.isNotBlank() }
            return ExternalIds(imdb = get("Imdb"), tmdb = get("Tmdb")?.toLongOrNull(), tvdb = get("Tvdb")?.toLongOrNull())
        }

        fun epochMs(iso: String?): Long? = iso?.let {
            runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
                // Emby sends seven fractional digits and no zone in places.
                ?: runCatching { Instant.parse(it.substringBefore('.') + "Z").toEpochMilli() }.getOrNull()
        }

        /**
         * "https://www.youtube.com/watch?v=abc123XYZ_-", "https://youtu.be/abc123XYZ_-", or an /embed/ or /shorts/ address
         * → "abc123XYZ_-". An id shorter than six characters isn't one.
         * Only YouTube's own hosts: a "v=" on another site is not a YouTube video.
         */
        fun youtubeId(url: String?): String? {
            val text = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val u = (if ("://" in text) text else "https://$text").toHttpUrlOrNull() ?: return null
            val host = u.host.lowercase()
            val id = when {
                host == "youtu.be" -> u.pathSegments.firstOrNull()
                host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com") -> {
                    val segments = u.pathSegments
                    when (segments.firstOrNull()) {
                        "watch" -> u.queryParameter("v")
                        "embed", "shorts", "v", "live" -> segments.getOrNull(1)
                        else -> null
                    }
                }
                else -> null
            }
            return id?.takeIf { YOUTUBE_ID.matches(it) }
        }

        private val YOUTUBE_ID = Regex("[A-Za-z0-9_-]{6,}")

        fun hdrRaw(v: JfStream): String? = v.videoRangeType?.takeIf { it.isNotBlank() && it != "Unknown" } ?: v.videoRange

        fun audioBadgeFor(a: JfStream): String? {
            val title = listOfNotNull(a.displayTitle, a.title, a.profile).joinToString(" ").lowercase()
            if ("atmos" in title) return "Atmos"
            if ("dts:x" in title || "dts-x" in title) return "DTS:X"
            if (a.codec.equals("dts", true) && "ma" in title) return audioBadge("dts-hd ma", a.channels?.toString())
            return audioBadge(a.codec, a.channels?.toString())
        }
    }
}

internal fun JfMediaSource.video(): JfStream? = streams.firstOrNull { it.type == "Video" }
internal fun JfMediaSource.audio(): JfStream? = streams.firstOrNull { it.type == "Audio" }
