// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import android.app.Application
import android.net.Uri
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import tv.halko.app.provider.Replan
import tv.halko.app.provider.ServerRefusal
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import tv.halko.app.core.model.MediaRef
import tv.halko.app.data.SourceRegistry
import tv.halko.app.data.attempt
import tv.halko.app.core.model.MediaItem as HalkoItem
import tv.halko.app.data.settings.PlayerSettings
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.PlaybackMarker
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.PlayerState
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.RemoteCommand
import tv.halko.app.provider.ScrobbleEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface PlayerUiState {
    data object Loading : PlayerUiState
    data class Ready(val player: Player) : PlayerUiState
    /**
     * [alternative] names another server that has the title, offered to the viewer; [other] a second server offered
     * alongside it (a show's own server, when it only has a lower quality). [retry] names the button that starts again
     * from the same place. [checkSetUp] is false when checking the set-up couldn't find the cause.
     */
    data class Failed(
        val message: String,
        val alternative: String? = null,
        val other: String? = null,
        val retry: String = "Try again",
        val checkSetUp: Boolean = true,
    ) : PlayerUiState
    /** Playback reached the end; the screen should close. */
    data object Finished : PlayerUiState
    /** The server ended playback (an administrator stopped it); [message] says so before the screen closes. */
    data class Stopped(val message: String) : PlayerUiState
    /** Playing in another app (Settings › Playback); Halko waits for it to hand back. */
    data object External : PlayerUiState
}

/** What the player shows over the video: a skip button and/or the Up Next card. */
data class PlayerOverlay(
    val skip: PlaybackMarker? = null,
    val upNext: HalkoItem? = null,
    /** Seconds until the next episode starts; null when autoplay is off. */
    val countdown: Int? = null,
    /** One of cinema mode's trailers is playing. */
    val trailer: Boolean = false,
    /** The next episode waits, asking whether anyone is still watching ([StillWatching]). */
    val stillWatching: Boolean = false,
)

/** How the current stream is being delivered, for the controls' info line and quality menu. */
data class StreamInfo(
    val transcoding: Boolean,
    /** The quality cap chosen by the user; null is the original. */
    val maxBitrateKbps: Int?,
    val markers: List<PlaybackMarker> = emptyList(),
    /** The file's chapters on the title's timeline. */
    val chapters: List<tv.halko.app.provider.Chapter> = emptyList(),
    /** The server's own quality choices (Silo); when present they replace the bitrate caps. */
    val qualities: List<tv.halko.app.provider.QualityOption> = emptyList(),
    /** The chosen server quality's label; null is the server's automatic choice. */
    val quality: String? = null,
)

/**
 * Owns the ExoPlayer and the server playback session. Reports progress to the
 * server so resume points stay current, and falls back to a server transcode
 * once if direct play fails on this device.
 */
@OptIn(UnstableApi::class)
class PlayerViewModel(
    private val app: Application,
    private val registry: SourceRegistry,
    private val ref: MediaRef,
    /** Outlives this ViewModel so the final "stopped" report is delivered. */
    private val appScope: CoroutineScope,
    /** Live "now playing" for sync services; progress is 0–100. */
    private val onScrobble: (MediaRef, ScrobbleEvent.Action, Float) -> Unit = { _, _, _ -> },
    private val playerSettings: Flow<PlayerSettings> = flowOf(PlayerSettings()),
    private val history: tv.halko.app.data.history.WatchHistory? = null,
    private val profileId: () -> String = { "default" },
    /** Downloads seek-bar previews; none without it. */
    private val http: okhttp3.OkHttpClient? = null,
    /** Audio and subtitle languages chosen for each show, used for its other episodes. */
    private val trackMemory: TrackMemory? = null,
    /** Where playback of a title ended, so the local catalogue knows. */
    private val onStopped: (MediaRef, Long, Long, MediaRef?) -> Unit = { _, _, _, _ -> },
    /** Trailers to run before a film (cinema mode). */
    private val cinemaTrailers: suspend (HalkoItem, Int) -> List<MediaRef> = { _, _ -> emptyList() },
    /** A server's name, for "Playing from ‹server›". */
    private val serverName: (tv.halko.app.core.model.SourceId) -> String = { it.value },
    /** Where each show is being watched; without it, episodes play where they're asked for. */
    private val seriesNotes: tv.halko.app.data.series.SeriesNotes? = null,
    /** Every server's copy of a show, for an episode that won't play to be offered from another server. */
    private val showCopies: suspend (HalkoItem) -> List<HalkoItem> = { emptyList() },
    /** Which servers can't be reached: told when this one answers or can't be reached. */
    private val reach: tv.halko.app.data.ServerReach? = null,
    /** Where an address of a server's is asked for now ([tv.halko.app.data.SecondAddresses]). */
    private val addressInUse: (String) -> String = { it },
) : ViewModel() {

    /** Other servers' copies to try if this one can't play (server priority); set by the title page. */
    private val fallbacks: List<MediaRef> = PlayFallbacks.take(ref)
    /** Where a failed copy on another server had got to; this copy starts there. */
    private val handedOverAt: Long? = PlayFallbacks.takeStartAt(ref)
    private val handOverNotice: String? = PlayFallbacks.takeNotice(ref)
    /** Where the title page said this play resumes; null for a fresh play or when it didn't know. */
    private val knownResumeMs: Long? = PlayFallbacks.takeResume(ref)
    /** The other server [fail] offered, waiting for the viewer's answer. */
    private var offered: FallbackStep.Ask? = null
    /** Why [offered] was offered, for the notice if the viewer takes it. */
    private var offeredBecause: String? = null

    // Series: an episode plays on the server and at the quality its show is being watched at.
    private var seriesChecked = false
    private var seriesShow: HalkoItem? = null
    private var seriesNote: tv.halko.app.data.series.SeriesNote? = null
    /** The show's server's copy, offered beside this one when it only has a lower quality. */
    private var seriesThere: MediaRef? = null
    /** Playing here was offered because the show's server lacks the episode, doesn't answer or has it in lower quality. */
    private var hereOffered = false
    /** The server quality the show was watched at, chosen once the stream offers it. */
    private var seriesQuality: String? = null
    /** Other servers' copies of a failed episode, looked up when it fails. */
    private var episodeFallbacks: List<MediaRef>? = null

    /** One of cinema mode's trailers: not watched history, not scrobbled, and followed by whatever is next in line. */
    private val isTrailer = CinemaQueue.isTrailer(ref)
    /** Cinema mode is considered once, when the film is first asked for. */
    private var cinemaConsidered = isTrailer || CinemaQueue.arrive(ref) || ref in PlayQueue

    // Watch history: time actually spent playing this session.
    private val sessionStartedAt = System.currentTimeMillis()
    private var playingSince: Long? = null
    private var watchedMs = 0L
    /** All the time spent playing, kept for the whole viewing (history takes [watchedMs] and starts again). */
    private var playedMs = 0L

    private fun markPlaying(playing: Boolean) {
        val now = System.currentTimeMillis()
        playingSince?.let {
            watchedMs += now - it
            playedMs += now - it
        }
        playingSince = if (playing) now else null
    }

    private fun playedSoFarMs(): Long = playedMs + (playingSince?.let { System.currentTimeMillis() - it } ?: 0L)

    /** [playedSoFarMs] when the stream now playing started, so a new conversion's warm-up is judged on its own. */
    private var streamStartedAtPlayedMs = 0L

    private fun publishNowPlaying() {
        val item = _nowPlaying.value ?: return
        val p = player ?: return
        history?.setNowPlaying(
            tv.halko.app.data.history.NowPlaying(
                kind = tv.halko.app.data.history.WatchHistory.KIND_MEDIA,
                title = item.showTitle ?: item.title,
                subtitle = if (item.showTitle != null) listOfNotNull(
                    item.seasonNumber?.let { s -> item.episodeNumber?.let { e -> "S$s · E$e" } }, item.title,
                ).joinToString("  ") else item.year?.toString(),
                positionMs = p.currentPosition,
                durationMs = p.duration.takeIf { it != C.TIME_UNSET && it > 0 },
                startedAtEpochMs = sessionStartedAt,
                image = item.artwork.poster,
            ),
        )
    }

    private fun recordHistory() {
        markPlaying(false)
        if (isTrailer) return
        val item = _nowPlaying.value ?: return
        val h = history ?: return
        val profile = profileId()
        val title = if (item.showTitle != null) {
            listOfNotNull(item.seasonNumber?.let { s -> item.episodeNumber?.let { e -> "S$s · E$e" } }, item.title).joinToString("  ")
        } else {
            item.title
        }
        val watched = watchedMs
        watchedMs = 0
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            h.record(profile, tv.halko.app.data.history.WatchHistory.KIND_MEDIA, title, item.showTitle, sessionStartedAt, watched)
        }
        h.setNowPlaying(null)
    }

    private val _overlay = MutableStateFlow(PlayerOverlay())
    val overlay: StateFlow<PlayerOverlay> = _overlay.asStateFlow()

    /** Set when the next episode should start; the screen navigates to it. */
    private val _playNext = MutableStateFlow<MediaRef?>(null)
    val playNext: StateFlow<MediaRef?> = _playNext.asStateFlow()

    private var nextEpisode: HalkoItem? = null

    /** The title being played, for the controls' header. */
    private val _nowPlaying = MutableStateFlow<HalkoItem?>(null)
    val nowPlaying: StateFlow<HalkoItem?> = _nowPlaying.asStateFlow()

    private val _hasNext = MutableStateFlow(false)
    val hasNext: StateFlow<Boolean> = _hasNext.asStateFlow()

    private var previousEpisode: HalkoItem? = null
    private val _hasPrevious = MutableStateFlow(false)
    val hasPrevious: StateFlow<Boolean> = _hasPrevious.asStateFlow()

    /** For an episode: the others in its season, for the in-player episode list. */
    private val _episodes = MutableStateFlow<List<HalkoItem>>(emptyList())
    val episodes: StateFlow<List<HalkoItem>> = _episodes.asStateFlow()

    /** Seek-bar previews for the playing file, once the server says where they are. */
    private val _previews = MutableStateFlow<SeekPreviewLoader?>(null)
    val previews: StateFlow<SeekPreviewLoader?> = _previews.asStateFlow()

    /** Audio and subtitle delays for this playback; positive is later. */
    private val offsets = SyncOffsets()
    private val _sync = MutableStateFlow(0L to 0L)
    val sync: StateFlow<Pair<Long, Long>> = _sync.asStateFlow()

    fun setAudioOffset(ms: Long) {
        offsets.audioMs = ms.coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)
        _sync.value = offsets.audioMs to offsets.subtitleMs
    }

    fun setSubtitleOffset(ms: Long) {
        offsets.subtitleMs = ms.coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)
        _sync.value = offsets.audioMs to offsets.subtitleMs
    }

    /** Set when the viewer picks a track in the player; the next track change is remembered for the show. */
    private var rememberNextTracks = false

    fun onTracksPicked() {
        rememberNextTracks = true
        subtitlesChosenHere = true
        audioPickedByHand = true
    }

    /**
     * The request the stream playing was asked with, settings applied: its bitrate limit is the one buffering lowers from,
     * and what the output takes says when a Dolby track in the file may stand in for one it can't.
     */
    private var sentRequest: PlaybackRequest? = null
    /** An audio track picked by hand, on the title page or in the player, is never swapped for another. */
    private var audioPickedByHand = false
    private var upNextDismissed = false
    private val skipped = HashSet<PlaybackMarker>()
    private var overlayJob: Job? = null

    private val _state = MutableStateFlow<PlayerUiState>(PlayerUiState.Loading)
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    /** The player on the title's timeline; its ExoPlayer is [TimelinePlayer.exo]. */
    private var player: TimelinePlayer? = null
    private var mediaSession: MediaSession? = null
    private var session: PlaybackSession? = null
    private val deviceRequest: PlaybackRequest = DeviceCapabilities.playbackRequest(app)
    private val options: PlayOptions = PlayOptionsStore[ref]
    private var request: PlaybackRequest = deviceRequest.copy(
        versionIndex = options.version,
        maxBitrateKbps = options.maxBitrateKbps ?: deviceRequest.maxBitrateKbps,
        preferredAudioLanguage = options.audioLanguage ?: deviceRequest.preferredAudioLanguage,
        preferredSubtitleLanguage = options.subtitleLanguage ?: deviceRequest.preferredSubtitleLanguage,
        startPositionMs = handedOverAt
            ?: if (PlayOptionsStore.takeStartOver(ref) || ref in PlayQueue || CinemaQueue.isTrailer(ref)) 0L
            // Reopened soon after leaving: where Halko last stopped it, which the server may not have taken in yet.
            else PendingStops.shared.resumeAt(profileId(), ref),
    )
    /** The audio track picked on the title page, applied once the stream's tracks are known. */
    private var pendingAudio: Int? = options.audio
    /** The subtitle track picked on the title page, found by its place in the server's list once the tracks are known. */
    private var pendingSubtitle: Int? = options.subtitle?.takeIf { !options.subtitlesOff }

    /** The server profile's subtitle choice waits for the stream's tracks; set again for each new stream. */
    private var profileSubtitlesDue = false
    /** Something picked during this playback, or before it, outranks the profile. */
    private var subtitlesChosenHere = options.subtitlesOff || options.subtitleLanguage != null || options.subtitle != null
    private var followProfileSubtitles = true

    private val _stream = MutableStateFlow<StreamInfo?>(null)
    val stream: StateFlow<StreamInfo?> = _stream.asStateFlow()

    private val _subtitleSearch = MutableStateFlow<SubtitleSearch?>(null)
    /** Looking for subtitles online through the server; null when it can't. */
    val subtitleSearch: StateFlow<SubtitleSearch?> = _subtitleSearch.asStateFlow()
    private var searchCheck: Job? = null

    private val _notice = MutableStateFlow<RemoteCommand.Message?>(null)
    /** A message the server sent to this playback, shown over the video for a while. */
    val notice: StateFlow<RemoteCommand.Message?> = _notice.asStateFlow()

    /** The server this plays from, named for a slow start ("Waiting for Den…"). */
    val serverShown: String get() = serverName(ref.source)
    private var remoteJob: Job? = null
    private var noticeJob: Job? = null

    private val _serverSubtitleStyle = MutableStateFlow<tv.halko.app.provider.SubtitleAppearance?>(null)
    /** The server profile's subtitle style for this TV; null to use Halko's own. */
    val serverSubtitleStyle: StateFlow<tv.halko.app.provider.SubtitleAppearance?> = _serverSubtitleStyle.asStateFlow()

    /** Commands the server sends to this playback; one listener for the playback, kept across replans. */
    private fun listenForCommands(s: PlaybackSession) {
        remoteJob?.cancel()
        remoteJob = viewModelScope.launch { attempt { s.remoteCommands { obey(it) } } }
    }

    private fun obey(command: RemoteCommand): Boolean {
        val view = player ?: return false
        when (command) {
            RemoteCommand.Pause -> view.pause()
            // The server can pause a playback Halko has left, but not start it again.
            RemoteCommand.Resume -> if (intent.foreground) view.play()
            RemoteCommand.TogglePause -> if (view.isPlaying) view.pause() else if (intent.foreground) view.play()
            is RemoteCommand.Message -> showNotice(command.title, command.text)
            is RemoteCommand.Stop -> {
                view.pause()
                // The listener answers the server after this returns, so keep it running.
                endSession(keepListening = true)
                _state.value = PlayerUiState.Stopped(
                    command.reason?.let { "Playback was stopped on the server: $it" } ?: "Playback was stopped on the server.",
                )
            }
        }
        return true
    }

    private fun checkSubtitleSearch(s: PlaybackSession) {
        searchCheck?.cancel()
        searchCheck = viewModelScope.launch {
            val canSearch = attempt { s.canSearchSubtitles() } == true
            val kinds = attempt { s.aiSubtitleKinds() }.orEmpty()
            _subtitleSearch.value = if (canSearch || kinds.isNotEmpty()) ServerSubtitleSearch(canSearch, kinds) else null
        }
    }

    private var aiJob: Job? = null

    private val _external = MutableStateFlow<ExternalRequest?>(null)
    /** A stream to open in another app; the screen launches it and calls [onExternalResult]. */
    val external: StateFlow<ExternalRequest?> = _external.asStateFlow()

    /** Hands [s] to another app instead of Halko's player. */
    private fun playElsewhere(s: PlaybackSession) {
        val item = _nowPlaying.value
        val title = item?.let {
            if (it.showTitle != null) listOfNotNull(
                it.showTitle,
                it.seasonNumber?.let { n -> it.episodeNumber?.let { e -> "S$n · E$e" } },
                it.title,
            ).joinToString(" · ") else it.title
        }
        _state.value = PlayerUiState.External
        scrobble(ScrobbleEvent.Action.START)
        _external.value = ExternalRequest(
            url = addressInUse(s.url),
            title = title,
            headers = s.headers,
            startPositionMs = s.startPositionMs,
            subtitles = s.subtitles.mapNotNull { t -> t.url?.let { addressInUse(it) to t.label } },
        )
    }

    /** The other app closed: saves where it stopped (on the title's timeline) and ends the session. */
    fun onExternalResult(result: ExternalResult) {
        _external.value = null
        val s = session
        if (s != null) {
            session = null
            reportingJob?.cancel()
            remoteJob?.cancel()
            val offset = s.timelineOffsetMs
            val duration = s.durationMs ?: result.durationMs?.plus(offset) ?: 0L
            val reached = when {
                result.finished && duration > 0 -> duration
                result.positionMs != null -> result.positionMs + offset
                else -> s.startPositionMs + offset
            }
            val points = WatchPoints(duration, s.creditsStartMs())
            onScrobble(ref, ScrobbleEvent.Action.STOP, points.scrobblePercent(reached))
            val position = points.stopPosition(reached, startedFromMs = s.startPositionMs + offset)
            PendingStops.shared.stopped(profileId(), ref, position.takeUnless { duration > 0 && it >= duration })
            sendStop { s.stop(position, duration) }
        }
        _state.value = PlayerUiState.Finished
    }

    /** No other app can play video. */
    fun onExternalMissing() {
        _external.value = null
        endSession()
        _state.value = PlayerUiState.Failed("No other video app is installed. Install one, or choose Halko under Settings › Playback.", checkSetUp = false)
    }

    private fun showNotice(title: String?, text: String) {
        _notice.value = RemoteCommand.Message(title, text)
        noticeJob?.cancel()
        noticeJob = viewModelScope.launch {
            delay(NOTICE_MS)
            _notice.value = null
        }
    }

    /** Switches to the subtitle [trackId] of [next], which came from [current]; false when playback moved on. */
    private fun showAdded(current: PlaybackSession, next: PlaybackSession, trackId: String): Boolean {
        val view = player ?: return false
        if (session !== current) return false
        subtitlesChosenHere = true
        if (next === current) {
            selectSidecar(view, view.exo.currentTracks, trackId)
        } else {
            swap(next)
            selectSidecarWhenReady(view, trackId)
        }
        return true
    }

    private inner class ServerSubtitleSearch(
        override val canSearch: Boolean,
        override val aiKinds: Set<tv.halko.app.provider.AiSubtitleKind>,
    ) : SubtitleSearch {
        override val languages = SubtitleSearch.languagesFor()

        override suspend fun search(language: String) = session?.let { s -> attempt { s.searchSubtitles(listOf(language)) } }

        override suspend fun add(result: tv.halko.app.provider.SubtitleResult): Boolean {
            val current = session ?: return false
            val view = player ?: return false
            val (next, trackId) = attempt { current.addSubtitle(result, view.currentPosition) } ?: return false
            return showAdded(current, next, trackId)
        }

        override fun create(kind: tv.halko.app.provider.AiSubtitleKind, language: String) {
            val started = session ?: return
            val name = SubtitleSearch.languageName(language)
            aiJob?.cancel()
            aiJob = viewModelScope.launch {
                showNotice(null, "Making $name subtitles. They'll turn on when they're ready.")
                val key = try {
                    started.createSubtitles(kind, language, player?.currentPosition ?: 0L) {}
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    showNotice("Couldn't make $name subtitles", PlaybackProblem.subtitlesNotMade(e))
                    return@launch
                } ?: return@launch
                val current = session ?: return@launch
                val position = player?.currentPosition ?: return@launch
                val (next, trackId) = attempt { current.showSubtitle(key, position) } ?: run {
                    showNotice("$name subtitles are ready", "Pick them under Subtitles.")
                    return@launch
                }
                if (showAdded(current, next, trackId)) showNotice(null, "$name subtitles are on.")
            }
        }
    }

    /** Shows the sidecar subtitle [id] once the new stream's tracks are known. */
    private fun selectSidecarWhenReady(view: TimelinePlayer, id: String) {
        view.exo.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                if (selectSidecar(view, tracks, id)) view.exo.removeListener(this)
            }
        })
    }

    /** Turns on the sidecar subtitle [id] when [tracks] has it. */
    private fun selectSidecar(view: TimelinePlayer, tracks: androidx.media3.common.Tracks, id: String): Boolean {
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_TEXT) continue
            val index = (0 until group.length).firstOrNull { group.getTrackFormat(it).id?.endsWith(id) == true } ?: continue
            view.exo.trackSelectionParameters = view.exo.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, index))
                .build()
            return true
        }
        return false
    }
    private var fellBackToTranscode = false
    /** Notices a direct-played picture that never appears while the sound plays; see [PictureWatch]. */
    private val pictureWatch = PictureWatch()
    private var pictureJob: Job? = null
    private var reportingJob: Job? = null

    /** Progress reports not yet answered; a stop goes after them ([sendStop]). Above every `init`, which may stop a session. */
    private val reportsInFlight = ReportsInFlight()
    private var reconnectJob: Job? = null
    private val backoff = Backoff()
    /** A stream has played in this viewing, so a network error now is a lost connection rather than a bad route. */
    private var hasPlayed = false

    /** Playback starts or resumes by itself only while the player is on screen and the viewer wants it. */
    private val intent = PlayIntent()

    /** Leaps of the position that the viewer didn't make; see [ClockJumps]. */
    private val clock = ClockJumps()

    /** Reads the position against the time, and gives the one to tell the server and the watch services. */
    private fun trustedPosition(): Long? {
        val p = player ?: return null
        val position = p.currentPosition
        clock.sample(android.os.SystemClock.elapsedRealtime(), position, p.playbackParameters.speed)
        return clock.trusted(position)
    }

    /** Where this viewing began on the title's timeline: a short play is reported back there. */
    private var startedFromMs: Long? = null

    /** The tracking services have been told this play is being watched; see [WatchPoints.announce]. */
    private var announced = false

    private fun watchPoints(s: PlaybackSession? = session): WatchPoints =
        WatchPoints(player?.duration?.takeIf { it != C.TIME_UNSET }, s?.creditsStartMs())

    /** Tells the tracking services about the play once it has run long enough to count, and on each return to playing after. */
    private fun announcePlaying() {
        if (!announced && !WatchPoints.announce(playedSoFarMs())) return
        announced = true
        scrobble(ScrobbleEvent.Action.START)
    }

    /** Counts stalls once playback has started; made on the first one, kept across restarts of this play. */
    private var bufferWatch: BufferWatch? = null
    /** A seek buffers too; that isn't the connection struggling. */
    private var lastSeekAt = 0L
    /** The server's speed reading ([tv.halko.app.provider.MediaSource.measureSpeedKbps]), taken once, at the first stall. */
    @Volatile private var measuredKbps: Int? = null
    private var measuring: Job? = null

    /**
     * Playback stopped to buffer after it had started. Repeated stalls lower the quality ([BufferWatch]), or say how to,
     * per Settings › Playback › Quality › When it keeps buffering. A server that offers its own qualities handles
     * buffering itself, so it is left alone here.
     */
    private fun onStall() {
        if (_stream.value?.qualities?.isNotEmpty() == true) return
        if (measuring == null) {
            val playing = _nowPlaying.value?.ref ?: ref
            measuring = viewModelScope.launch {
                measuredKbps = tv.halko.app.provider.runCatchingCancellable { registry[playing.source]?.measureSpeedKbps() }.getOrNull()
            }
        }
        viewModelScope.launch {
            val watch = bufferWatch ?: BufferWatch(
                playerSettings.first().whenBuffering,
                viewerPicked = { PlayOptionsStore[ref].maxBitrateKbps != null },
            ).also { bufferWatch = it }
            // The server's own reading when it has one; otherwise what the player measured while it played (ExoPlayer's
            // shared bandwidth meter, real by now since data has flowed).
            val measured = measuredKbps ?: androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.getSingletonInstance(app)
                .bitrateEstimate.takeIf { it > 0 }?.let { (it / 1000).toInt() }
            when (val d = watch.stall(System.currentTimeMillis(), (sentRequest ?: request).maxBitrateKbps, measured, playedSoFarMs() - streamStartedAtPlayedMs)) {
                BufferWatch.Decision.None -> Unit
                is BufferWatch.Decision.Lower -> {
                    restartAt(d.kbps)
                    showNotice("Quality lowered to stop buffering", "Choose Quality in the player to change it back.")
                }
                is BufferWatch.Decision.Ask ->
                    showNotice(
                        "Playback keeps buffering",
                        "Choose Quality in the player to lower it to ${QualityPlan.bitrateLabel(d.kbps)}, or choose the ticked quality to keep it.",
                    )
                BufferWatch.Decision.CantLower ->
                    showNotice("Playback keeps buffering", "This is already the lowest quality. Check the network connection to the server.")
            }
        }
    }

    /** A seek made while a quality change loads; applied to the new stream once it is in. */
    private val reloadSeek = ReloadSeek()

    /** Applies a seek the viewer made while [view]'s new stream was loading. */
    private fun applyReloadSeek(view: TimelinePlayer) {
        reloadSeek.take()?.let { view.seekTo(it) }
    }

    /**
     * A new server session from the current position at [kbps]; whether that is the viewer's own choice is the caller's
     * business. The old stream stops first: its server session is closed, and its sound would otherwise play on behind
     * Loading or an error.
     */
    private fun restartAt(kbps: Int?) {
        val position = player?.currentPosition ?: 0L
        reloadSeek.begin()
        endSession()
        player?.exo?.stop()
        fellBackToTranscode = false
        start(request.copy(maxBitrateKbps = kbps, startPositionMs = position))
    }

    private val listener = object : Player.Listener {
        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            when (reason) {
                Player.DISCONTINUITY_REASON_SEEK, Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT, Player.DISCONTINUITY_REASON_SKIP -> {
                    lastSeekAt = System.currentTimeMillis()
                    clock.seeked()
                }
                Player.DISCONTINUITY_REASON_INTERNAL -> Unit
                else -> clock.rebase()
            }
        }

        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
            clock.rebase()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            intent.viewerChose(playWhenReady)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            markPlaying(isPlaying)
            pictureWatch.playing(isPlaying, android.os.SystemClock.elapsedRealtime())
            checkPicture()
            report(if (isPlaying) PlayerState.PLAYING else PlayerState.PAUSED)
            // Buffering also stops "playing"; only scrobble a pause the user can see.
            val p = player
            if (isPlaying) announcePlaying()
            else if (announced && p != null && p.playbackState == Player.STATE_READY) scrobble(ScrobbleEvent.Action.PAUSE)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                hasPlayed = true
                backoff.reset()
            }
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    report(PlayerState.BUFFERING)
                    if (hasPlayed && player?.playWhenReady == true && System.currentTimeMillis() - lastSeekAt > SEEK_SETTLE_MS) onStall()
                }
                Player.STATE_ENDED -> {
                    endSession()
                    val next = nextEpisode
                    val queued = if (isTrailer) CinemaQueue.after(ref) else null
                    if (queued != null) {
                        _playNext.value = queued
                    } else if (next != null && !upNextDismissed && _overlay.value.countdown != null && !clock.jumped) {
                        // Not after the position leapt to the end by itself: the viewer never saw this one finish.
                        StillWatching.shared.startedByItself(next.ref)
                        _playNext.value = next.ref
                    } else {
                        _state.value = PlayerUiState.Finished
                    }
                }
                else -> Unit
            }
        }

        override fun onRenderedFirstFrame() {
            pictureWatch.shown()
        }

        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
            if (tracks.groups.isNotEmpty()) {
                val video = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
                pictureWatch.tracks(PictureWatch.video(hasPicture = video.isNotEmpty(), chosen = video.any { it.isSelected }))
                checkPicture()
            }
            if (rememberNextTracks) {
                rememberNextTracks = false
                rememberTracks(tracks)
            }
            if (profileSubtitlesDue && tracks.groups.isNotEmpty()) {
                profileSubtitlesDue = false
                applyProfileSubtitles(tracks)
            }
            applyPendingSubtitle(tracks)
            swapAvoidedAudio(tracks)
            val index = pendingAudio ?: return
            val p = player ?: return
            if (tracks.groups.none { it.type == C.TRACK_TYPE_AUDIO }) return
            pendingAudio = null
            PlayerTracks.audioOverride(tracks, index, PlayOptions.languageTag(options.audioLanguage))?.let { override ->
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setOverrideForType(override).build()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val current = session
            val status = PlaybackProblem.httpStatus(error)
            if (current != null && hasPlayed && ConnectionLoss.lost(error.errorCode, status)) {
                reconnect(current)
                return
            }
            if (current != null && recoveries.take()) {
                recover(current, error)
                return
            }
            fallBack(current, error)
        }
    }

    /**
     * A TrueHD track the output can't take as it is would be decoded and folded down to two channels: play the file's
     * Dolby track in the same language instead, unless the viewer picked the track.
     */
    private fun swapAvoidedAudio(tracks: androidx.media3.common.Tracks) {
        if (audioPickedByHand || options.audio != null || pendingAudio != null) return
        val out = sentRequest ?: return
        val p = player ?: return
        PlayerTracks.passthroughOverride(tracks, out.audioAvoided, out.audioPassthrough)?.let { override ->
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setOverrideForType(override).build()
        }
    }

    private val recoveries = Recoveries(MAX_RECOVERIES, RECOVERIES_RESET_MS)

    /**
     * Gives up on a direct-played picture that was dropped or never showed a frame, and handles it as a decoder failure:
     * the server is asked again, then for a conversion that re-encodes the picture.
     */
    private fun checkPicture() {
        pictureJob?.cancel()
        pictureJob = null
        val current = session ?: return
        if (current.isTranscode) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (pictureWatch.missing(now)) {
            player?.exo?.stop()
            val error = PictureMissing()
            if (recoveries.take()) recover(current, error) else fallBack(current, error)
            return
        }
        val due = pictureWatch.dueInMs(now) ?: return
        pictureJob = viewModelScope.launch {
            delay(due)
            if (session === current) checkPicture()
        }
    }

    /** The video track was dropped or showed no picture while the sound played. */
    private class PictureMissing : PlaybackException("The picture didn't start", null, ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)

    /** First asks the server for another stream in the same session; failing that, falls back as before. */
    private fun recover(current: PlaybackSession, error: PlaybackException) {
        val position = player?.currentPosition ?: current.startPositionMs
        viewModelScope.launch {
            val next = try {
                current.replan(Replan.Failure(position, failureClass(error), error.errorCodeName))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ServerRefusal) {
                if (e.ended) return@launch leave(current, e)
                if (e.temporary && hasPlayed) return@launch reconnect(current)
                null
            } catch (e: java.io.IOException) {
                if (hasPlayed) return@launch reconnect(current)
                null
            } catch (e: Exception) {
                null
            }
            when {
                session !== current -> Unit // the user moved on meanwhile
                next != null -> swap(next)
                else -> fallBack(current, error)
            }
        }
    }

    /**
     * The connection to the server went: tries the same route again, waiting longer each time, and gives up after
     * about two minutes. A server that can't be asked for the same route has its stream loaded again.
     */
    private fun reconnect(current: PlaybackSession) {
        if (reconnectJob?.isActive == true || session !== current) return
        val position = player?.currentPosition ?: current.startPositionMs
        reconnectJob = viewModelScope.launch {
            // What a busy server last asked to wait, in place of the next step.
            var serverWait: Long? = null
            while (true) {
                val asked = serverWait
                serverWait = null
                val wait = if (asked != null) backoff.serverAsked(asked) else backoff.next()
                if (wait == null) {
                    val name = serverName(ref.source)
                    if (asked != null) fail("$name is busy. Try again in a moment.", "$name is busy.")
                    else fail("The connection to $name was lost.", "Lost the connection to $name.")
                    return@launch
                }
                showNotice(null, "Connection lost. Reconnecting…")
                delay(wait)
                if (session !== current) return@launch
                if (!current.canReconnect) {
                    player?.exo?.prepare()
                    return@launch
                }
                val next = try {
                    current.replan(Replan.Reconnect(position))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ServerRefusal) {
                    if (e.ended) return@launch leave(current, e)
                    if (e.temporary) {
                        serverWait = e.retryAfterMs ?: 0
                        continue
                    }
                    null
                } catch (e: java.io.IOException) {
                    continue
                } catch (e: Exception) {
                    null
                }
                if (session !== current) return@launch
                if (next != null) {
                    swap(next)
                } else {
                    // The session didn't survive (a restarted server): a new one, from the same place.
                    endSession()
                    start(request.copy(startPositionMs = position))
                }
                return@launch
            }
        }
    }

    /** The server ended this playback for good: stop, say why, and offer to start again from the same place. */
    private fun leave(current: PlaybackSession, refusal: ServerRefusal) {
        if (session !== current) return
        request = request.copy(startPositionMs = player?.currentPosition ?: current.startPositionMs)
        endSession(tellServer = false)
        player?.exo?.stop()
        _state.value = PlaybackProblem.ended(serverName(ref.source), refusal.kind)
    }

    private fun fallBack(current: PlaybackSession?, error: PlaybackException) {
        if (current != null && !current.isTranscode && !fellBackToTranscode) {
            // Direct play failed on this device (codec, profile or container): let the server transcode.
            fellBackToTranscode = true
            val position = player?.currentPosition ?: current.startPositionMs
            endSession()
            viewModelScope.launch {
                if (playerSettings.first().transcodeFallback) {
                    // After the picture failed to decode, copying it into the converted stream would fail again: the
                    // server re-encodes it. The sound is still copied where the server can, so passthrough stays.
                    val reencode = videoDecoderFailed(error)
                    start(request.copy(containers = emptySet(), startPositionMs = position, copyVideo = request.copyVideo && !reencode))
                } else {
                    fail("${PlaybackProblem.message("Playback failed", error)} Converting is turned off under Settings › Playback › Quality.", because(error))
                }
            }
        } else {
            fail(PlaybackProblem.message("Playback failed", error), because(error))
        }
    }

    /**
     * Why this server's copy didn't play, from the player's [error], for the notice on another server. The stream can
     * come from another address than the server's own (a relay), so this doesn't mark the server offline.
     */
    private fun because(error: PlaybackException): String =
        PlaybackProblem.because(serverName(ref.source), tv.halko.app.data.ServerReach.why(error))

    /**
     * A trailer that won't play is passed over. Otherwise, when another server has the title: a fresh play moves there
     * by itself, a resume asks first. Failing that, shows why. [because] starts the notice shown on the other server
     * ("Den is offline."); without it the notice only says where playback moved.
     */
    private fun fail(message: String, because: String? = null) {
        reloadSeek.cancel()
        val next = if (isTrailer) CinemaQueue.after(ref) else null
        if (next != null) {
            moveOn(next)
            return
        }
        val episode = _nowPlaying.value?.takeIf { it.type == tv.halko.app.core.model.MediaType.EPISODE }
        if (fallbacks.isEmpty() && episode != null && episodeFallbacks == null) {
            // The catalogue lists shows, not episodes: find this episode on the show's other servers first.
            episodeFallbacks = emptyList()
            viewModelScope.launch {
                episodeFallbacks = attempt { episodeElsewhere(episode) }.orEmpty()
                fail(message, because)
            }
            return
        }
        val position = currentPositionMs()
        val candidates = fallbacks.ifEmpty { episodeFallbacks.orEmpty() }
        when (val step = FallbackStep.next(candidates, resuming(), position ?: 0L, episode = episode != null)) {
            is FallbackStep.Auto -> moveTo(step.next, step.rest, position, because)
            is FallbackStep.Ask -> {
                offeredBecause = because
                offered = step
                _state.value = PlayerUiState.Failed(message, alternative = serverName(step.next.source))
            }
            FallbackStep.GiveUp -> _state.value = PlayerUiState.Failed(message)
        }
    }

    /** The viewer accepted playing from the other server [fail] offered, or chose to play here after all. */
    fun playAlternative() {
        if (hereOffered) {
            hereOffered = false
            seriesThere = null
            // Choosing this server over the show's own moves the show here.
            tv.halko.app.data.series.ChosenServer.mark(ref)
            intent.viewerAsked()
            start(request)
            return
        }
        val step = offered ?: return
        // An episode moved to another server by the viewer's choice moves its show there too.
        tv.halko.app.data.series.ChosenServer.mark(step.next)
        offered = null
        moveTo(step.next, step.rest, currentPositionMs(), offeredBecause)
    }

    /** The viewer chose the show's own server, in a lower quality, over this copy. */
    fun playOther() {
        val there = seriesThere ?: return
        seriesThere = null
        hereOffered = false
        PlayFallbacks[there] = listOf(ref)
        moveOn(there)
    }

    /**
     * Where this episode plays, if its show is being watched on another server: true when it's been sent there or the
     * viewer is being asked. Also applies the quality the show was watched at.
     */
    private suspend fun routeEpisode(source: MediaSource, title: TitleLookup<HalkoItem>?): Boolean {
        val notes = seriesNotes ?: return false
        if (isTrailer || ref in PlayQueue) return false
        val item = _nowPlaying.value ?: title?.forChecks()?.also { _nowPlaying.value = it } ?: return false
        if (item.type != tv.halko.app.core.model.MediaType.EPISODE) return false
        val showRef = item.showRef ?: return false
        val show = attempt { source.item(showRef) } ?: return false
        seriesShow = show
        val note = attempt { notes.find(show) } ?: return false
        seriesNote = note
        if (note.source == ref.source.value) {
            applySeriesQuality(note)
            return false
        }
        // Handed over after a failure, or the viewer chose this server: it plays here.
        if (handOverNotice != null || handedOverAt != null || tv.halko.app.data.series.ChosenServer.isChosen(ref, showRef)) return false
        val thereId = tv.halko.app.core.model.SourceId(note.source)
        val thereSource = registry[thereId] ?: return false
        val season = item.seasonNumber ?: return false
        val number = item.episodeNumber ?: return false
        var reachable = true
        val there = try {
            tv.halko.app.data.series.EpisodeFinder.find(thereSource, MediaRef(thereId, note.show), season, number)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reachable = false
            null
        }
        val thereName = serverName(thereId)
        val hereName = serverName(ref.source)
        val label = "S$season E$number"
        when (val route = tv.halko.app.data.series.EpisodeRoute.decide(item, note, there, reachable)) {
            tv.halko.app.data.series.EpisodeRoute.PlayHere -> return false
            is tv.halko.app.data.series.EpisodeRoute.Move -> {
                PlayFallbacks[route.ref] = listOf(ref)
                PlayFallbacks.handOver(route.ref, null, "Playing from $thereName, where you're watching this show")
                StillWatching.shared.handedOver()
                _playNext.value = route.ref
            }
            is tv.halko.app.data.series.EpisodeRoute.Lower -> {
                seriesThere = route.ref
                hereOffered = true
                _state.value = PlayerUiState.Failed(
                    "$label on $thereName, where you're watching this show, is only ${there?.resolution}. $hereName has it in ${item.resolution}.",
                    alternative = hereName,
                    other = thereName,
                )
            }
            tv.halko.app.data.series.EpisodeRoute.Missing -> {
                hereOffered = true
                _state.value = PlayerUiState.Failed("$label isn't on $thereName, where you're watching this show.", alternative = hereName)
            }
            tv.halko.app.data.series.EpisodeRoute.Unreachable -> {
                hereOffered = true
                _state.value = PlayerUiState.Failed("$thereName, where you're watching this show, isn't answering.", alternative = hereName)
            }
        }
        return true
    }

    /** The quality cap and server quality the show was watched at, unless this play was given its own. */
    private fun applySeriesQuality(note: tv.halko.app.data.series.SeriesNote) {
        if (!PlayOptionsStore[ref].isDefault) return
        note.maxBitrateKbps?.let { kbps ->
            PlayOptionsStore[ref] = PlayOptionsStore[ref].copy(maxBitrateKbps = kbps)
            request = request.copy(maxBitrateKbps = kbps)
        }
        seriesQuality = note.quality
    }

    /**
     * Notes the server and quality this episode plays at for its show. Only a play on the show's own server, a show's
     * first episode, or a server the viewer chose (including at a prompt) moves the note.
     */
    private fun rememberSeries() {
        val notes = seriesNotes ?: return
        val item = _nowPlaying.value ?: return
        if (item.type != tv.halko.app.core.model.MediaType.EPISODE || isTrailer) return
        val showRef = item.showRef ?: return
        appScope.launch {
            val show = seriesShow ?: registry[ref.source]?.let { attempt { it.item(showRef) } }?.also { seriesShow = it } ?: return@launch
            val note = seriesNote ?: attempt { notes.find(show) }
            if (!tv.halko.app.data.series.SeriesNotes.moves(note, ref.source.value, tv.halko.app.data.series.ChosenServer.isChosen(ref, showRef))) return@launch
            val next = tv.halko.app.data.series.SeriesNote(
                keys = tv.halko.app.data.series.SeriesNotes.keysOf(show),
                source = ref.source.value,
                show = show.ref.itemId,
                maxBitrateKbps = PlayOptionsStore[ref].maxBitrateKbps,
                quality = _stream.value?.quality,
                resolution = item.resolution,
                at = System.currentTimeMillis(),
            )
            seriesNote = next
            attempt { notes.remember(next) }
        }
    }

    /** The same episode on the show's other servers, highest priority first. */
    private suspend fun episodeElsewhere(episode: HalkoItem): List<MediaRef> {
        val season = episode.seasonNumber ?: return emptyList()
        val number = episode.episodeNumber ?: return emptyList()
        val show = seriesShow ?: episode.showRef?.let { s -> registry[ref.source]?.let { attempt { it.item(s) } } } ?: return emptyList()
        return showCopies(show).filter { it.ref.source != ref.source }.mapNotNull { copy ->
            val source = registry[copy.ref.source] ?: return@mapNotNull null
            attempt { tv.halko.app.data.series.EpisodeFinder.find(source, copy.ref, season, number) }?.ref
        }
    }

    /** Plays [next] in place of this copy; its notice says where playback moved and, given [because], why. */
    private fun moveTo(next: MediaRef, rest: List<MediaRef>, positionMs: Long?, because: String? = null) {
        endSession()
        PlayFallbacks[next] = rest
        PlayFallbacks.handOver(next, positionMs, PlaybackProblem.movedTo(because, serverName(next.source)), resuming = resuming())
        StillWatching.shared.handedOver()
        _playNext.value = next
    }

    /** Where playback is or was about to be; null when unknown (the server didn't answer before anything loaded). */
    private fun currentPositionMs(): Long? =
        player?.currentPosition?.takeIf { it > 0 } ?: request.startPositionMs
            ?: _nowPlaying.value?.watchState?.takeIf { !it.watched }?.positionMs?.takeIf { it > 0 } ?: knownResumeMs

    /** True when this playback continues an earlier one rather than starting fresh. */
    private fun resuming(): Boolean = knownResumeMs != null || (request.startPositionMs?.let { it > 0 }
        ?: (_nowPlaying.value?.watchState?.let { it.positionMs > 0 && !it.watched } == true))

    /**
     * Runs trailers first when cinema mode is on and a film is starting from the beginning. True when playback has
     * been handed to the first trailer.
     */
    private suspend fun startCinema(request: PlaybackRequest, title: TitleLookup<HalkoItem>?): Boolean {
        val settings = playerSettings.first()
        if (settings.cinemaTrailers <= 0 || settings.externalMedia) return false
        val item = _nowPlaying.value ?: title?.forChecks() ?: return false
        if (item.type != tv.halko.app.core.model.MediaType.MOVIE) return false
        val resuming = request.startPositionMs?.let { it > 0 } ?: (!item.watchState.watched && item.watchState.positionMs > 0)
        if (resuming) return false
        val trailers = attempt { cinemaTrailers(item, settings.cinemaTrailers) }.orEmpty()
        if (trailers.isEmpty()) return false
        // The film's turn comes later, in a new player: keep "start over" for it.
        if (request.startPositionMs == 0L) PlayOptionsStore.playFromStart(ref)
        CinemaQueue.start(ref, trailers)
        _playNext.value = trailers.first()
        return true
    }

    /** Leaves the remaining trailers out. */
    fun skipToFilm() {
        CinemaQueue.film()?.let(::moveOn)
    }

    /** A short reason for the server, from Media3's error code. */
    /** The video decoder couldn't start or decode (not the passing "resources reclaimed"). */
    private fun videoDecoderFailed(error: PlaybackException): Boolean =
        error is PictureMissing || error is androidx.media3.exoplayer.ExoPlaybackException &&
            error.type == androidx.media3.exoplayer.ExoPlaybackException.TYPE_RENDERER &&
            androidx.media3.common.MimeTypes.isVideo(error.rendererFormat?.sampleMimeType) &&
            error.errorCode in PlaybackException.ERROR_CODE_DECODER_INIT_FAILED until PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED

    private fun failureClass(error: PlaybackException): String = when (error.errorCode) {
        in PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED -> "decoder_failure"
        in PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED..PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED -> "audio_output_failure"
        in PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED..PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> "container_unsupported"
        in PlaybackException.ERROR_CODE_IO_UNSPECIFIED..PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "network_error"
        else -> "playback_failed"
    }

    /** Plays a replacement stream from the same server session (a replan), keeping the player and its settings. */
    private fun swap(next: PlaybackSession) {
        val view = player ?: return
        session = next
        checkSubtitleSearch(next)
        attach(view, next)
        profileSubtitlesDue = true
        view.exo.prepare()
        applyReloadSeek(view)
        _stream.value = _stream.value?.copy(transcoding = next.isTranscode, qualities = next.qualities)
    }

    /** Loads [s] into the player, on the title's timeline. */
    private fun attach(view: TimelinePlayer, s: PlaybackSession) {
        pictureJob?.cancel()
        pictureWatch.restart()
        view.retarget(s.timelineOffsetMs, s.durationMs, s.canSeekAnywhere)
        view.onReanchor = ::reanchor
        // Only while it waits to settle: once asked, the server may already have moved the stream.
        view.onSeekWithinStream = { if (!reanchorAsked) reanchorJob?.cancel() }
        view.onSeek = reloadSeek::seeked
        view.pendingSeekMs = null
        // Sidecar cues are on the title's timeline; a stream starting part-way in needs them shifted to match.
        offsets.sidecarShiftMs = if (s.subtitles.isNotEmpty()) s.timelineOffsetMs else 0
        view.exo.setMediaItem(mediaItemFor(s), s.startPositionMs)
    }

    private var reanchorJob: Job? = null
    private var reanchorAsked = false

    /**
     * A seek beyond what a server-anchored stream holds: once the remote settles, ask the server for a stream from
     * there. A server that can't replan gets a new session from that spot instead.
     */
    private fun reanchor(titleMs: Long) {
        reanchorJob?.cancel()
        reanchorAsked = false
        reanchorJob = viewModelScope.launch {
            delay(REANCHOR_SETTLE_MS)
            val current = session ?: return@launch
            reanchorAsked = true
            // A seek from now on lands on the old stream; it is carried over to the new one when that is in.
            reloadSeek.begin()
            val next = replanned(current, Replan.Seek(titleMs))
            // Whatever replaced the session (a quality change, leaving) owns the seek tracker now.
            if (session !== current) return@launch
            if (next != null) {
                swap(next)
            } else {
                endSession()
                player?.exo?.stop()
                start(request.copy(startPositionMs = titleMs))
            }
        }
    }

    /** A replan the viewer asked for; a session the server has ended is left. Null when there's no new stream. */
    private suspend fun replanned(current: PlaybackSession, change: Replan): PlaybackSession? = try {
        current.replan(change)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ServerRefusal) {
        if (e.ended) leave(current, e)
        null
    } catch (e: Exception) {
        null
    }

    /** Picks one of the server's quality choices ([StreamInfo.qualities]); null goes back to automatic. */
    fun setServerQuality(label: String?) {
        val current = session ?: return
        val position = player?.currentPosition ?: 0L
        reloadSeek.begin()
        viewModelScope.launch {
            val next = replanned(current, Replan.Quality(position, label ?: "auto"))
            if (session !== current) return@launch reloadSeek.cancel()
            if (next == null) {
                reloadSeek.cancel()
                return@launch showNotice("Couldn't change the quality", "The server didn't offer that quality. Playing on as before.")
            }
            swap(next)
            _stream.value = _stream.value?.copy(quality = label)
            rememberSeries()
        }
    }

    /** Debug builds only: a state line in the log and commands by broadcast, for scripted playback checks. */
    private val probe = PlaybackProbe(
        app,
        status = {
            val st = _stream.value
            PlaybackProbe.Status(
                ref = (_nowPlaying.value?.ref ?: ref).let { r -> "${android.net.Uri.encode(r.source.value)}/${android.net.Uri.encode(r.itemId)}" },
                state = _state.value::class.simpleName.orEmpty(),
                transcoding = st?.transcoding,
                quality = st?.quality ?: st?.maxBitrateKbps?.let { "${it}kbps" } ?: "original",
                error = (_state.value as? PlayerUiState.Failed)?.message,
            )
        },
        player = { player },
        setQuality = ::setQuality,
    )

    init {
        StillWatching.shared.opened()
        start(request)
        handOverNotice?.let { showNotice(null, it) }
        probe.start()
    }

    fun retry() {
        // Asked because the show's server didn't answer: ask it again.
        if (hereOffered) {
            hereOffered = false
            seriesThere = null
            seriesChecked = false
        }
        // Start again where the viewer had got to, not where this playback first began.
        if (!isTrailer) player?.currentPosition?.takeIf { it > 0 }?.let { request = request.copy(startPositionMs = it) }
        reloadSeek.cancel()
        endSession()
        fellBackToTranscode = false
        recoveries.reset()
        intent.viewerAsked()
        start(request)
    }

    private fun start(initialRequest: PlaybackRequest) {
        streamStartedAtPlayedMs = playedSoFarMs()
        reconnectJob?.cancel()
        backoff.reset()
        hasPlayed = false
        request = initialRequest
        _state.value = PlayerUiState.Loading
        viewModelScope.launch {
            val passthrough = playerSettings.first().audioPassthrough
            val styledSubtitles = StyledSubtitles.enabled(playerSettings.first().subtitleAssAsAuthored)
            followProfileSubtitles = playerSettings.first().subtitleChoiceFromServer
            val source = registry[ref.source]
            if (source == null) {
                fail("This server is no longer available.")
                return@launch
            }
            // The title (for its show's remembered languages, and the checks below) loads alongside the rest, once.
            val titleLookup = if (_nowPlaying.value == null) TitleLookup(this) { source.item(ref) } else null
            if (!seriesChecked) {
                seriesChecked = true
                if (routeEpisode(source, titleLookup)) return@launch
            }
            val playbackRequest = outputRequest(
                request.copy(
                    assStyling = styledSubtitles,
                    audioPicked = audioPickedByHand || options.audio != null || pendingAudio != null,
                ),
                playerSettings.first(),
                passthrough,
                AudioOutput.supports(app),
            )
            sentRequest = playbackRequest
            if (!cinemaConsidered) {
                cinemaConsidered = true
                if (startCinema(playbackRequest, titleLookup)) return@launch
            }
            // The last session's stop reaches the server first, or the server can end this one when it handles it.
            PendingStops.shared.await(ref.source.value)
            val newSession = try {
                // Leaving while the server answers closes the session it opened, rather than leaving it running.
                openOrClose(open = { source.startPlayback(ref, playbackRequest) }, close = { closeUnused(it) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Only a failure to reach the server is noted: an error raised before any request says nothing about it.
                val why = tv.halko.app.data.ServerReach.why(e).also { w -> if (w != null) reach?.note(ref.source, w) }
                fail(PlaybackProblem.startFailed(serverName(ref.source), why, e), PlaybackProblem.because(serverName(ref.source), why))
                return@launch
            }
            reach?.answered(ref.source)
            val title = try {
                titleLookup?.await()
            } catch (e: CancellationException) {
                closeUnused(newSession)
                throw e
            }
            title?.let { _nowPlaying.value = it }
            session = newSession
            if (startedFromMs == null) startedFromMs = newSession.startPositionMs + newSession.timelineOffsetMs
            if (playerSettings.first().externalMedia) {
                reloadSeek.cancel()
                playElsewhere(newSession)
                return@launch
            }
            checkSubtitleSearch(newSession)
            listenForCommands(newSession)
            launch { _serverSubtitleStyle.value = attempt { source.subtitleAppearance() } }
            loadPreviews(newSession)
            _stream.value = StreamInfo(
                newSession.isTranscode,
                shownQuality(),
                newSession.markers,
                chapters = newSession.chapters,
                qualities = newSession.qualities,
            )
            val view = player ?: TimelinePlayer(buildPlayer(newSession.headers, passthrough, styledSubtitles)).also { player = it; applyTrackChoices(it); openMediaSession(it) }
            attach(view, newSession)
            profileSubtitlesDue = true
            view.exo.prepare()
            applyReloadSeek(view)
            // Not while Halko is out of sight (Home pressed while this loaded), nor after the viewer paused.
            view.playWhenReady = intent.playOnLoad()
            _state.value = PlayerUiState.Ready(view)
            startPeriodicReports()
            startOverlay(source, newSession)
            seriesQuality?.let { wanted ->
                seriesQuality = null
                if (newSession.qualities.any { it.label == wanted }) setServerQuality(wanted)
            }
            rememberSeries()
        }
    }

    /**
     * Title-page audio and subtitle choices, as preferences Media3 applies when the tracks arrive. Without them, an
     * episode uses the languages last picked for its show.
     */
    private fun applyTrackChoices(exo: Player) {
        val remembered = showKey()?.let { trackMemory?.get(it) }
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().apply {
            (PlayOptions.languageTag(options.audioLanguage) ?: remembered?.audioLanguage)?.let { setPreferredAudioLanguage(it) }
            when {
                options.subtitlesOff -> setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                options.subtitleLanguage != null || options.subtitle != null -> {
                    setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    PlayOptions.languageTag(options.subtitleLanguage)?.let { setPreferredTextLanguage(it) }
                }
                remembered?.subtitlesOff == true -> setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                remembered?.subtitleLanguage != null -> {
                    setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    setPreferredTextLanguage(remembered.subtitleLanguage)
                }
            }
        }.build()
    }

    /** Selects the exact subtitle track picked on the title page, once; its language preference stays as the fallback. */
    private fun applyPendingSubtitle(tracks: androidx.media3.common.Tracks) {
        val index = pendingSubtitle ?: return
        val p = player ?: return
        if (tracks.groups.none { it.type == C.TRACK_TYPE_TEXT }) return
        pendingSubtitle = null
        PlayerTracks.textOverride(tracks, index, PlayOptions.languageTag(options.subtitleLanguage))?.let { override ->
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setOverrideForType(override).build()
        }
    }

    /**
     * Turns subtitles on or off the way the server's profile has them, unless they were chosen on this TV: for this
     * playback, on the title page, or earlier in the same show.
     */
    private fun applyProfileSubtitles(tracks: androidx.media3.common.Tracks) {
        val preference = session?.subtitlePreference ?: return
        val view = player ?: return
        if (!followProfileSubtitles || subtitlesChosenHere) return
        val remembered = showKey()?.let { trackMemory?.get(it) }
        if (remembered != null && (remembered.subtitlesOff || remembered.subtitleLanguage != null)) return
        val audio = PlayOptions.languageTag(options.audioLanguage)
            ?: tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                .firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).language } }
        val offered = PlayerTracks.subtitles(tracks)
        val chosen = preference.choose(offered.map { it.second }, audio)
        view.exo.trackSelectionParameters = view.exo.trackSelectionParameters.buildUpon().apply {
            clearOverridesOfType(C.TRACK_TYPE_TEXT)
            setTrackTypeDisabled(C.TRACK_TYPE_TEXT, chosen == null)
            if (chosen != null) setOverrideForType(offered[chosen].first)
        }.build()
    }

    /** "profile/server/show" for an episode; null for films. */
    private fun showKey(): String? {
        val show = _nowPlaying.value?.showTitle?.takeIf { it.isNotBlank() } ?: return null
        return "${profileId()}/${ref.source.value}/$show"
    }

    private fun rememberTracks(tracks: androidx.media3.common.Tracks) {
        val key = showKey() ?: return
        val memory = trackMemory ?: return
        fun selected(type: Int) = tracks.groups.filter { it.type == type && it.isSelected }
            .firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } }
        val audio = selected(C.TRACK_TYPE_AUDIO)?.language
        val text = selected(C.TRACK_TYPE_TEXT)
        val textDisabled = player?.trackSelectionParameters?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) == true
        memory[key] = TrackMemory.Choice(
            audioLanguage = audio?.takeUnless { it == C.LANGUAGE_UNDETERMINED },
            subtitleLanguage = text?.language?.takeUnless { it == C.LANGUAGE_UNDETERMINED },
            subtitlesOff = text == null && textDisabled,
        )
    }

    private fun loadPreviews(s: PlaybackSession) {
        val client = http ?: return
        if (_previews.value != null) return
        viewModelScope.launch {
            _previews.value = attempt { s.seekPreviews() }?.let { SeekPreviewLoader(client, it) }
        }
    }

    /** The cap the Quality menu ticks: one buffering lowered the stream to, else the viewer's own choice. */
    private fun shownQuality(): Int? = bufferWatch?.lowered ?: PlayOptionsStore[ref].maxBitrateKbps

    /** Changes the quality cap mid-play: a new server session from the current position. */
    fun setQuality(kbps: Int?) {
        // The quality already playing (as after "Playback keeps buffering", to keep it): no need to restart.
        val same = kbps == shownQuality()
        PlayOptionsStore[ref] = PlayOptionsStore[ref].copy(maxBitrateKbps = kbps)
        bufferWatch?.viewerChose(kbps)
        if (same) return
        restartAt(kbps ?: deviceRequest.maxBitrateKbps)
    }

    private fun buildPlayer(headers: Map<String, String>, passthrough: AudioPassthrough, styledSubtitles: Boolean): ExoPlayer {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("Halko")
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)
            // A server starting a transcode (a 4K tone-map on a NAS) can take 15 s or more for its first segment.
            .setReadTimeoutMs(30_000)
        val placed = ResolvingDataSource.Factory(http) { spec ->
            val asked = spec.uri.toString()
            val address = addressInUse(asked)
            if (address == asked) spec else spec.withUri(Uri.parse(address))
        }
        val data = DefaultDataSource.Factory(app, placed)
        return ExoPlayer.Builder(app, HalkoRenderersFactory(app, passthrough, offsets, styledSubtitles))
            .setMediaSourceFactory(if (styledSubtitles) StyledSubtitles.mediaSourceFactory(data) else DefaultMediaSourceFactory(data))
            .setLoadControl(boundedLoadControl())
            // Takes the sound from other apps and gives it up for calls, the voice button and other media: a short
            // interruption pauses or lowers the film, another app starting to play pauses it.
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { it.addListener(listener) }
    }

    private fun mediaItemFor(s: PlaybackSession): MediaItem {
        val subtitles = s.subtitles.mapNotNull { track ->
            val url = track.url ?: return@mapNotNull null
            val mime = track.mimeType?.takeIf { it in SUPPORTED_SIDECAR_MIMES } ?: return@mapNotNull null
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(url))
                .setId(track.id)
                .setMimeType(mime)
                .setLanguage(track.language)
                .setLabel(track.label)
                .setSelectionFlags(0)
                .build()
        }
        return MediaItem.Builder()
            .setUri(s.url)
            .apply { if (s.isTranscode) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setSubtitleConfigurations(subtitles)
            // A replan or reconnect loads a new item: it carries the title so the system's "now playing" keeps it.
            .apply { _nowPlaying.value?.let { setMediaMetadata(metadataFor(it)) } }
            .build()
    }

    /**
     * Drives the skip button (intro/recap) and the Up Next card (from the credits marker,
     * or the last 30 seconds when the server has no credits marker).
     */
    private fun startOverlay(source: MediaSource, s: PlaybackSession) {
        overlayJob?.cancel()
        overlayJob = viewModelScope.launch {
            if (_nowPlaying.value == null) _nowPlaying.value = attempt { source.item(ref) }
            _nowPlaying.value?.let(::publishMetadata)
            // Shuffle play follows its own order, and stops at its end.
            val queued = ref in PlayQueue
            if (nextEpisode == null) {
                nextEpisode = when {
                    isTrailer -> CinemaQueue.after(ref)?.let { next -> registry[next.source]?.let { attempt { it.item(next) } } }
                    queued -> PlayQueue.after(ref)?.let { attempt { source.item(it) } }
                    else -> attempt { source.nextEpisode(ref) }
                }
            }
            if (isTrailer) _overlay.value = PlayerOverlay(trailer = true)
            _hasNext.value = nextEpisode != null
            if (queued) {
                if (previousEpisode == null) previousEpisode = PlayQueue.before(ref)?.let { attempt { source.item(it) } }
                _hasPrevious.value = previousEpisode != null
            } else if (_nowPlaying.value?.type == tv.halko.app.core.model.MediaType.EPISODE) {
                if (previousEpisode == null) previousEpisode = attempt { source.previousEpisode(ref) }
                _hasPrevious.value = previousEpisode != null
                if (_episodes.value.isEmpty()) _episodes.value = attempt { source.seasonEpisodes(ref) }.orEmpty()
            }
            val upNext = UpNextCountdown(UP_NEXT_COUNTDOWN_S)
            while (isActive) {
                delay(OVERLAY_TICK_MS)
                val p = player ?: continue
                if (isTrailer) continue
                publishNowPlaying()
                val settings = playerSettings.first()
                val position = p.currentPosition
                val duration = p.duration.takeIf { it != C.TIME_UNSET && it > 0 }

                val skip = s.markers.firstOrNull { it.type != PlaybackMarker.Type.CREDITS && it.contains(position) }
                if (skip != null && settings.introSkip.jumpsPast(skippedAlready = skip in skipped)) {
                    skipped += skip
                    p.seekTo(skip.endMs)
                    continue
                }

                val next = nextEpisode
                val creditsStart = s.markers.firstOrNull { it.type == PlaybackMarker.Type.CREDITS }?.startMs
                    ?: duration?.minus(UP_NEXT_FALLBACK_MS)
                val inCredits = next != null && !upNextDismissed && creditsStart != null && position >= creditsStart
                trustedPosition()
                // After the position leapt ahead by itself, the next episode waits for the viewer; so it does once
                // enough episodes have started by themselves with nothing pressed.
                val asking = settings.autoPlayNext && StillWatching.shared.asks(settings.stillWatchingAfter)
                val autoPlay = settings.autoPlayNext && !clock.jumped && !asking
                val countdown = upNext.tick(System.currentTimeMillis(), inCredits, autoPlay, p.isPlaying)
                if (countdown == 0 && next != null) {
                    StillWatching.shared.startedByItself(next.ref)
                    moveOn(next.ref)
                    break
                }
                _overlay.value = PlayerOverlay(
                    skip = skip?.takeIf { settings.introSkip.offersButton(skippedAlready = it in skipped) },
                    upNext = next?.takeIf { inCredits },
                    countdown = countdown,
                    stillWatching = asking && inCredits && next != null,
                )
            }
        }
    }

    fun skip() {
        val marker = _overlay.value.skip ?: return
        skipped += marker
        player?.seekTo(marker.endMs)
        _overlay.value = _overlay.value.copy(skip = null)
    }

    fun playNextNow() {
        StillWatching.shared.viewerHere()
        nextEpisode?.let { moveOn(it.ref) }
    }

    /** A key or touch on the player screen: someone is watching ([StillWatching]). */
    fun viewerHere() = StillWatching.shared.viewerHere()

    fun playPrevious() {
        previousEpisode?.let { moveOn(it.ref) }
    }

    /** Switches to another episode from the in-player list. */
    fun playEpisode(episode: MediaRef) {
        if (episode != ref) moveOn(episode)
    }

    fun dismissUpNext() {
        upNextDismissed = true
        _overlay.value = _overlay.value.copy(upNext = null, countdown = null)
    }

    private suspend inline fun <T> attempt(crossinline block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /**
     * Servers expect a heartbeat; this keeps "Now Playing" and resume points fresh. A paused viewer reports less
     * often, which keeps the session alive and is how the server says it has ended.
     */
    private fun startPeriodicReports() {
        reportingJob?.cancel()
        reportingJob = viewModelScope.launch {
            var paused = 0
            while (isActive) {
                delay(REPORT_INTERVAL_MS)
                val p = player ?: continue
                if (p.isPlaying) {
                    paused = 0
                    recoveries.played(REPORT_INTERVAL_MS)
                    report(PlayerState.PLAYING)
                    if (!announced) announcePlaying()
                } else if (p.playbackState == Player.STATE_READY && ++paused % PAUSED_REPORT_EVERY == 0) {
                    // Paused, or held by another app's sound (a call): either way the session is kept alive.
                    report(PlayerState.PAUSED)
                }
            }
        }
    }

    private fun report(state: PlayerState) {
        val s = session ?: return
        val p = player ?: return
        // A trailer leaves no resume point behind.
        val duration = p.duration.takeIf { it != C.TIME_UNSET } ?: return
        // Before the play counts as started, the server hears where it began, so a short look can't move a resume point.
        val position = if (isTrailer) 0L else watchPoints(s).reportPosition(trustedPosition() ?: return, startedFromMs)
        reportsInFlight.track(appScope.launch {
            try {
                s.reportProgress(position, duration, state)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ServerRefusal) {
                if (e.ended) viewModelScope.launch { leave(s, e) }
            } catch (e: Exception) {
                // A missed report is made up by the next one.
            }
        })
    }

    /** Progress for the tracking services: 100 once finished, otherwise under the point where they'd count it watched. */
    private fun progressPercent(s: PlaybackSession? = session): Float =
        watchPoints(s).scrobblePercent(trustedPosition() ?: return 0f)

    private fun scrobble(action: ScrobbleEvent.Action, s: PlaybackSession? = session) {
        if (isTrailer) return
        onScrobble(ref, action, progressPercent(s))
    }

    /** Sends the final position and closes the server session (stops any transcode). */
    private fun endSession(keepListening: Boolean = false, tellServer: Boolean = true) {
        val s = session ?: return
        val points = watchPoints(s)
        // A play too short to have been announced isn't sent as a stop either, unless it reached the end.
        if (announced || trustedPosition()?.let(points::finished) == true) scrobble(ScrobbleEvent.Action.STOP, s)
        session = null
        reportingJob?.cancel()
        if (!keepListening) remoteJob?.cancel()
        val p = player
        // A finished play is sent as the full runtime, a short one as where it began; with no player yet, where the
        // session starts, so a resume point the viewer never moved is kept (the server's own, when the request named none).
        val position = if (isTrailer) 0L else trustedPosition()?.let { points.stopPosition(it, startedFromMs) }
            ?: unplayedStopMs(s)
        if (!isTrailer) p?.duration?.takeIf { it != C.TIME_UNSET }?.let { duration ->
            val item = _nowPlaying.value
            onStopped(item?.ref ?: ref, position, duration, item?.showRef)
        }
        val duration = p?.duration?.takeIf { it != C.TIME_UNSET } ?: 0L
        if (tellServer) {
            if (!isTrailer) PendingStops.shared.stopped(profileId(), _nowPlaying.value?.ref ?: ref, position.takeUnless { duration > 0 && it >= duration })
            sendStop { s.stop(position, duration) }
        }
    }

    /**
     * Closes a session the viewer left before it played, where the session starts: a stop at 0 would make some servers
     * forget a resume point the viewer never moved.
     */
    private fun closeUnused(s: PlaybackSession) {
        sendStop { s.stop(unplayedStopMs(s), 0) }
    }

    /**
     * Moves on to [next], in a player screen of its own. The stop goes first: this player is only cleared once its screen
     * has gone, and by then the next one has looked for stops to wait for and started. A server still converting for this
     * one would end the next one's stream, or refuse it. The player stops too, so it doesn't read a stream that is gone.
     */
    private fun moveOn(next: MediaRef) {
        reconnectJob?.cancel()
        endSession()
        player?.exo?.stop()
        _playNext.value = next
    }

    /**
     * Sends a session's stop without waiting for it; the next start on this server waits ([PendingStops]). The stop goes
     * after any progress report still on its way, so a late report can't reach the server after it.
     */
    private fun sendStop(stop: suspend () -> Unit) {
        PendingStops.shared.track(ref.source.value, appScope.launch { reportsInFlight.settle(); attempt { stop() } })
    }

    fun pause() {
        player?.pause()
    }

    /** The player went out of sight (Home, or another app on top): pause, and start nothing until it is back. */
    fun onBackground() {
        intent.onStop(hasPlayer = player != null)
        player?.pause()
    }

    /** The player is on screen again: a stream that loaded while away starts now; a paused one stays paused. */
    fun onForeground() {
        if (intent.onStart(playerWants = player?.playWhenReady)) player?.play()
    }

    /** Google TV's "now playing", plus remote, headset and voice control ("pause", "skip forward 30 seconds"). */
    private fun openMediaSession(exo: Player) {
        mediaSession = runCatching { MediaSession.Builder(app, exo).setId("media-${System.identityHashCode(this)}").build() }.getOrNull()
    }

    /** Title and artwork for the system's "now playing", once the title's details are in. */
    private fun publishMetadata(item: HalkoItem) {
        val p = player ?: return
        val current = p.currentMediaItem ?: return
        p.replaceMediaItem(p.currentMediaItemIndex, current.buildUpon().setMediaMetadata(metadataFor(item)).build())
    }

    private fun metadataFor(item: HalkoItem): androidx.media3.common.MediaMetadata {
        val second = nowPlayingSubtitle(item)
        return androidx.media3.common.MediaMetadata.Builder()
            .setTitle(item.title)
            .setDisplayTitle(item.title)
            .setSubtitle(second)
            .setArtist(second)
            .apply { sessionArtwork(item.artwork.backdrop, item.artwork.poster) { tv.halko.app.tv.ArtworkProvider.publicUri(app, it).toString() }?.let { setArtworkUri(Uri.parse(it)) } }
            .build()
    }

    override fun onCleared() {
        probe.stop()
        overlayJob?.cancel()
        // Leaving shuffle play (rather than moving on to its next title) ends it.
        if (ref in PlayQueue && _playNext.value == null) PlayQueue.clear()
        if (isTrailer && _playNext.value == null) CinemaQueue.clear()
        recordHistory()
        endSession()
        mediaSession?.release()
        mediaSession = null
        player?.exo?.removeListener(listener)
        player?.release()
        player = null
    }

    private companion object {
        /** Buffering this soon after a seek is the seek, not the connection. */
        private const val SEEK_SETTLE_MS = 3_000L

        const val REPORT_INTERVAL_MS = 10_000L
        /** While paused, every third interval: well inside the server's idle limits. */
        const val PAUSED_REPORT_EVERY = 3
        const val OVERLAY_TICK_MS = 500L
        /** How long the remote must rest before a seek outside a server stream asks for a new one. */
        const val REANCHOR_SETTLE_MS = 600L
        /** Replans asked for after playback errors, before falling back to a new session. */
        const val MAX_RECOVERIES = 3
        /** Playing this long without an error gives the recoveries back. */
        const val RECOVERIES_RESET_MS = 60_000L
        const val UP_NEXT_FALLBACK_MS = 30_000L
        const val UP_NEXT_COUNTDOWN_S = UP_NEXT_SECONDS
        const val MAX_OFFSET_MS = 10_000L
        /** How long a message from the server stays on screen. */
        const val NOTICE_MS = 10_000L
        val SUPPORTED_SIDECAR_MIMES = setOf(MimeTypes.APPLICATION_SUBRIP, MimeTypes.TEXT_SSA, MimeTypes.TEXT_VTT)
    }
}
