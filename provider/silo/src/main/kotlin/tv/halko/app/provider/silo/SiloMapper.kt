// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.Artwork
import tv.halko.app.core.model.CalendarBadge
import tv.halko.app.core.model.CalendarEntry
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaGroup
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.core.model.plainText
import okhttp3.HttpUrl
import java.time.Instant

/** Converts Silo cards, seasons and episodes into Halko's model. */
internal class SiloMapper(val source: SourceId, private val base: HttpUrl) {

    fun item(c: CatalogItem): MediaItem {
        val type = mediaType(c.type)
        val isEpisode = type == MediaType.EPISODE
        val runtimeMs = c.runtime?.let { it * 60_000L }
        return MediaItem(
            ref = MediaRef(source, c.contentId),
            type = type,
            title = c.title,
            year = c.year,
            overview = plainText(c.overview),
            artwork = Artwork(
                // Episode cards use the series poster, as on the Silo apps.
                poster = image(if (isEpisode) c.seriesPosterUrl ?: c.posterUrl else c.posterUrl),
                backdrop = image(c.backdropUrl ?: c.seriesBackdropUrl),
                thumb = if (isEpisode) image(c.backdropUrl) else null,
                logo = image(c.logoUrl),
            ),
            externalIds = externalIds(c.imdbId, c.tmdbId, c.tvdbId),
            watchState = WatchState(
                watched = c.userState?.played == true,
                positionMs = c.positionSeconds?.let { (it * 1000).toLong() } ?: 0L,
                durationMs = c.durationSeconds?.let { (it * 1000).toLong() } ?: runtimeMs,
                lastWatchedAtEpochMs = c.progressUpdatedAt?.let(::parseInstant),
            ),
            showTitle = c.seriesTitle?.takeIf { type == MediaType.EPISODE || type == MediaType.SEASON },
            showRef = c.seriesId?.takeIf { type == MediaType.EPISODE || type == MediaType.SEASON }?.let { MediaRef(source, it) },
            seasonNumber = c.seasonNumber,
            episodeNumber = c.episodeNumber.takeIf { isEpisode },
            runtimeMs = runtimeMs,
            contentRating = c.contentRating?.takeIf { it.isNotBlank() },
            addedAtEpochMs = c.addedAt?.let(::parseInstant),
            genres = c.genres.filter { it.isNotBlank() },
            rating = (c.ratingImdb ?: c.ratingTmdb ?: c.ratingRtAudience?.let { it / 10.0 })?.takeIf { it > 0 },
            ratings = listOfNotNull(
                c.ratingImdb?.takeIf { it > 0 }?.let { Rating(Rating.Source.IMDB, it.toFloat()) },
                c.ratingRtCritic?.takeIf { it > 0 }?.let { Rating(Rating.Source.RT_CRITIC, it.toFloat()) },
                c.ratingRtAudience?.takeIf { it > 0 }?.let { Rating(Rating.Source.RT_AUDIENCE, it.toFloat()) },
                c.ratingTmdb?.takeIf { it > 0 }?.let { Rating(Rating.Source.TMDB, it.toFloat()) },
            ),
            resolution = c.overlaySummary?.resolution?.takeIf { it.isNotBlank() },
            edition = c.overlaySummary?.edition?.takeIf { it.isNotBlank() },
            hdr = tv.halko.app.core.model.hdrBadge(c.overlaySummary?.hdr),
            audio = tv.halko.app.core.model.audioBadge(c.overlaySummary?.audio, c.overlaySummary?.audioChannels),
            subtitles = c.overlaySummary?.multiSub == true,
            versionCount = c.versions.size.takeIf { it > 0 },
            bitrateKbps = c.sortMetrics?.bitrateKbps?.takeIf { type == MediaType.MOVIE && it > 0 },
            showStatus = c.showStatus?.takeIf { type == MediaType.SHOW && it.isNotBlank() },
            unwatchedCount = c.userState?.unplayedCount
                ?.takeIf { (type == MediaType.SHOW || type == MediaType.SEASON) && it > 0 && !c.userState.played },
        )
    }

    fun season(s: SiloSeason, showTitle: String?): MediaItem = MediaItem(
        ref = MediaRef(source, s.contentId),
        type = MediaType.SEASON,
        title = s.title.ifBlank { "Season ${s.seasonNumber}" },
        overview = plainText(s.overview),
        artwork = Artwork(poster = image(s.posterUrl)),
        watchState = WatchState(watched = s.userData?.played == true),
        unwatchedCount = s.userData?.unplayedCount?.takeIf { it > 0 && !s.userData.played },
        showTitle = showTitle,
        seasonNumber = s.seasonNumber,
    )

    fun episode(e: SiloEpisode, showTitle: String?): MediaItem {
        val runtimeMs = e.runtime.takeIf { it > 0 }?.let { it * 60_000L }
        return MediaItem(
            ref = MediaRef(source, e.contentId),
            type = MediaType.EPISODE,
            title = e.title,
            overview = plainText(e.overview),
            artwork = Artwork(thumb = image(e.stillUrl), backdrop = image(e.stillUrl)),
            externalIds = externalIds(e.imdbId, e.tmdbId, e.tvdbId),
            watchState = WatchState(
                watched = e.userData?.played == true,
                positionMs = e.userData?.positionSeconds?.let { (it * 1000).toLong() } ?: 0L,
                durationMs = e.userData?.durationSeconds?.let { (it * 1000).toLong() } ?: runtimeMs,
            ),
            showTitle = showTitle,
            seasonNumber = e.seasonNumber,
            episodeNumber = e.episodeNumber,
            runtimeMs = runtimeMs,
        )
    }

    /** A calendar event; season premieres open the season's first episode, as Silo lists them. */
    fun calendarEntry(e: SiloCalendarEvent, day: String): CalendarEntry {
        val film = e.type == "movie"
        val item = MediaItem(
            ref = MediaRef(source, e.contentId),
            type = if (film) MediaType.MOVIE else MediaType.EPISODE,
            title = if (film) e.title else e.episodeTitle ?: e.title,
            artwork = Artwork(poster = image(e.posterUrl)),
            watchState = WatchState(watched = e.watched),
            showTitle = e.title.takeUnless { film },
            seasonNumber = e.seasonNumber,
            episodeNumber = e.episodeNumber,
            showRef = e.seriesId?.let { MediaRef(source, it) },
        )
        val badges = e.badges.mapNotNull {
            when (it) {
                "series_premiere" -> CalendarBadge.SERIES_PREMIERE
                "season_premiere" -> CalendarBadge.SEASON_PREMIERE
                "finale" -> CalendarBadge.FINALE
                else -> null
            }
        }.toMutableSet()
        if (e.type == "season_premiere") badges += CalendarBadge.SEASON_PREMIERE
        val at = e.airAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
        return CalendarEntry(item, day.ifBlank { e.localAirDate }, at, badges)
    }

    /** Silo returns presigned URLs; relative ones are resolved against the server. */
    /** A card on a row of collections; null without a name. Personal ones are Halko's playlists. */
    fun collection(c: SectionCollection): MediaGroup? = c.title.takeIf { it.isNotBlank() }?.let { title ->
        MediaGroup(
            MediaRef(source, c.id),
            if (c.source == "user") MediaGroup.Kind.PLAYLIST else MediaGroup.Kind.COLLECTION,
            title,
            image(c.posterUrl),
            c.itemCount,
            c.libraryId,
        )
    }

    fun image(url: String?): String? {
        if (url.isNullOrBlank()) return null
        if (url.startsWith("http://") || url.startsWith("https://")) return url
        return base.resolve(url)?.toString()
    }

    companion object {
        fun mediaType(siloType: String): MediaType = when (siloType) {
            "movie" -> MediaType.MOVIE
            "series" -> MediaType.SHOW
            "season" -> MediaType.SEASON
            "episode" -> MediaType.EPISODE
            else -> MediaType.OTHER
        }

        /** Silo library types ("movies", "tv", …) to the item type they hold. */
        fun libraryType(siloLibraryType: String): MediaType = when (siloLibraryType.lowercase()) {
            "movies", "movie" -> MediaType.MOVIE
            "tv", "series", "shows", "tvshows" -> MediaType.SHOW
            else -> MediaType.OTHER
        }

        fun externalIds(imdb: String?, tmdb: String?, tvdb: String?) = ExternalIds(
            imdb = imdb?.takeIf { it.isNotBlank() },
            tmdb = tmdb?.toLongOrNull(),
            tvdb = tvdb?.toLongOrNull(),
        )

        fun parseInstant(value: String): Long? = runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()
    }
}
