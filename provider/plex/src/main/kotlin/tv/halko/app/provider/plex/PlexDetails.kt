// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import tv.halko.app.core.model.AudioInfo
import tv.halko.app.core.model.CastMember
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaVersion
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.SubtitleInfo
import tv.halko.app.core.model.TitleDetails
import tv.halko.app.core.model.VideoRange
import tv.halko.app.core.model.plainText

/** Builds the title page details from Plex metadata. */
internal object PlexDetails {

    fun from(m: PlexMetadata, mapper: PlexMapper): TitleDetails = TitleDetails(
        ratings = ratings(m),
        genres = m.genres.map { it.tag }.filter { it.isNotBlank() },
        studio = m.studio,
        tagline = plainText(m.tagline),
        releaseDate = m.originallyAvailableAt,
        directors = m.directors.map { it.tag },
        writers = m.writers.map { it.tag },
        cast = m.roles.take(30).map { CastMember(it.tag, it.role, mapper.image(it.thumb, mapper.sizes.photoWidth, mapper.sizes.photoWidth) ?: it.thumb?.takeIf { t -> t.startsWith("http") }) },
        versions = m.media.map { version(it, m.editionTitle) },
        extras = m.extras?.metadata.orEmpty().map { e ->
            tv.halko.app.core.model.Extra(
                ref = MediaRef(mapper.source, e.ratingKey),
                title = e.title,
                kind = tv.halko.app.core.model.extraKindLabel(e.subtype),
                durationMs = e.duration ?: e.media.firstOrNull()?.duration,
                thumb = mapper.image(e.thumb ?: e.art, mapper.sizes.thumbWidth, mapper.sizes.thumbHeight),
            )
        },
    )

    /** Plex points at a title's trailer with primaryExtraKey; it plays like any other item. */
    fun trailer(m: PlexMetadata, source: tv.halko.app.core.model.SourceId): tv.halko.app.core.model.Trailer? =
        m.primaryExtraKey?.substringAfterLast('/')?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
            ?.let { tv.halko.app.core.model.Trailer(ref = MediaRef(source, it)) }

    /** Plex reports ratings per source in its Rating array, or as legacy critic/audience pairs. */
    fun ratings(m: PlexMetadata): List<Rating> {
        val fromArray = m.ratings.mapNotNull { r -> source(r.image, r.type)?.let { Rating(it, scale(it, r.value)) } }
        val legacy = listOfNotNull(
            m.rating?.let { v -> m.ratingImage?.let { source(it, "critic") }?.let { Rating(it, scale(it, v)) } },
            m.audienceRating?.let { v -> m.audienceRatingImage?.let { source(it, "audience") }?.let { Rating(it, scale(it, v)) } },
        )
        return (fromArray + legacy).distinctBy { it.source }.sortedBy { it.source.ordinal }
    }

    private fun source(image: String, type: String): Rating.Source? = when {
        image.startsWith("imdb://") -> Rating.Source.IMDB
        image.startsWith("rottentomatoes://") && type == "critic" -> Rating.Source.RT_CRITIC
        image.startsWith("rottentomatoes://") -> Rating.Source.RT_AUDIENCE
        image.startsWith("themoviedb://") -> Rating.Source.TMDB
        else -> null
    }

    /** Plex gives Rotten Tomatoes on a 0–10 scale; show it as a percentage. */
    private fun scale(source: Rating.Source, value: Double): Float =
        if (source.percent && value <= 10.0) (value * 10).toFloat() else value.toFloat()

    fun version(media: PlexMedia, edition: String?): MediaVersion {
        val streams = media.parts.flatMap { it.streams }
        val video = streams.firstOrNull { it.streamType == 1 }
        return MediaVersion(
            label = media.editionTitle ?: edition,
            width = media.width,
            height = media.height,
            videoCodec = media.videoCodec,
            videoRange = when {
                video?.dolbyVision == true -> VideoRange.DOLBY_VISION
                video?.colorTrc == "smpte2084" -> VideoRange.HDR10
                video?.colorTrc == "arib-std-b67" -> VideoRange.HLG
                else -> VideoRange.SDR
            },
            frameRate = media.videoFrameRate,
            bitDepth = video?.bitDepth,
            container = media.container,
            bitrateKbps = media.bitrate,
            sizeBytes = media.parts.mapNotNull { it.size }.sum().takeIf { it > 0 },
            durationMs = media.duration,
            audio = streams.filter { it.streamType == 2 }.map { AudioInfo(it.language ?: it.languageCode, it.codec, it.channels, it.title) },
            subtitles = streams.filter { it.streamType == 3 }.map { SubtitleInfo(it.language ?: it.languageCode, it.codec, it.forced, it.key != null) },
        )
    }
}
