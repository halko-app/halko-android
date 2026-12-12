// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import tv.halko.app.core.model.CalendarEntry
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.Page
import tv.halko.app.core.model.SourceId

/** A media server such as Plex or Silo, bound to one account/profile. */
interface MediaSource {
    val id: SourceId
    val capabilities: Set<Capability>

    /**
     * Which of the server's users its titles are read as, when that can change while the server keeps its id (a
     * Plex Home user); null when it can't. Titles read as one user aren't shown while the server is used as another.
     */
    val reader: String? get() = null

    enum class Capability {
        ON_DECK, WATCHLIST, RECOMMENDED, SEARCH, MARK_WATCHED, TRANSCODE, PROFILES, WATCH_SYNC,
        /** The server's own watchlist can be read per title and changed ([inWatchlist], [setInWatchlist]). */
        WATCHLIST_EDIT,
        /** A title can be taken off Continue Watching ([hideFromContinueWatching]). */
        HIDE_CONTINUE,
        /** The profile can rate titles ([userRating], [setUserRating]). */
        RATE,
        /** The profile has favourites, separate from the watchlist ([favourites], [isFavourite], [setFavourite]). */
        FAVOURITES,
        /** Upcoming and recent airings of the profile's shows ([calendar]). */
        CALENDAR,
    }

    suspend fun libraries(): List<Library>

    /** Ends this sign-in on the server, when it is being removed from Halko. Never throws for an unreachable server. */
    suspend fun signOut() {}

    /**
     * What changes in the server's libraries, told by the server over a live connection while this is collected;
     * null when the server can't tell (Halko then checks for new titles itself). The flow ends or fails when the
     * connection drops; the collector reconnects.
     */
    fun libraryChanges(): kotlinx.coroutines.flow.Flow<LibraryChange>? = null

    suspend fun browse(library: MediaRef, query: BrowseQuery = BrowseQuery(), cursor: String? = null): Page<MediaItem>
    suspend fun item(ref: MediaRef): MediaItem

    /** Ratings, credits and media information for the title page; null when the server has none. */
    suspend fun details(ref: MediaRef): tv.halko.app.core.model.TitleDetails? = null
    /** Seasons of a show, episodes of a season. */
    suspend fun children(ref: MediaRef): List<MediaItem>

    /**
     * Continue watching: titles in progress, then the next episode of shows being watched. With [nextUpSinceEpochMs],
     * next episodes of shows not watched since then are left out, where the server can say; the rest stay.
     */
    suspend fun onDeck(nextUpSinceEpochMs: Long? = null): List<MediaItem> = emptyList()
    suspend fun watchlist(): List<MediaItem> = emptyList()
    suspend fun recommended(): List<MediaItem> = emptyList()

    /** Rows matched to the profile's taste ("Because you enjoy Crime"), when the server makes them. */
    suspend fun forYouRows(): List<tv.halko.app.core.model.Shelf> = emptyList()

    /**
     * Rows the server puts on its own Home (Silo's Home sections, the hubs pinned to Plex's Home), in its order,
     * leaving out the ones Halko builds itself (continue watching, recently added, watchlist, favourites).
     */
    suspend fun homeRows(): List<tv.halko.app.core.model.Shelf> = emptyList()

    /** The profile's subtitle style on this device, when the server keeps one; null to use Halko's own. */
    suspend fun subtitleAppearance(): SubtitleAppearance? = null

    /**
     * How fast this server can send to this device, in kilobits per second ([SpeedTest]); null when it can't be measured
     * or the server is on the home network, where the connection is never the limit.
     */
    suspend fun measureSpeedKbps(): Int? = null
    suspend fun search(query: String): List<MediaItem> = emptyList()

    suspend fun setWatched(ref: MediaRef, watched: Boolean) {}

    /** Whether a film or show is on this server's watchlist; null when the server can't say. */
    suspend fun inWatchlist(ref: MediaRef): Boolean? = null

    /** Adds a film or show to this server's watchlist, or removes it. */
    suspend fun setInWatchlist(ref: MediaRef, add: Boolean) {}

    /** The profile's favourite films and shows, newest first. */
    suspend fun favourites(): List<MediaItem> = emptyList()

    /** Whether a title is a favourite; null when the server can't say. */
    suspend fun isFavourite(ref: MediaRef): Boolean? = null

    /** Makes a title a favourite, or stops it being one. */
    suspend fun setFavourite(ref: MediaRef, favourite: Boolean) {}

    /**
     * Airings and releases from [start] to [end] (local days, YYYY-MM-DD, at most 31 days) in [zone] (an IANA zone),
     * in airing order.
     */
    suspend fun calendar(start: String, end: String, zone: String): List<CalendarEntry> = emptyList()

    /** Whether the profile can request titles the server doesn't have (Silo, when its requests are set up). */
    suspend fun canRequest(): Boolean = false

    /** Where a request for the title stands; null when the server can't say. */
    suspend fun requestState(type: tv.halko.app.core.model.MediaType, tmdbId: Long): tv.halko.app.core.model.RequestState? = null

    /** Requests a film, or a show's missing seasons. */
    suspend fun request(type: tv.halko.app.core.model.MediaType, tmdbId: Long, title: String, year: Int?) {}

    /** The profile's requests, newest first. */
    suspend fun myRequests(): List<tv.halko.app.core.model.TitleRequest> = emptyList()

    /**
     * The profile's newest notices from the server's own inbox, newest first, at most [limit], each with the server's
     * read mark; null when the server keeps no inbox for it, or has it turned off. Kinds Halko doesn't show are left
     * out (they stay unread on the server).
     */
    suspend fun notices(limit: Int): List<tv.halko.app.core.model.Notice>? = null

    /** Marks these notices ([tv.halko.app.core.model.Notice.id]) read on the server. */
    suspend fun markNoticesRead(ids: List<String>) {}

    /**
     * Takes a title off Continue Watching until it's played again. True when the server was asked to take it off;
     * false when there was nothing there to take off, so the caller can say so rather than pass in silence.
     */
    suspend fun hideFromContinueWatching(ref: MediaRef): Boolean = false

    /**
     * A playable URL for the title's theme tune, or null when it has none. Episodes and seasons give their show's.
     * The URL may carry a short-lived grant, so ask again each time rather than keeping it.
     */
    suspend fun themeMusic(ref: MediaRef): String? = null

    /** The profile's own rating of a title, 1–10 (shown as five stars with halves), or null when it has none. */
    suspend fun userRating(ref: MediaRef): Int? = null

    /** Sets the profile's rating (1–10), or clears it when [rating] is null. */
    suspend fun setUserRating(ref: MediaRef, rating: Int?) {}

    /** Collections that hold this title ("Also in" on its page), apart from any box set [related] already shows. */
    suspend fun itemCollections(ref: MediaRef): List<tv.halko.app.core.model.MediaGroup> = emptyList()

    // Library sections. Sources without them return empty lists and the app fills in its own.

    /** The server's own rows for one library (recently added, recommendations, …), in its order. */
    suspend fun shelves(library: MediaRef): List<tv.halko.app.core.model.Shelf> = emptyList()
    /** Collections in one library. */
    suspend fun collections(library: MediaRef): List<tv.halko.app.core.model.MediaGroup> = emptyList()
    /** This account's video playlists (or the server's equivalent, such as personal collections). */
    suspend fun playlists(): List<tv.halko.app.core.model.MediaGroup> = emptyList()
    /** Rows for a title page: its box set or collection, and similar titles. */
    suspend fun related(ref: MediaRef): List<tv.halko.app.core.model.Shelf> = emptyList()
    /** The titles in a collection or playlist, in its order. */
    suspend fun groupItems(group: tv.halko.app.core.model.MediaGroup): List<MediaItem> = emptyList()

    // Watch sync. Sources that don't implement these simply don't take part.

    /** The cross-service identity of [ref], for scrobbling and sync; null when unknown. */
    suspend fun syncIdentity(ref: MediaRef): SyncIdentity? = null

    /** Movies and episodes this account finished watching since [sinceEpochMs]. */
    suspend fun watchedSince(sinceEpochMs: Long): List<LocalPlay> = emptyList()

    /**
     * As [watchedSince], for one [reader] of the history (a tracking service in one profile), each with its own last sync.
     * A source that remembers what each reader was given overrides this; the rest answer as [watchedSince].
     */
    suspend fun watchedSince(sinceEpochMs: Long, reader: String): List<LocalPlay> = watchedSince(sinceEpochMs)

    /** Finds the local item for an identity from a sync service; null when this server doesn't have it. */
    suspend fun findLocal(identity: SyncIdentity): MediaRef? = null

    /** Newest titles in a library, for the home screen. TV libraries should put shows with new episodes first. */
    suspend fun recentlyAdded(library: Library, limit: Int = 30): List<MediaItem> =
        browse(library.ref, BrowseQuery(sort = BrowseQuery.Sort.ADDED, descending = true)).items.take(limit)

    /** The episode a show's Play button starts (in progress, or next after the last watched), or null. */
    suspend fun upNext(show: MediaRef): MediaItem? = null

    /** The episode after [ref] in its show (next season when it's the last), or null. */
    suspend fun nextEpisode(ref: MediaRef): MediaItem? = null

    /** The episodes in [episode]'s season, in order; empty when it isn't an episode. */
    suspend fun seasonEpisodes(episode: MediaRef): List<MediaItem> = emptyList()

    /** The episode before [ref] in its show (end of the previous season when it's the first), or null. */
    suspend fun previousEpisode(ref: MediaRef): MediaItem? = null

    /** Ask the server how to play [ref] on this device. */
    suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession
}

data class BrowseQuery(
    val sort: Sort = Sort.TITLE,
    val descending: Boolean = false,
    val unwatchedOnly: Boolean = false,
    val genre: String? = null,
    /**
     * The listing should carry each film's bitrate, for a server that only sends it in some orders; the listing's
     * own order may then differ from [sort]. Used when reading a whole library into the catalogue.
     */
    val withBitrate: Boolean = false,
) {
    enum class Sort { TITLE, ADDED, RELEASED, RATING, LAST_WATCHED }
}

/** What this device can play natively; servers use it to choose direct play vs transcode. */
data class PlaybackRequest(
    val startPositionMs: Long? = null,
    val maxBitrateKbps: Int? = null,
    val videoCodecs: Set<String>,
    /**
     * Video codecs in [videoCodecs] this device decodes only at 8 bits (no Main 10 HEVC, for example): a 10-bit file in
     * one of them is converted rather than played or copied as it is.
     */
    val eightBitOnly: Set<String> = emptySet(),
    val audioCodecs: Set<String>,
    val containers: Set<String>,
    val supportsHdr: Boolean,
    val supportsDolbyVision: Boolean,
    val audioPassthrough: Set<String> = emptySet(),
    val preferredAudioLanguage: String? = null,
    val preferredSubtitleLanguage: String? = null,
    /** Which of the title's files to play (as listed in TitleDetails.versions); null plays the first. */
    val versionIndex: Int? = null,
    /** The tallest picture wanted, in lines (2160, 1080, 720, 480); null for no limit. A taller file is converted. */
    val maxHeight: Int? = null,
    /** False asks the server to convert the video even when the device could play the file as it is. */
    val allowDirectPlay: Boolean = true,
    /**
     * False asks the server to re-encode the picture (after the device failed to decode it) while still copying the
     * sound where it can, so audio passthrough is kept. [allowDirectPlay] false converts both.
     */
    val copyVideo: Boolean = true,
    /** False forbids converting: a file the device can't play as it is fails instead. */
    val allowTranscode: Boolean = true,
    /** The HDR formats in detail, for servers that plan HDR from them; null when the display couldn't be asked. */
    val hdr: HdrSupport? = null,
    /**
     * The player draws ASS / SSA subtitles as authored (positions, fonts, karaoke), with fonts attached to a file it
     * reads as it is; false when it shows only their text.
     */
    val assStyling: Boolean = false,
    /**
     * Sound formats this device decodes but would rather not be sent, because the TV or receiver takes Dolby Digital
     * as it is but not these: decoding them here loses the surround channels. They are left out of [audioCodecs]. A
     * file whose chosen track is in one of them plays a same-language track the output takes instead, when it has one
     * ([passthroughAlternative]); otherwise the server converts the sound.
     */
    val audioAvoided: Set<String> = emptySet(),
    /**
     * The viewer picked the audio track by hand: it is never swapped for another, so a server plans for the file's sound
     * as it is (converting it if needed) rather than for a [passthroughAlternative].
     */
    val audioPicked: Boolean = false,
)

/** One of a file's audio tracks as a server lists it: its codec (server naming) and language. */
data class AudioStreamInfo(val codec: String?, val language: String?)

/**
 * When the track at [chosen] in [tracks] is in a format in [PlaybackRequest.audioAvoided], the index of a track in the
 * same language that the TV or receiver takes as it is (Dolby Digital Plus before Dolby Digital before DTS); else null.
 * Always null when the viewer picked the track by hand ([PlaybackRequest.audioPicked]).
 */
fun PlaybackRequest.passthroughAlternative(tracks: List<AudioStreamInfo>, chosen: Int): Int? {
    if (audioPicked) return null
    val current = tracks.getOrNull(chosen) ?: return null
    if (current.codec?.lowercase() !in audioAvoided) return null
    val language = current.language?.lowercase()
    return tracks.indices
        .filter { i ->
            val codec = tracks[i].codec?.lowercase()
            i != chosen && codec != null && codec in audioPassthrough && codec !in audioAvoided &&
                tracks[i].language?.lowercase() == language
        }
        .minByOrNull { i -> PASSTHROUGH_ORDER.indexOf(tracks[i].codec?.lowercase()).let { if (it < 0) PASSTHROUGH_ORDER.size else it } }
}

private val PASSTHROUGH_ORDER = listOf("eac3", "ac3", "dca", "dts")

/**
 * HDR formats, each one either supported or not. [dolbyVision] maps each Dolby Vision profile number to the highest
 * level supported (1 to 13), or 0 when no level is known.
 */
data class HdrFormats(
    val hdr10: Boolean = false,
    val hdr10Plus: Boolean = false,
    val hlg: Boolean = false,
    val dolbyVision: Map<Int, Int> = emptyMap(),
)

/**
 * What the device's decoders handle ([decoders]), what the connected display accepts ([display]) and what can be shown
 * as it is ([output]: both at once).
 */
data class HdrSupport(
    val decoders: HdrFormats,
    val display: HdrFormats,
) {
    val output: HdrFormats
        get() = HdrFormats(
            hdr10 = decoders.hdr10 && display.hdr10,
            hdr10Plus = decoders.hdr10Plus && display.hdr10Plus,
            hlg = decoders.hlg && display.hlg,
            dolbyVision = decoders.dolbyVision.filterKeys { it in display.dolbyVision }.mapValues { (profile, level) ->
                val limit = display.dolbyVision.getValue(profile)
                if (limit > 0) minOf(level, limit) else level
            },
        )
}

/**
 * A playable stream plus the server-side session it belongs to.
 *
 * Two timelines: the stream's own (what the player is handed) and the title's. They differ when a server stream
 * starts part-way into the file; [timelineOffsetMs] is added to a stream position to get the title position.
 * [startPositionMs] is on the stream's timeline; everything else here (markers, reports, replans) is on the title's.
 */
interface PlaybackSession {
    val url: String
    val headers: Map<String, String>
    val isTranscode: Boolean
    val subtitles: List<SubtitleTrack>
    val startPositionMs: Long

    /** Added to a stream position to get the title position (0 when the stream starts at the beginning). */
    val timelineOffsetMs: Long get() = 0

    /** The title's full runtime when the server knows it; the stream itself may be shorter or still growing. */
    val durationMs: Long? get() = null

    /**
     * False when the stream can only seek within what the server has produced (a server remux): seeks beyond it ask
     * the server for a new stream with [replan].
     */
    val canSeekAnywhere: Boolean get() = true

    /** The server profile's wishes for this title's subtitles; null when it keeps none. */
    val subtitlePreference: SubtitlePreference? get() = null

    /** Quality choices the server offers for this title on this device, for [Replan.Quality]. */
    val qualities: List<QualityOption> get() = emptyList()

    /** Intro/recap/credits segments on the title's timeline, when the server knows them. */
    val markers: List<PlaybackMarker> get() = emptyList()

    /** The file's chapters on the title's timeline, in order; empty when it has none. */
    val chapters: List<Chapter> get() = emptyList()

    /**
     * A replacement stream in the same server session: after a seek outside the stream, a quality choice or a failed
     * stream. Null when the server can't offer one (the caller then starts a new session as before).
     */
    suspend fun replan(change: Replan): PlaybackSession? = null

    /** Whether [replan] understands [Replan.Reconnect]; otherwise the player loads the same stream again. */
    val canReconnect: Boolean get() = false

    /** Whether the server can look for subtitles online for this file ([searchSubtitles]). */
    suspend fun canSearchSubtitles(): Boolean = false

    /** Subtitles the server finds online for this file in [languages] (ISO 639-1 codes), best first. */
    suspend fun searchSubtitles(languages: List<String>): List<SubtitleResult> = emptyList()

    /**
     * Fetches [result] to the server and returns a session from [positionMs] that lists it, with the new track's
     * id in [PlaybackSession.subtitles] (this session when it already lists it); null when the server couldn't.
     */
    suspend fun addSubtitle(result: SubtitleResult, positionMs: Long): Pair<PlaybackSession, String>? = null

    /** The kinds of AI subtitles the server can make for this file; empty when it can't. */
    suspend fun aiSubtitleKinds(): Set<AiSubtitleKind> = emptySet()

    /**
     * Has the server make subtitles in [language] (ISO 639-1) and waits until they're ready, passing [progress]
     * (0 to 1) as it goes. Returns a key for [showSubtitle]; throws [ProviderException] with the server's reason
     * when it couldn't.
     */
    suspend fun createSubtitles(kind: AiSubtitleKind, language: String, positionMs: Long, progress: (Float) -> Unit): String? = null

    /** A session from [positionMs] that lists the subtitle [createSubtitles] made, with its track id. */
    suspend fun showSubtitle(key: String, positionMs: Long): Pair<PlaybackSession, String>? = null

    /** Seek-bar preview images for the file being played, when the server has made them. */
    suspend fun seekPreviews(): SeekPreviews? = null

    /**
     * Listens for commands the server sends to this playback (an administrator pausing or stopping it, a message,
     * a restart notice) and passes each to [handle], which returns whether it was carried out. Runs until cancelled;
     * returns at once when the server can't send any. Replans of the same playback share one listener.
     */
    suspend fun remoteCommands(handle: suspend (RemoteCommand) -> Boolean) {}

    /** Report position; called periodically and on pause/seek. Drives server resume points. */
    suspend fun reportProgress(positionMs: Long, durationMs: Long, state: PlayerState)
    suspend fun stop(positionMs: Long, durationMs: Long)
}

/**
 * Where a file's seek-bar previews come from. Preview times are on the file's own timeline: add [timelineOffsetMs] to the
 * player's position to find the preview for it.
 */
sealed interface SeekPreviews {
    val timelineOffsetMs: Long

    /** Sprite sheets of [columns] × [rows] thumbnails; thumbnail i shows the picture at i × [intervalMs]. */
    data class Sheets(
        val intervalMs: Long,
        val width: Int,
        val height: Int,
        val columns: Int,
        val rows: Int,
        val count: Int,
        val urls: List<String>,
        override val timelineOffsetMs: Long = 0,
    ) : SeekPreviews

    /** A BIF file: an index of timestamped JPEG frames. */
    data class Bif(val url: String, override val timelineOffsetMs: Long = 0) : SeekPreviews
}

/** Why a stream is being replaced. Positions are on the title's timeline. */
sealed interface Replan {
    val positionMs: Long

    /** Move a server-anchored stream to [positionMs]. */
    data class Seek(override val positionMs: Long) : Replan

    /** Play the quality rung [label] (from [PlaybackSession.qualities]) from [positionMs]. */
    data class Quality(override val positionMs: Long, val label: String) : Replan

    /** The stream failed on this device; [classification] is a short machine-readable reason. */
    data class Failure(override val positionMs: Long, val classification: String, val message: String? = null) : Replan

    /** The connection was lost and the route did not fail: ask for it again from [positionMs]. */
    data class Reconnect(override val positionMs: Long) : Replan
}

/** A quality rung a server offers: [label] identifies it to the server, [name] is for people. */
data class QualityOption(val label: String, val name: String, val height: Int? = null, val bitrateKbps: Int? = null, val original: Boolean = false)

data class SubtitleTrack(val id: String, val language: String?, val label: String, val url: String?, val mimeType: String?)

/** A subtitle found online for the file being played. */
data class SubtitleResult(
    val id: String,
    val provider: String,
    /** BCP 47, as the server gave it. */
    val language: String,
    val release: String,
    val format: String? = null,
    val score: Double = 0.0,
    val downloads: Int = 0,
    val hearingImpaired: Boolean = false,
)

enum class PlayerState { PLAYING, PAUSED, BUFFERING, STOPPED }

/** AI subtitles: translated from one of the file's subtitles, or written from what's said. */
enum class AiSubtitleKind { TRANSLATE, TRANSCRIBE }

/** A command the server sent to a playback ([PlaybackSession.remoteCommands]). */
sealed interface RemoteCommand {
    data object Pause : RemoteCommand
    data object Resume : RemoteCommand
    data object TogglePause : RemoteCommand

    /** End playback; [reason] is what the sender typed, shown to the viewer when present. */
    data class Stop(val reason: String?) : RemoteCommand

    /** Show [text] to the viewer, with an optional [title]. */
    data class Message(val title: String?, val text: String) : RemoteCommand
}

/** A chapter of the file being played; [thumb] is a picture of it when the server has one. */
data class Chapter(val title: String, val startMs: Long, val endMs: Long, val thumb: String? = null)

data class PlaybackMarker(val type: Type, val startMs: Long, val endMs: Long) {
    enum class Type { INTRO, RECAP, CREDITS }

    fun contains(positionMs: Long) = positionMs in startMs until endMs
}

/** A finished play on a media server, with the identity needed to sync it. */
data class LocalPlay(val ref: MediaRef, val identity: SyncIdentity, val watchedAtEpochMs: Long)

/** A change the server reported in its libraries ([MediaSource.libraryChanges]). */
enum class LibraryChange {
    /** Titles were added or changed: look for new ones. */
    ADDED,
    /** Titles were removed: read the libraries again. */
    REMOVED,
}
