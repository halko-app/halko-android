// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Jellyfin and Emby share this API shape (Jellyfin began as a fork of Emby). Only the fields Halko uses.

internal val JfJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = true
}

@Serializable
internal data class JfPublicInfo(
    @SerialName("ServerName") val serverName: String? = null,
    @SerialName("Version") val version: String? = null,
    @SerialName("ProductName") val productName: String? = null,
    @SerialName("Id") val id: String? = null,
)

@Serializable
internal data class JfAuthRequest(@SerialName("Username") val username: String, @SerialName("Pw") val password: String)

@Serializable
internal data class JfAuthResult(
    @SerialName("AccessToken") val accessToken: String,
    @SerialName("User") val user: JfUser,
    @SerialName("ServerId") val serverId: String? = null,
)

@Serializable
internal data class JfUser(@SerialName("Id") val id: String, @SerialName("Name") val name: String? = null)

/** A user read from the server, for the subtitle choices kept in their settings. */
@Serializable
internal data class JfUserSettings(@SerialName("Configuration") val configuration: JfUserConfiguration? = null)

@Serializable
internal data class JfUserConfiguration(
    /** Default, Always, OnlyForced, Smart or None. */
    @SerialName("SubtitleMode") val subtitleMode: String? = null,
    @SerialName("SubtitleLanguagePreference") val subtitleLanguage: String? = null,
)

@Serializable
internal data class JfRecommendation(
    @SerialName("Items") val items: List<JfItem> = emptyList(),
    @SerialName("RecommendationType") val type: String? = null,
    @SerialName("BaselineItemName") val baseline: String? = null,
    @SerialName("CategoryId") val categoryId: String? = null,
)

/** "Because you watched Heat"; null for a kind Halko doesn't know or one without its film or person. */
internal fun recommendationTitle(r: JfRecommendation): String? {
    val name = r.baseline?.takeIf { it.isNotBlank() } ?: return null
    return when (r.type) {
        "SimilarToRecentlyPlayed" -> "Because you watched $name"
        "SimilarToLikedItem" -> "Because you liked $name"
        "HasDirectorFromRecentlyPlayed", "HasLikedDirector" -> "Directed by $name"
        "HasActorFromRecentlyPlayed", "HasLikedActor" -> "Starring $name"
        else -> null
    }
}

@Serializable
internal data class JfItems(
    @SerialName("Items") val items: List<JfItem> = emptyList(),
    @SerialName("TotalRecordCount") val total: Int? = null,
)

@Serializable
internal data class JfUserData(
    @SerialName("Played") val played: Boolean = false,
    @SerialName("PlaybackPositionTicks") val positionTicks: Long = 0,
    @SerialName("LastPlayedDate") val lastPlayed: String? = null,
    @SerialName("UnplayedItemCount") val unplayedCount: Int? = null,
    @SerialName("IsFavorite") val favourite: Boolean = false,
)

@Serializable
internal data class JfItem(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String? = null,
    @SerialName("Type") val type: String? = null,
    @SerialName("CollectionType") val collectionType: String? = null,
    @SerialName("ProductionYear") val year: Int? = null,
    @SerialName("PremiereDate") val premiereDate: String? = null,
    @SerialName("Overview") val overview: String? = null,
    @SerialName("Taglines") val taglines: List<String> = emptyList(),
    @SerialName("OfficialRating") val officialRating: String? = null,
    @SerialName("CommunityRating") val communityRating: Double? = null,
    @SerialName("CriticRating") val criticRating: Double? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("DateCreated") val dateCreated: String? = null,
    @SerialName("Genres") val genres: List<String> = emptyList(),
    @SerialName("Studios") val studios: List<JfNamed> = emptyList(),
    @SerialName("People") val people: List<JfPerson> = emptyList(),
    @SerialName("ProviderIds") val providerIds: Map<String, String> = emptyMap(),
    @SerialName("UserData") val userData: JfUserData? = null,
    @SerialName("Status") val status: String? = null,
    @SerialName("Width") val width: Int? = null,
    @SerialName("Height") val height: Int? = null,
    @SerialName("MediaSourceCount") val mediaSourceCount: Int? = null,
    @SerialName("ChildCount") val childCount: Int? = null,
    // Episodes and seasons
    @SerialName("SeriesId") val seriesId: String? = null,
    @SerialName("SeriesName") val seriesName: String? = null,
    @SerialName("SeasonId") val seasonId: String? = null,
    @SerialName("ParentIndexNumber") val seasonNumber: Int? = null,
    @SerialName("IndexNumber") val indexNumber: Int? = null,
    // Artwork
    @SerialName("ImageTags") val imageTags: Map<String, String> = emptyMap(),
    @SerialName("BackdropImageTags") val backdropTags: List<String> = emptyList(),
    @SerialName("SeriesPrimaryImageTag") val seriesPrimaryTag: String? = null,
    @SerialName("ParentBackdropItemId") val parentBackdropItemId: String? = null,
    @SerialName("ParentBackdropImageTags") val parentBackdropTags: List<String> = emptyList(),
    @SerialName("ParentLogoItemId") val parentLogoItemId: String? = null,
    @SerialName("ParentLogoImageTag") val parentLogoTag: String? = null,
    @SerialName("ParentThumbItemId") val parentThumbItemId: String? = null,
    @SerialName("ParentThumbImageTag") val parentThumbTag: String? = null,
    @SerialName("MediaSources") val mediaSources: List<JfMediaSource> = emptyList(),
    @SerialName("Chapters") val chapters: List<JfChapter> = emptyList(),
    @SerialName("RemoteTrailers") val remoteTrailers: List<JfUrl> = emptyList(),
    @SerialName("LocalTrailerCount") val localTrailerCount: Int? = null,
    @SerialName("ExtraType") val extraType: String? = null,
    @SerialName("MediaType") val mediaType: String? = null,
    @SerialName("ParentId") val parentId: String? = null,
    /** Jellyfin 10.9+: media source id → tile width → sheet layout. */
    @SerialName("Trickplay") val trickplay: Map<String, Map<String, JfTrickplay>> = emptyMap(),
)

@Serializable
internal data class JfTrickplay(
    @SerialName("Width") val width: Int = 0,
    @SerialName("Height") val height: Int = 0,
    @SerialName("TileWidth") val tileWidth: Int = 0,
    @SerialName("TileHeight") val tileHeight: Int = 0,
    @SerialName("ThumbnailCount") val count: Int = 0,
    @SerialName("Interval") val intervalMs: Long = 0,
)

@Serializable
internal data class JfNamed(@SerialName("Name") val name: String? = null, @SerialName("Id") val id: String? = null)

@Serializable
internal data class JfUrl(@SerialName("Url") val url: String? = null, @SerialName("Name") val name: String? = null)

@Serializable
internal data class JfPerson(
    @SerialName("Name") val name: String? = null,
    @SerialName("Id") val id: String? = null,
    @SerialName("Role") val role: String? = null,
    @SerialName("Type") val type: String? = null,
    @SerialName("PrimaryImageTag") val imageTag: String? = null,
)

@Serializable
internal data class JfChapter(
    @SerialName("StartPositionTicks") val startTicks: Long = 0,
    @SerialName("Name") val name: String? = null,
    @SerialName("ImageTag") val imageTag: String? = null,
    /** Emby 4.9: IntroStart, IntroEnd, CreditsStart… */
    @SerialName("MarkerType") val markerType: String? = null,
)

@Serializable
internal data class JfMediaSource(
    @SerialName("Id") val id: String? = null,
    @SerialName("Name") val name: String? = null,
    @SerialName("Container") val container: String? = null,
    @SerialName("Size") val size: Long? = null,
    @SerialName("Bitrate") val bitrate: Long? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("MediaStreams") val streams: List<JfStream> = emptyList(),
    @SerialName("SupportsDirectPlay") val supportsDirectPlay: Boolean = false,
    @SerialName("SupportsDirectStream") val supportsDirectStream: Boolean = false,
    @SerialName("TranscodingUrl") val transcodingUrl: String? = null,
)

@Serializable
internal data class JfStream(
    @SerialName("Index") val index: Int = 0,
    @SerialName("Type") val type: String? = null,
    @SerialName("Codec") val codec: String? = null,
    @SerialName("Language") val language: String? = null,
    @SerialName("Title") val title: String? = null,
    @SerialName("DisplayTitle") val displayTitle: String? = null,
    @SerialName("Channels") val channels: Int? = null,
    @SerialName("Profile") val profile: String? = null,
    @SerialName("Width") val width: Int? = null,
    @SerialName("Height") val height: Int? = null,
    @SerialName("BitDepth") val bitDepth: Int? = null,
    @SerialName("RealFrameRate") val frameRate: Double? = null,
    @SerialName("VideoRange") val videoRange: String? = null,
    @SerialName("VideoRangeType") val videoRangeType: String? = null,
    @SerialName("IsForced") val forced: Boolean = false,
    @SerialName("IsDefault") val isDefault: Boolean = false,
    @SerialName("IsExternal") val external: Boolean = false,
    @SerialName("IsTextSubtitleStream") val textSubtitle: Boolean = false,
    @SerialName("DeliveryMethod") val deliveryMethod: String? = null,
    @SerialName("DeliveryUrl") val deliveryUrl: String? = null,
)

@Serializable
internal data class JfPlaybackInfo(
    @SerialName("MediaSources") val mediaSources: List<JfMediaSource> = emptyList(),
    @SerialName("PlaySessionId") val playSessionId: String? = null,
    @SerialName("ErrorCode") val errorCode: String? = null,
)

@Serializable
internal data class JfSegments(@SerialName("Items") val items: List<JfSegment> = emptyList())

/** Jellyfin 10.10+ media segments (intro, outro, recap…), from the server or a plugin. */
@Serializable
internal data class JfSegment(
    @SerialName("Type") val type: String? = null,
    @SerialName("StartTicks") val startTicks: Long = 0,
    @SerialName("EndTicks") val endTicks: Long = 0,
)

internal const val TICKS_PER_MS = 10_000L
