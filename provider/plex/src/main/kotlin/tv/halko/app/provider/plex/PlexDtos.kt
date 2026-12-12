// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Plex responses. Server endpoints return JSON when sent `Accept: application/json`.
 * Plex is inconsistent about number vs string encoding, hence the lenient parser.
 */
internal val PlexJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

// plex.tv

@Serializable
internal data class PlexPin(
    val id: Long,
    val code: String,
    val authToken: String? = null,
    val expiresIn: Int? = null,
)

@Serializable
internal data class PlexResource(
    val name: String,
    val clientIdentifier: String,
    val provides: String = "",
    val owned: Boolean = false,
    val accessToken: String? = null,
    val connections: List<PlexConnection> = emptyList(),
) {
    val isServer: Boolean get() = provides.split(',').any { it.trim() == "server" }
}

@Serializable
data class PlexConnection(
    val protocol: String,
    val address: String,
    val port: Int,
    val uri: String,
    val local: Boolean = false,
    val relay: Boolean = false,
)

// Media server

@Serializable
internal data class PlexEnvelope(
    @SerialName("MediaContainer") val container: PlexContainer,
)

@Serializable
internal data class PlexContainer(
    val size: Int = 0,
    /** The server's own id, in the answer to `/identity`. */
    val machineIdentifier: String? = null,
    val totalSize: Int? = null,
    val offset: Int? = null,
    @SerialName("Directory") val directories: List<PlexDirectory> = emptyList(),
    @SerialName("Metadata") val metadata: List<PlexMetadata> = emptyList(),
    @SerialName("Hub") val hubs: List<PlexHub> = emptyList(),
)

@Serializable
internal data class PlexDirectory(
    val key: String,
    val title: String,
    val type: String = "",
    /** The library's metadata agent, such as an anime agent. */
    val agent: String? = null,
)

@Serializable
internal data class PlexHub(
    val hubIdentifier: String? = null,
    val key: String? = null,
    val title: String? = null,
    val type: String? = null,
    @SerialName("Metadata") val metadata: List<PlexMetadata> = emptyList(),
)

@Serializable
internal data class PlexMetadata(
    val ratingKey: String,
    /** The title's main extra (its trailer), e.g. "/library/metadata/123". */
    val primaryExtraKey: String? = null,
    val type: String = "",
    val title: String = "",
    val year: Int? = null,
    val summary: String? = null,
    val thumb: String? = null,
    val art: String? = null,
    val parentTitle: String? = null,
    val parentThumb: String? = null,
    val grandparentTitle: String? = null,
    val grandparentThumb: String? = null,
    val grandparentArt: String? = null,
    /** The user's own rating, 0–10. */
    val userRating: Double? = null,
    /** Theme tune paths, e.g. "/library/metadata/123/theme/1700000000". */
    val theme: String? = null,
    val parentTheme: String? = null,
    val grandparentTheme: String? = null,
    val grandparentRatingKey: String? = null,
    val parentRatingKey: String? = null,
    val parentIndex: Int? = null,
    val index: Int? = null,
    val duration: Long? = null,
    val viewOffset: Long? = null,
    val viewCount: Int? = null,
    /** Epoch seconds. */
    val lastViewedAt: Long? = null,
    /** Epoch seconds. */
    val addedAt: Long? = null,
    val contentRating: String? = null,
    val leafCount: Int? = null,
    /** Collections: how many titles they hold. */
    val childCount: Int? = null,
    /** Playlists: a server-made mosaic of the first titles. */
    val composite: String? = null,
    val viewedLeafCount: Int? = null,
    @SerialName("Guid") val guids: List<PlexGuid> = emptyList(),
    /** Extra artwork such as the clear logo (newer servers). */
    @SerialName("Image") val images: List<PlexImage> = emptyList(),
    @SerialName("Media") val media: List<PlexMedia> = emptyList(),
    @SerialName("Marker") val markers: List<PlexMarker> = emptyList(),
    /** Returned with includeChapters=1; offsets in milliseconds. */
    @SerialName("Chapter") val chapters: List<PlexChapter> = emptyList(),
    /** Returned with includeExtras=1. */
    @SerialName("Extras") val extras: PlexExtras? = null,
    /** On an extra: trailer, behindTheScenes, deletedScene, featurette, interview, sceneOrSample, short… */
    val subtype: String? = null,
    val tagline: String? = null,
    val studio: String? = null,
    val originallyAvailableAt: String? = null,
    val editionTitle: String? = null,
    /** Legacy single ratings (critic / audience) with their source in the image URI. */
    val rating: Double? = null,
    val ratingImage: String? = null,
    val audienceRating: Double? = null,
    val audienceRatingImage: String? = null,
    @SerialName("Rating") val ratings: List<PlexRating> = emptyList(),
    @SerialName("Genre") val genres: List<PlexTag> = emptyList(),
    @SerialName("Director") val directors: List<PlexTag> = emptyList(),
    @SerialName("Writer") val writers: List<PlexTag> = emptyList(),
    @SerialName("Role") val roles: List<PlexRole> = emptyList(),
)

/** e.g. image "imdb://image.rating", "rottentomatoes://image.rating.ripe"; type "critic" or "audience". */
@Serializable
internal data class PlexRating(val image: String = "", val value: Double = 0.0, val type: String = "")

@Serializable
internal data class PlexTag(val tag: String = "")

@Serializable
internal data class PlexRole(val tag: String = "", val role: String? = null, val thumb: String? = null)

@Serializable
internal data class PlexExtras(@SerialName("Metadata") val metadata: List<PlexMetadata> = emptyList())

@Serializable
internal data class PlexChapter(
    val tag: String? = null,
    val index: Int = 0,
    val startTimeOffset: Long = 0,
    val endTimeOffset: Long = 0,
    val thumb: String? = null,
)

/** Intro/credits markers (returned with includeMarkers=1); offsets in milliseconds. */
@Serializable
internal data class PlexMarker(
    val type: String = "",
    val startTimeOffset: Long = 0,
    val endTimeOffset: Long = 0,
)

@Serializable
internal data class PlexGuid(val id: String)

/** type is coverPoster, background, snapshot or clearLogo. */
@Serializable
internal data class PlexImage(val type: String = "", val url: String = "")

@Serializable
internal data class PlexMedia(
    val container: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val audioChannels: Int? = null,
    val bitrate: Int? = null,
    val width: Int? = null,
    val height: Int? = null,
    val videoFrameRate: String? = null,
    val duration: Long? = null,
    val editionTitle: String? = null,
    @SerialName("Part") val parts: List<PlexPart> = emptyList(),
)

@Serializable
internal data class PlexPart(
    val key: String,
    val id: Long? = null,
    /** "sd" when the server has made seek-bar previews (a BIF index) for this file. */
    val indexes: String? = null,
    val container: String? = null,
    val duration: Long? = null,
    val size: Long? = null,
    @SerialName("Stream") val streams: List<PlexStream> = emptyList(),
)

@Serializable
internal data class PlexStream(
    val id: Long,
    /** 1 video, 2 audio, 3 subtitle. */
    val streamType: Int,
    val codec: String? = null,
    val languageCode: String? = null,
    val displayTitle: String? = null,
    /** Present for external (sidecar) subtitles. */
    val key: String? = null,
    val language: String? = null,
    val title: String? = null,
    val channels: Int? = null,
    val forced: Boolean = false,
    /** The audio or subtitle track Plex plays by default. */
    val selected: Boolean = false,
    val bitDepth: Int? = null,
    val colorTrc: String? = null,
    @SerialName("DOVIPresent") val dolbyVision: Boolean = false,
    /** What a Dolby Vision file's base layer is without Dolby Vision: 0 none, 1 HDR10, 2 SDR, 4 HLG, 6 HDR10 (disc). */
    @SerialName("DOVIBLCompatID") val doviBaseLayer: Int? = null,
)
