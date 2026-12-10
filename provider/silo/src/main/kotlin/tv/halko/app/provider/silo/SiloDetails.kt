// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import tv.halko.app.core.model.AudioInfo
import tv.halko.app.core.model.CastMember
import tv.halko.app.core.model.MediaVersion
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.SubtitleInfo
import tv.halko.app.core.model.TitleDetails
import tv.halko.app.core.model.VideoRange
import tv.halko.app.core.model.plainText

/** Title page details from Silo's item detail. */
internal object SiloDetails {

    fun from(d: CatalogItem, mapper: SiloMapper): TitleDetails = TitleDetails(
        ratings = listOfNotNull(
            d.ratingImdb?.takeIf { it > 0 }?.let { Rating(Rating.Source.IMDB, it.toFloat()) },
            d.ratingRtCritic?.takeIf { it > 0 }?.let { Rating(Rating.Source.RT_CRITIC, it.toFloat()) },
            d.ratingRtAudience?.takeIf { it > 0 }?.let { Rating(Rating.Source.RT_AUDIENCE, it.toFloat()) },
            d.ratingTmdb?.takeIf { it > 0 }?.let { Rating(Rating.Source.TMDB, it.toFloat()) },
        ),
        genres = d.genres,
        studio = d.studios.firstOrNull(),
        tagline = plainText(d.tagline)?.takeIf { it.isNotBlank() },
        releaseDate = d.releaseDate,
        directors = d.crew.filter { it.job.equals("Director", ignoreCase = true) }.map { it.name },
        writers = d.crew.filter { it.job.contains("Writ", ignoreCase = true) || it.job.equals("Screenplay", ignoreCase = true) }.map { it.name }.distinct(),
        cast = d.cast.take(30).map { CastMember(it.name, it.character?.takeIf { c -> c.isNotBlank() }, mapper.image(it.photoUrl)) },
        versions = d.versions.map(::version),
        extras = d.extras.map { e ->
            tv.halko.app.core.model.Extra(
                ref = tv.halko.app.core.model.MediaRef(mapper.source, e.contentId),
                title = e.title?.takeIf { it.isNotBlank() } ?: tv.halko.app.core.model.extraKindLabel(e.kind) ?: "Extra",
                kind = tv.halko.app.core.model.extraKindLabel(e.kind),
                durationMs = e.durationSeconds?.takeIf { it > 0 }?.let { it * 1000L },
                thumb = mapper.image(e.stillUrl),
            )
        },
    )

    /** Chapters in order; Silo's are in source seconds, the timeline the player works in. */
    fun chapters(v: FileVersion?, image: (String?) -> String?): List<tv.halko.app.provider.Chapter> =
        v?.chapters.orEmpty().sortedBy { it.startSeconds }.mapIndexed { i, c ->
            tv.halko.app.provider.Chapter(
                title = c.title.takeIf { it.isNotBlank() } ?: "Chapter ${i + 1}",
                startMs = (c.startSeconds * 1000).toLong(),
                endMs = (c.endSeconds * 1000).toLong(),
                thumb = image(c.thumbnailUrl),
            )
        }

    /** A trailer on the server first, then a YouTube one; Silo lists videos trailers-first, official first. */
    fun trailer(d: CatalogItem, source: tv.halko.app.core.model.SourceId): tv.halko.app.core.model.Trailer? {
        val local = d.extras.firstOrNull { it.kind.equals("trailer", true) } ?: d.extras.firstOrNull { it.kind.equals("teaser", true) }
        if (local != null) return tv.halko.app.core.model.Trailer(ref = tv.halko.app.core.model.MediaRef(source, local.contentId))
        val youtube = d.videos.filter { it.site.equals("YouTube", true) && it.siteKey.isNotBlank() }
        val pick = youtube.firstOrNull { it.kind.equals("Trailer", true) } ?: youtube.firstOrNull { it.kind.equals("Teaser", true) }
        return pick?.let { tv.halko.app.core.model.Trailer(youtubeId = it.siteKey) }
    }

    fun version(v: FileVersion): MediaVersion {
        val video = v.videoTracks.firstOrNull()
        return MediaVersion(
            label = v.editionRaw?.takeIf { it.isNotBlank() },
            width = video?.width,
            height = video?.height ?: heightFor(v.resolution),
            videoCodec = v.codecVideo,
            videoRange = range(video, v.hdr),
            frameRate = video?.frameRate?.let(::fps),
            bitDepth = video?.bitDepth,
            container = v.container,
            bitrateKbps = v.bitrate,
            sizeBytes = v.fileSize,
            durationMs = v.duration?.times(1000),
            audio = v.audioTracks.map { AudioInfo(it.language?.takeIf { l -> l != "und" }, it.codec, it.channels, it.title) },
            subtitles = v.subtitleTracks.map { SubtitleInfo(it.language?.takeIf { l -> l != "und" }, it.codec, it.forced, it.external) },
        )
    }

    private fun range(video: SiloVideoTrack?, hdr: Boolean): VideoRange {
        val type = video?.videoRangeType?.lowercase().orEmpty()
        return when {
            video?.dvProfile != null || "dovi" in type || "dolby" in type -> VideoRange.DOLBY_VISION
            video?.hdr10Plus == true || "hdr10+" in type || "hdr10plus" in type -> VideoRange.HDR10_PLUS
            "hlg" in type -> VideoRange.HLG
            hdr || "hdr" in type -> VideoRange.HDR10
            else -> VideoRange.SDR
        }
    }

    private fun heightFor(resolution: String?): Int? = when (resolution?.lowercase()) {
        "2160p", "4k" -> 2160
        "1080p" -> 1080
        "720p" -> 720
        "480p", "sd" -> 480
        else -> null
    }

    /** "24000/1001" → "23.976". */
    internal fun fps(value: String): String {
        val parts = value.split('/')
        val n = parts.getOrNull(0)?.toDoubleOrNull() ?: return value
        val d = parts.getOrNull(1)?.toDoubleOrNull() ?: 1.0
        return "%.3f".format(n / d).trimEnd('0').trimEnd('.')
    }
}
