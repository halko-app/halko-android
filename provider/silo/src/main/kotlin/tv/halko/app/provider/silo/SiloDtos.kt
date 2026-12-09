// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy

/**
 * Silo native API (/api/v2) wire types: the subset Halko uses. Field names follow the
 * server's snake_case; the published OpenAPI document is the reference.
 */
@OptIn(ExperimentalSerializationApi::class)
internal val SiloJson = Json {
    ignoreUnknownKeys = true
    // Some opaque ids are numeric on the wire.
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = true
    namingStrategy = JsonNamingStrategy.SnakeCase
}

// Auth

@Serializable
internal data class DeviceStartBody(val deviceName: String, val devicePlatform: String)

@Serializable
internal data class DeviceStart(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresIn: Int = 900,
    val interval: Int = 5,
)

@Serializable
internal data class DevicePollBody(val deviceCode: String)

@Serializable
internal data class DevicePoll(
    val status: String,
    val pollAfter: Int = 5,
    val tokens: Tokens? = null,
)

@Serializable
internal data class Tokens(val accessToken: String, val refreshToken: String, val expiresIn: Long = 0)

@Serializable
internal data class RefreshBody(val refreshToken: String)

/** GET /images/capabilities: the per-slot width parameters (slot to parameter name), on servers that take them. */
@Serializable
internal data class ImageCapabilities(
    @kotlinx.serialization.SerialName("slot_width_params") val slotWidthParams: Map<String, String> = emptyMap(),
)

@Serializable
internal data class Branding(@kotlinx.serialization.SerialName("server_name") val serverName: String? = null)

@Serializable
internal data class SystemInfo(val serverVersion: String = "", val apiMajor: Int = 0)

@Serializable
internal data class ProfileList(val items: List<SiloProfile> = emptyList())

@Serializable
internal data class SiloProfile(
    val id: String,
    val name: String,
    val hasPin: Boolean = false,
    val isPrimary: Boolean = false,
)

// Catalog

@Serializable
internal data class LibraryList(val items: List<SiloLibrary> = emptyList())

@Serializable
internal data class SiloLibrary(val id: String, val name: String, val type: String = "")

@Serializable
internal data class PageInfo(val hasMore: Boolean = false, val nextCursor: String? = null)

/** Catalog browse, watchlist and recommendation collections all share this shape. */
@Serializable
internal data class CardPage(val items: List<CatalogItem> = emptyList(), val page: PageInfo? = null)

@Serializable
internal data class SectionList(val sections: List<Section> = emptyList())

@Serializable
internal data class Section(
    val id: String,
    val sectionType: String,
    val title: String = "",
    val items: List<CatalogItem> = emptyList(),
    val hidden: Boolean = false,
    /** A row of collections (collection_posters): its cards, with [items] empty. */
    val collections: List<SectionCollection> = emptyList(),
)

/** One collection on a row of collections; [source] is library (a server collection) or user (a personal one). */
@Serializable
internal data class SectionCollection(
    val id: String,
    val source: String = "library",
    val title: String = "",
    val posterUrl: String? = null,
    val itemCount: Int? = null,
    val libraryId: String? = null,
)

/** The subtitle track the profile last chose. */
@Serializable
internal data class SubtitleSignature(
    val language: String? = null,
    val label: String? = null,
    val forced: Boolean = false,
    val hearingImpaired: Boolean = false,
)

@Serializable
internal data class SiloSortMetrics(
    /** The title's largest file; sent in a listing sorted by bitrate. */
    val bitrateKbps: Int? = null,
)

/** A catalog card; item detail is a superset and decodes into the same type. */
@Serializable
internal data class CatalogItem(
    val contentId: String,
    /** Detail only: theme tunes for the title (a series' for its seasons and episodes). */
    val themes: ThemeSongSet? = null,
    /** For a series or season: the episode the viewer's Play button starts. */
    val playContentId: String? = null,
    val type: String,
    val title: String = "",
    val year: Int? = null,
    val overview: String? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val seriesPosterUrl: String? = null,
    val seriesBackdropUrl: String? = null,
    val logoUrl: String? = null,
    val seriesTitle: String? = null,
    val seriesId: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    /** Minutes. */
    val runtime: Int? = null,
    val positionSeconds: Double? = null,
    val durationSeconds: Double? = null,
    val progressUpdatedAt: String? = null,
    /** On a Continue Watching card: in_progress, or next_up for a show's next episode shown in that row. */
    val itemSource: String? = null,
    val addedAt: String? = null,
    val contentRating: String? = null,
    val imdbId: String? = null,
    val tmdbId: String? = null,
    val tvdbId: String? = null,
    val userState: UserState? = null,
    /** Series only: returning, in_production, upcoming, ended or cancelled. */
    val showStatus: String? = null,
    /** Playable files; present on item detail. */
    val versions: List<FileVersion> = emptyList(),
    /** Detail only: what the profile's subtitle preferences (with the series' and library's) resolve to. */
    val effectiveSubtitleLanguage: String? = null,
    val effectiveSubtitleMode: String? = null,
    val effectiveShowForcedSubtitles: Boolean? = null,
    val effectiveSubtitleTrackSignature: SubtitleSignature? = null,
    /** Technical badges of the best file, on cards and detail. */
    val overlaySummary: SiloOverlay? = null,
    /** What a sorted listing sorted on. */
    val sortMetrics: SiloSortMetrics? = null,
    val ratingImdb: Double? = null,
    val ratingRtCritic: Int? = null,
    val ratingRtAudience: Int? = null,
    val ratingTmdb: Double? = null,
    val genres: List<String> = emptyList(),
    val studios: List<String> = emptyList(),
    val tagline: String? = null,
    val releaseDate: String? = null,
    val cast: List<SiloCast> = emptyList(),
    val crew: List<SiloCrew> = emptyList(),
    /** Segments in seconds on the source timeline; present on item detail. */
    val intro: SiloMarker? = null,
    val recap: SiloMarker? = null,
    val credits: SiloMarker? = null,
    /** Trailers and featurettes on the server, playable by their content id; present on item detail. */
    val extras: List<SiloExtra> = emptyList(),
    /** Trailers on video sites (YouTube), best first; present on item detail. */
    val videos: List<SiloVideo> = emptyList(),
)

@Serializable
internal data class SiloExtra(
    val contentId: String,
    val kind: String = "",
    val title: String? = null,
    val durationSeconds: Int? = null,
    /** 16:9 still, presigned and short-lived. */
    val stillUrl: String? = null,
)

@Serializable
internal data class SiloChapter(
    val index: Int = 0,
    val title: String = "",
    val startSeconds: Double = 0.0,
    val endSeconds: Double = 0.0,
    val thumbnailUrl: String? = null,
)

@Serializable
internal data class SiloVideo(val kind: String = "", val site: String = "", val siteKey: String = "", val isOfficial: Boolean = false)

@Serializable
internal data class SiloMarker(val start: Double, val end: Double)

@Serializable
internal data class FileVersion(
    val fileId: String,
    val resolution: String? = null,
    val codecVideo: String? = null,
    val codecAudio: String? = null,
    val hdr: Boolean = false,
    val container: String? = null,
    val fileSize: Long? = null,
    /** Seconds. */
    val duration: Long? = null,
    /** Kbps. */
    val bitrate: Int? = null,
    val editionRaw: String? = null,
    val videoTracks: List<SiloVideoTrack> = emptyList(),
    val audioTracks: List<SiloAudioTrack> = emptyList(),
    val subtitleTracks: List<SiloSubtitleTrack> = emptyList(),
    /** Seconds on the source timeline. */
    val chapters: List<SiloChapter> = emptyList(),
)

@Serializable
internal data class SiloVideoTrack(
    val width: Int? = null,
    val height: Int? = null,
    val frameRate: String? = null,
    val bitDepth: Int? = null,
    val videoRangeType: String? = null,
    val hdr10Plus: Boolean = false,
    val dvProfile: Int? = null,
)

@Serializable
internal data class SiloAudioTrack(val language: String? = null, val codec: String? = null, val channels: Int? = null, val title: String? = null)

@Serializable
internal data class SiloSubtitleTrack(val language: String? = null, val codec: String? = null, val forced: Boolean = false, val external: Boolean = false)

@Serializable
internal data class SiloCast(val name: String, val character: String? = null, val photoUrl: String? = null)

@Serializable
internal data class SiloCrew(val name: String, val job: String = "")

@Serializable
internal data class UserState(
    val played: Boolean = false,
    /** Series and seasons the viewer hasn't finished: episodes still unwatched. */
    val unplayedCount: Int? = null,
)

@Serializable
internal data class SeasonList(val items: List<SiloSeason> = emptyList())

@Serializable
internal data class SiloSeason(
    val contentId: String,
    val seasonNumber: Int,
    val title: String = "",
    val episodeCount: Int = 0,
    val overview: String? = null,
    val posterUrl: String? = null,
    val userData: WatchRollup? = null,
)

@Serializable
internal data class EpisodeList(val items: List<SiloEpisode> = emptyList())

@Serializable
internal data class SiloEpisode(
    val contentId: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String = "",
    /** Minutes. */
    val runtime: Int = 0,
    val overview: String? = null,
    val stillUrl: String? = null,
    val imdbId: String? = null,
    val tmdbId: String? = null,
    val tvdbId: String? = null,
    val userData: WatchRollup? = null,
)

@Serializable
internal data class WatchRollup(
    val played: Boolean = false,
    val unplayedCount: Int? = null,
    val positionSeconds: Double? = null,
    val durationSeconds: Double? = null,
)

@Serializable
internal data class PinCheck(val pin: String)

@Serializable
internal data class PinVerification(val valid: Boolean = false, val profileToken: String? = null)

/** A library's Collections tab; only the full collection list is read. */
@Serializable
internal data class LibraryCollectionTab(val collections: List<SiloCollection> = emptyList())

@Serializable
internal data class SiloCollection(val id: String, val title: String = "", val posterUrl: String? = null, val itemCount: Int? = null)

/** The profile's personal collections (Halko shows them as playlists). */
@Serializable
internal data class PersonalCollectionList(val items: List<SiloPersonalCollection> = emptyList())

@Serializable
internal data class SiloPersonalCollection(val id: String, val name: String = "", val posterUrl: String? = null, val itemCount: Int? = null)

/** A movie's box set (a TMDB collection) with its movies in the library. */
@Serializable
internal data class ItemBoxSet(val boxSet: BoxSetDetail? = null)

@Serializable
internal data class BoxSetDetail(val title: String = "", val items: List<CatalogItem> = emptyList())

/** GET /api/v2/watch/{id}/trickplay: a file's seek-bar previews as sprite sheets. */
@Serializable
internal data class SiloTrickplay(
    val intervalMs: Long = 0,
    val thumbnailWidth: Int = 0,
    val thumbnailHeight: Int = 0,
    val tileColumns: Int = 0,
    val tileRows: Int = 0,
    val thumbnailCount: Int = 0,
    val sheets: List<SiloTrickplaySheet> = emptyList(),
)

@Serializable
internal data class SiloTrickplaySheet(val index: Int, val url: String)

/** getWatchlistMembership: whether one item is on the profile's watchlist. */
@Serializable
internal data class ListMembership(val isMember: Boolean = false)

@Serializable
internal data class SiloOverlay(
    val resolution: String? = null,
    val hdr: String? = null,
    val audio: String? = null,
    val audioChannels: String? = null,
    val edition: String? = null,
    val multiSub: Boolean = false,
)

/** getRating / setRating body: 1–10. */
@Serializable
internal data class RatingEntry(val rating: Int)

/** listCatalogItemCollections: the "Also in" collections. */
@Serializable
internal data class ItemCollections(val items: List<ItemCollectionCard> = emptyList())

@Serializable
internal data class ItemCollectionCard(
    val id: String,
    /** library (a server collection) or user (a personal one). */
    val source: String = "library",
    val title: String = "",
    val posterUrl: String? = null,
    val itemCount: Int? = null,
    val libraryId: String? = null,
)

@Serializable
internal data class ThemeSongSet(val ownerId: String = "", val items: List<ThemeSong> = emptyList())

@Serializable
internal data class ThemeSong(val id: String, val title: String = "", val durationSeconds: Int = 0)

/** createThemeSongPlayback body: what the client decodes, so Silo sends the original or converts to AAC. */
@Serializable
internal data class ThemePlaybackRequest(val acceptedFormats: List<ThemeAudioFormat>)

@Serializable
internal data class ThemeAudioFormat(val container: String, val audioCodec: String = "")

@Serializable
internal data class ThemePlayback(val url: String)

/** dismissHomeItem body: the card's progress time for Continue Watching, its show for Next Up. */
@Serializable
internal data class HomeDismissal(val progressUpdatedAt: String? = null, val seriesId: String? = null)

/** getCalendar: the window's days, ascending; days without events are absent. */
@Serializable
internal data class SiloCalendar(val events: List<SiloCalendarDay> = emptyList())

@Serializable
internal data class SiloCalendarDay(val date: String = "", val items: List<SiloCalendarEvent> = emptyList())

/** One airing or release: type is movie, episode or season_premiere. */
@Serializable
internal data class SiloCalendarEvent(
    val contentId: String = "",
    val type: String = "",
    val title: String = "",
    val episodeTitle: String? = null,
    val seriesId: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val airAt: String? = null,
    val localAirDate: String = "",
    val posterUrl: String? = null,
    val watched: Boolean = false,
    val badges: List<String> = emptyList(),
)

/** getForYouMain and each listForYouRows entry: a titled row of cards. */
@Serializable
internal data class RecommendationRow(
    val type: String = "",
    val title: String = "",
    val key: String? = null,
    val items: List<CatalogItem> = emptyList(),
)

@Serializable
internal data class RecommendationRowList(val items: List<RecommendationRow> = emptyList())

/** getSubtitleProviderStatus: whether the server can search subtitle providers. */
@Serializable
internal data class SubtitleProviderStatus(val enabled: Boolean = false, val providers: List<String> = emptyList())

@Serializable
internal data class SubtitleSearchBody(val mediaFileId: String, val languages: List<String>)

@Serializable
internal data class SubtitleSearchResults(val results: List<SiloSubtitleResult> = emptyList(), val warnings: List<String> = emptyList())

@Serializable
internal data class SiloSubtitleResult(
    val id: String = "",
    val provider: String = "",
    val language: String = "",
    val releaseName: String = "",
    val format: String = "",
    val score: Double = 0.0,
    val downloads: Int = 0,
    val hearingImpaired: Boolean = false,
)

@Serializable
internal data class SubtitleDownloadBody(
    val mediaFileId: String,
    val provider: String,
    val subtitleId: String,
    val language: String,
    val releaseName: String,
    val score: Double,
    val hearingImpaired: Boolean,
)

@Serializable
internal data class SubtitleDownloadResult(val subtitle: StoredSubtitleRef = StoredSubtitleRef())

@Serializable
internal data class StoredSubtitleRef(val id: String = "")

/** A capability document: `state` is available, disabled, not_configured or unsupported. */
@Serializable
internal data class SiloCapability(val state: String = "", val allowed: Boolean? = null) {
    val usable: Boolean get() = state == "available" && allowed != false
}

@Serializable
internal data class RequestMediaState(val state: String? = null, val requestable: Boolean = false, val reason: String? = null)

@Serializable
internal data class RequestMediaDetail(val availability: String = "", val request: RequestMediaState = RequestMediaState())

@Serializable
internal data class RequestDownload(val percent: Int? = null)

@Serializable
internal data class SiloMediaRequest(
    val mediaType: String = "",
    val tmdbId: Long = 0,
    val title: String = "",
    val year: Int? = null,
    val posterPath: String? = null,
    val state: String = "",
    val download: RequestDownload? = null,
)

@Serializable
internal data class SiloMediaRequestList(val items: List<SiloMediaRequest> = emptyList())

@Serializable
internal data class MediaRequestCreate(val mediaType: String, val tmdbId: Long, val title: String, val year: Int? = null)

@Serializable
internal data class SubtitleAiStatus(val enabled: Boolean = false, val transcribeEnabled: Boolean = false)

@Serializable
internal data class SubtitleAiCreate(
    val mediaFileId: String,
    val kind: String,
    val sourceIndex: Int,
    val sourceLanguage: String,
    val targetLanguage: String,
    val startPosition: Double,
)

@Serializable
internal data class SubtitleAiJob(
    val id: String = "",
    val status: String = "",
    val progress: Double = 0.0,
    val resultSubtitleId: String? = null,
    val errorMessage: String? = null,
)

@Serializable
internal data class SubtitleAiJobEnvelope(val job: SubtitleAiJob = SubtitleAiJob())
