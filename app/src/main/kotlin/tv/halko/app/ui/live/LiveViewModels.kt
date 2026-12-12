// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import android.app.Application
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.iptv.IptvManager
import tv.halko.app.data.iptv.PlaylistStatus
import tv.halko.app.data.settings.LiveSettings
import tv.halko.app.data.settings.SettingsRepository
import tv.halko.app.player.PlayerUiState
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.iptv.IptvUserAgents
import tv.halko.app.provider.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A group in the Live TV sidebar. [key] is stable across reloads. */
data class LiveGroup(val key: String, val title: String, val playlist: SourceId?, val groupId: String?) {
    companion object {
        val FAVOURITES = LiveGroup("fav", "Favourites", null, null)
        val RECENT = LiveGroup("recent", "Recent", null, null)
        val ALL = LiveGroup("all", "All channels", null, null)
    }
}

data class LiveChannelRow(
    val channel: Channel,
    val now: Programme?,
    val next: Programme?,
    /** Guide entries in the loaded window (past hours to +12h), EPG shift applied. */
    val programmes: List<Programme> = emptyList(),
    val favourite: Boolean = false,
)

data class LiveUiState(
    val loading: Boolean = true,
    val hasPlaylists: Boolean = true,
    val groups: List<LiveGroup> = emptyList(),
    val selected: LiveGroup = LiveGroup.ALL,
    val rows: List<LiveChannelRow> = emptyList(),
    val settings: LiveSettings = LiveSettings(),
    /** Start of the loaded guide window. */
    val windowStartMs: Long = 0,
    /** Programmes with a reminder, as [reminderKey]s. */
    val reminders: Set<String> = emptySet(),
    /** The channel watched last ("playlist/id"); the guide and list put focus on it. */
    val currentKey: String? = null,
)

fun channelKey(channel: Channel) = "${channel.playlist.value}/${channel.id}"

fun reminderKey(channel: Channel, startMs: Long) = "${channel.playlist.value}/${channel.id}/$startMs"


/** Channels of a sidebar group; shared by the guide and the player's channel switching. */
internal fun IptvManager.channelsFor(groupKey: String?): List<Channel> = when {
    groupKey.isNullOrEmpty() || groupKey == LiveGroup.ALL.key -> visibleChannels()
    groupKey == LiveGroup.FAVOURITES.key -> favourites()
    groupKey == LiveGroup.RECENT.key -> recentChannels()
    else -> {
        val playlist = groupKey.substringBefore('/')
        val group = groupKey.substringAfter('/')
        channels(SourceId(playlist), group)
    }
}

/** Whether [other] is this channel: the same one in the same playlist. */
internal fun Channel.isSameAs(other: Channel?): Boolean = other != null && playlist == other.playlist && id == other.id

/** Channels after a playlist update, to find the ones known before it. */
internal class UpdatedChannels(all: List<Channel>) {
    private val byId = all.associateBy { it.playlist to it.id }
    private val byName = all.groupBy { Triple(it.playlist, it.name, it.epgId) }

    /**
     * [old] as it is now, or null if it has gone. An M3U channel's id is its address, which a provider may change
     * with every update, so a new id is matched by name, and by number when several channels share the name.
     */
    fun find(old: Channel): Channel? {
        byId[old.playlist to old.id]?.let { return it }
        val named = byName[Triple(old.playlist, old.name, old.epgId)].orEmpty()
        return named.singleOrNull() ?: named.singleOrNull { it.number == old.number }
    }
}

/** Guide for [channels] with the user's EPG time shift applied to every programme. */
internal fun IptvManager.shiftedGuide(channels: List<Channel>, fromMs: Long, toMs: Long, shiftHours: Int): Map<Channel, List<Programme>> {
    val shift = shiftHours * HOUR_MS
    return guide(channels, fromMs - shift, toMs - shift).mapValues { (_, list) ->
        if (shift == 0L) list else list.map { it.copy(startEpochMs = it.startEpochMs + shift, endEpochMs = it.endEpochMs + shift) }
    }
}

internal const val HOUR_MS = 60 * 60 * 1000L
/** How close to live a started-over programme can be followed. */
private const val LIVE_EDGE_MS = 30_000L
/** Pause after the last skip press before seeking. */
private const val SEEK_SETTLE_MS = 700L

class LiveTvViewModel(
    private val manager: IptvManager,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(LiveUiState())
    val state: StateFlow<LiveUiState> = _state.asStateFlow()
    private val selection = MutableStateFlow<LiveGroup?>(null)
    private val ticks = MutableStateFlow(0)

    init {
        viewModelScope.launch {
            combine(manager.playlists, manager.revision, selection, settingsRepository.live, ticks) { playlists, _, selected, settings, _ ->
                Triple(playlists, selected, settings)
            }.collectLatest { (playlists, selected, settings) -> load(playlists, selected, settings) }
        }
    }

    fun select(group: LiveGroup) {
        selection.value = group
    }

    /** Reload "now" (e.g. when returning to the screen). */
    fun refresh() {
        ticks.update { it + 1 }
    }

    fun toggleReminder(channel: Channel, programme: Programme) {
        viewModelScope.launch(Dispatchers.IO) { manager.toggleReminder(channel, programme) }
    }

    fun toggleFavourite(channel: Channel) {
        viewModelScope.launch(Dispatchers.IO) { manager.setFavourite(channel, !manager.isFavourite(channel)) }
    }

    /** Hides [channel] from the lists and the guide, as Settings › Live TV & guide › Manage channels does. */
    fun hideChannel(channel: Channel) {
        viewModelScope.launch(Dispatchers.IO) { manager.setChannelHidden(channel.playlist, channel.id, true) }
    }

    private suspend fun load(playlists: List<SourceConfig>, requested: LiveGroup?, settings: LiveSettings) {
        if (playlists.isEmpty()) {
            _state.value = LiveUiState(loading = false, hasPlaylists = false, settings = settings)
            return
        }
        val names = playlists.associate { it.id to tv.halko.app.ui.sources.shownName(it) }
        val now = System.currentTimeMillis()
        val from = now - settings.guidePastHours * HOUR_MS
        val last = withContext(Dispatchers.IO) { manager.lastChannel() }
        val (groups, rows, selected) = withContext(Dispatchers.IO) {
            val favourites = manager.favourites()
            val favouriteKeys = favourites.map { it.playlist to it.id }.toSet()
            val multiple = playlists.size > 1
            val groups = buildList {
                if (favourites.isNotEmpty()) add(LiveGroup.FAVOURITES)
                if (settings.showAllAndRecentGroups) {
                    if (manager.recentChannels().isNotEmpty()) add(LiveGroup.RECENT)
                    add(LiveGroup.ALL)
                }
                manager.visibleGroups().forEach { g ->
                    val title = if (multiple) "${g.name} · ${names[g.playlist] ?: ""}" else g.name
                    add(LiveGroup("${g.playlist.value}/${g.id}", title, g.playlist, g.id))
                }
            }
            // Until a group is picked, open on the one the current channel was watched in.
            val selected = requested?.let { r -> groups.firstOrNull { it.key == r.key } }
                ?: last?.second?.let { k -> groups.firstOrNull { it.key == k } }
                // That group is hidden (Recent / All): the channel's own group instead.
                ?: last?.first?.let { ch -> ch.groupId?.let { g -> groups.firstOrNull { it.key == "${ch.playlist.value}/$g" } } }
                ?: groups.firstOrNull { it == LiveGroup.FAVOURITES }
                // With Recent and All hidden, the first of your own groups (All when there are none).
                ?: groups.firstOrNull() ?: LiveGroup.ALL
            val channels = manager.channelsFor(selected.key)
            val guide = manager.shiftedGuide(channels, from, now + 12 * HOUR_MS, settings.epgShiftHours)
            val rows = channels.map { ch ->
                val programmes = guide[ch].orEmpty()
                val current = programmes.firstOrNull { it.isLiveAt(now) }
                LiveChannelRow(
                    channel = ch,
                    now = current,
                    next = programmes.firstOrNull { it.startEpochMs >= (current?.endEpochMs ?: now) },
                    programmes = programmes,
                    favourite = (ch.playlist to ch.id) in favouriteKeys,
                )
            }
            Triple(groups, rows, selected)
        }
        val reminders = withContext(Dispatchers.IO) { manager.reminders() }
            .map { "${it.playlist.value}/${it.channelId}/${it.startEpochMs}" }.toSet()
        _state.value = LiveUiState(
            reminders = reminders,
            loading = false,
            groups = groups,
            selected = selected,
            rows = rows,
            settings = settings,
            windowStartMs = from,
            currentKey = last?.first?.let(::channelKey),
        )
    }
}

class PlaylistsViewModel(private val manager: IptvManager) : ViewModel() {
    val playlists: StateFlow<List<SourceConfig>> = manager.playlists
    val status: StateFlow<Map<SourceId, PlaylistStatus>> = manager.status

    fun refresh(id: SourceId) {
        viewModelScope.launch { manager.refresh(id) }
    }

    fun rename(id: SourceId, name: String) {
        viewModelScope.launch { manager.rename(id, name) }
    }

    fun remove(id: SourceId) {
        viewModelScope.launch { manager.remove(id) }
    }
}

sealed interface AddPlaylistState {
    data object Editing : AddPlaylistState
    data object Checking : AddPlaylistState
    data class Failed(val message: String) : AddPlaylistState
    data object Added : AddPlaylistState
}

/** Generic "fill in the provider's fields, then validate" form, used for playlists and form-configured sources. */
class AddPlaylistViewModel(
    val fields: List<tv.halko.app.provider.ConfigField>,
    private val submitter: suspend (Map<String, String>) -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow<AddPlaylistState>(AddPlaylistState.Editing)
    val state: StateFlow<AddPlaylistState> = _state.asStateFlow()

    fun submit(values: Map<String, String>) {
        if (_state.value == AddPlaylistState.Checking) return
        _state.value = AddPlaylistState.Checking
        viewModelScope.launch {
            _state.value = try {
                submitter(values)
                AddPlaylistState.Added
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProviderException) {
                AddPlaylistState.Failed(e.message ?: "Couldn't add the playlist.")
            } catch (e: Exception) {
                AddPlaylistState.Failed("Couldn't add the playlist. Check the details and your connection.")
            }
        }
    }
}

data class LiveInfo(val channel: Channel, val now: Programme?, val next: Programme?, val position: String)

/** Where playback is inside a catch-up or started-over programme. [seeking] while a skip is being gathered. */
data class ReplayPosition(val positionMs: Long, val durationMs: Long, val seeking: Boolean)

/**
 * Plays a live channel, with channel switching inside its group, or a catch-up programme
 * when [catchupStartMs] is set (it then plays like any other catch-up: seeking, start over, back to live).
 */
@OptIn(UnstableApi::class)
class LivePlayerViewModel(
    private val app: Application,
    private val manager: IptvManager,
    private val settingsRepository: SettingsRepository,
    private val playlist: SourceId,
    private val channelId: String,
    private val groupKey: String?,
    private val catchupStartMs: Long?,
    private val history: tv.halko.app.data.history.WatchHistory? = null,
    private val profileId: () -> String = { "default" },
) : ViewModel() {

    // Watch history: time spent on each channel.
    private var watching: Channel? = null
    private var watchingSince = 0L

    private fun recordChannel() {
        val channel = watching ?: return
        val h = history ?: return
        val started = watchingSince
        val watched = System.currentTimeMillis() - started
        val profile = profileId()
        watching = null
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            h.record(profile, tv.halko.app.data.history.WatchHistory.KIND_LIVE, channel.name, null, started, watched)
        }
    }

    private val _state = MutableStateFlow<PlayerUiState>(PlayerUiState.Loading)
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val _info = MutableStateFlow<LiveInfo?>(null)
    val info: StateFlow<LiveInfo?> = _info.asStateFlow()

    private var player: ExoPlayer? = null
    /** Read each time a stream opens, so the decoder can be changed without building the player again. */
    @Volatile private var softwareDecoder = false
    /** Google TV's "now playing" and remote / voice control. */
    private var mediaSession: androidx.media3.session.MediaSession? = null
    private var channels: List<Channel> = emptyList()
    private var index = 0

    /** Playback starts or resumes by itself only while the player is on screen and the viewer wants it. */
    private val intent = LivePlayIntent()

    /**
     * Every channel change runs here, so a new one cancels the one still loading: with fast changes, a slow guide
     * read for a channel passed through can no longer finish last and leave that channel playing.
     */
    private val plays = LatestOnly(viewModelScope)

    private data class PlayRequest(val channel: Channel, val startOver: Programme?, val offsetMs: Long)

    /** The channel or programme last asked for, which "Try again" plays again. */
    private var requested: PlayRequest? = null

    /** Debug builds only: a state line in the log and commands by broadcast, for scripted playback checks. */
    private val probe = tv.halko.app.player.PlaybackProbe(
        app,
        status = {
            tv.halko.app.player.PlaybackProbe.Status(
                ref = "live/${android.net.Uri.encode(playlist.value)}/${channels.getOrNull(index)?.id?.let(android.net.Uri::encode) ?: "-"}",
                state = _state.value::class.simpleName.orEmpty(),
                transcoding = null,
                quality = "live",
                error = (_state.value as? PlayerUiState.Failed)?.message,
            )
        },
        player = { player },
        zap = ::zap,
    )

    init {
        start()
        probe.start()
    }

    /**
     * Opens the channel or programme the player was started with, and is "Try again" after a failure: once a channel
     * has been asked for, it plays that one again (the channel switched to, in the group now shown), not the first.
     */
    fun start() {
        _state.value = PlayerUiState.Loading
        requested?.let { last ->
            plays.launch { play(last.channel, last.startOver, last.offsetMs) }
            return
        }
        plays.launch {
            val (list, channel) = withContext(Dispatchers.IO) {
                val list = if (catchupStartMs == null) manager.channelsFor(groupKey) else emptyList()
                list to manager.channel(playlist, channelId)
            }
            if (channel == null) {
                _state.value = PlayerUiState.Failed("This channel is no longer in your playlist.")
                return@launch
            }
            channels = list
            index = list.indexOfFirst { it.playlist == channel.playlist && it.id == channel.id }.coerceAtLeast(0)
            if (catchupStartMs != null) {
                val programme = guideFor(channel).firstOrNull { it.startEpochMs == catchupStartMs }
                if (programme == null) {
                    _state.value = PlayerUiState.Failed("This programme isn't available for catch-up.")
                    return@launch
                }
                play(channel, startOver = programme)
            } else {
                play(channel)
            }
        }
    }

    /** +1 = next channel in the list. Direction already accounts for the user's invert setting. */
    fun zap(delta: Int) {
        if (channels.size < 2 || catchupStartMs != null) return
        rememberCurrent()
        index = (index + delta).mod(channels.size)
        plays.launch { play(channels[index]) }
    }

    private var previous: Channel? = null

    private fun rememberCurrent() {
        channels.getOrNull(index)?.let { previous = it }
    }

    /** Typed channel number: this group first, then every playlist. */
    fun jumpToNumber(number: Int) {
        if (catchupStartMs != null) return
        plays.launch {
            val inGroup = channels.indexOfFirst { it.number == number }
            if (inGroup >= 0) {
                rememberCurrent()
                index = inGroup
                play(channels[inGroup])
                return@launch
            }
            val anywhere = withContext(Dispatchers.IO) { manager.visibleChannels() }.firstOrNull { it.number == number } ?: return@launch
            rememberCurrent()
            channels = withContext(Dispatchers.IO) { manager.visibleChannels() }
            groupKeyNow = LiveGroup.ALL.key
            index = channels.indexOfFirst { it.playlist == anywhere.playlist && it.id == anywhere.id }.coerceAtLeast(0)
            play(anywhere)
        }
    }

    /** Flips back to the previous channel ("last channel" on the remote). */
    fun lastChannel() {
        val target = previous ?: return
        if (catchupStartMs != null) return
        val found = channels.indexOfFirst { it.playlist == target.playlist && it.id == target.id }
        rememberCurrent()
        if (found >= 0) index = found
        plays.launch { play(target) }
    }

    suspend fun invertSwitching(): Boolean = settingsRepository.live.first().invertChannelSwitching

    /** The channel's guide (display times) from a week back to half a day ahead. */
    private suspend fun guideFor(channel: Channel): List<Programme> {
        val settings = settingsRepository.live.first()
        val now = System.currentTimeMillis()
        return withContext(Dispatchers.IO) {
            manager.shiftedGuide(listOf(channel), now - 7 * 24 * HOUR_MS, now + 12 * HOUR_MS, settings.epgShiftHours)[channel].orEmpty()
        }
    }

    /** Whether the provider's archive can play [channel]'s programme on now from its start. */
    private suspend fun canStartOver(channel: Channel, guide: List<Programme>): Boolean {
        val now = System.currentTimeMillis()
        val live = guide.firstOrNull { it.isLiveAt(now) }
        if (catchupStartMs != null || live == null || channel.catchupDays <= 0) return false
        val source = manager.source(channel.playlist) ?: return false
        val shift = settingsRepository.live.first().epgShiftHours * HOUR_MS
        return runCatchingCancellable {
            source.catchupUrl(channel, live.copy(startEpochMs = live.startEpochMs - shift, endEpochMs = live.endEpochMs - shift), now)
        }.getOrNull() != null
    }

    /**
     * Plays [channel] live, or [startOver] (a past or current programme) from the provider's archive, beginning
     * [offsetMs] into it. The archive is asked for the programme from that point, so streams the player can't seek
     * through still land where the viewer asked.
     */
    private suspend fun play(channel: Channel, startOver: Programme? = null, offsetMs: Long = 0) {
        requested = PlayRequest(channel, startOver, offsetMs)
        intent.viewerAsked()
        seekJob?.cancel()
        pendingSeekMs = null
        scrubProgramme = null
        val source = manager.source(channel.playlist)
        if (source == null) {
            _state.value = PlayerUiState.Failed("This playlist is no longer available.")
            return
        }
        val settings = settingsRepository.live.first()
        val now = System.currentTimeMillis()
        val guide = withContext(Dispatchers.IO) {
            manager.shiftedGuide(listOf(channel), now - 7 * 24 * HOUR_MS, now + 12 * HOUR_MS, settings.epgShiftHours)[channel].orEmpty()
        }
        val url = if (startOver != null) {
            // Catch-up URLs use the provider's own times, so undo the display shift.
            val shift = settings.epgShiftHours * HOUR_MS
            val from = startOver.startEpochMs + offsetMs
            source.catchupUrl(channel, startOver.copy(startEpochMs = from - shift, endEpochMs = startOver.endEpochMs - shift), now)
        } else {
            source.liveUrl(channel)
        }
        if (url == null) {
            _state.value = PlayerUiState.Failed("This programme isn't available for catch-up.")
            return
        }
        val current = startOver ?: guide.firstOrNull { it.isLiveAt(now) }
        replayOffsetMs = if (startOver != null) offsetMs else 0
        _startOver.value = startOver
        // Start over needs the provider's archive for the programme on now.
        _canStartOver.value = startOver == null && canStartOver(channel, guide)
        recordChannel()
        watching = channel
        watchingSince = System.currentTimeMillis()
        history?.setNowPlaying(
            tv.halko.app.data.history.NowPlaying(
                kind = tv.halko.app.data.history.WatchHistory.KIND_LIVE,
                title = channel.name,
                subtitle = current?.title,
                positionMs = current?.let { now - it.startEpochMs } ?: 0,
                durationMs = current?.let { it.endEpochMs - it.startEpochMs },
                startedAtEpochMs = watchingSince,
                image = channel.logo,
            ),
        )
        _info.value = LiveInfo(
            channel = channel,
            now = current,
            next = guide.firstOrNull { it.startEpochMs >= (current?.endEpochMs ?: now) },
            position = if (channels.isNotEmpty()) "${index + 1} / ${channels.size}" else "",
        )
        if (settingsRepository.player.first().externalLive) {
            // Another app plays it (Settings › Playback); the provider still gets the User-Agent it expects.
            player?.stop()
            if (startOver == null) withContext(Dispatchers.IO) { manager.recordRecent(channel, groupKeyNow) }
            _state.value = PlayerUiState.External
            _external.value = tv.halko.app.player.ExternalRequest(
                url = url,
                title = listOfNotNull(channel.name, startOver?.title).joinToString(" · "),
                headers = mapOf("User-Agent" to IptvUserAgents.resolve(source.userAgent, settings.userAgent)),
            )
            return
        }
        // Many providers only serve streams to players they recognise.
        httpFactory.setUserAgent(IptvUserAgents.resolve(source.userAgent, settings.userAgent))
        val exo = player ?: buildPlayer(settings, settingsRepository.player.first().audioPassthrough).also { p ->
            player = p
            mediaSession = runCatching {
                androidx.media3.session.MediaSession.Builder(app, p).setId("live-${System.identityHashCode(this)}").build()
            }.getOrNull()
        }
        if (startOver == null) withContext(Dispatchers.IO) { manager.recordRecent(channel, groupKeyNow) }
        loadRecents(channel)
        reconnectAttempts = 0
        refusedOnce = false
        val item = MediaItem.Builder()
            .setUri(url)
            .apply { if (".m3u8" in url) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setMediaMetadata(
                androidx.media3.common.MediaMetadata.Builder()
                    .setTitle(channel.name)
                    .setDisplayTitle(channel.name)
                    .setSubtitle(current?.title)
                    .apply {
                        // A playlist's logo address can carry its sign-in: other apps only get an opaque one.
                        tv.halko.app.player.sessionArtwork(null, channel.logo) { tv.halko.app.tv.ArtworkProvider.publicUri(app, it).toString() }
                            ?.let { setArtworkUri(android.net.Uri.parse(it)) }
                    }
                    .build(),
            )
            .build()
        currentItem = item
        autoRestart = settings.autoRestartStalled
        stall.newStream()
        // The old channel's connection closes first: an account with one stream refuses the next while it is open.
        // [plays] cancels a play overtaken by another; a restart waits for this one to finish opening.
        opens++
        exo.stop()
        waitingToOpen = true
        try {
            openStreams.awaitClosed()
        } finally {
            waitingToOpen = false
        }
        exo.setMediaItem(item)
        exo.prepare()
        // Not while Halko is out of sight (Home pressed while the channel loaded).
        exo.playWhenReady = intent.playOnLoad()
        _state.value = PlayerUiState.Ready(exo)
        startWatchdog()
    }

    // ---- Stuck-stream restarts

    private val stall = StallDetector()
    private var currentItem: MediaItem? = null
    private var autoRestart = true
    private var watchdog: Job? = null

    /** Re-opens the current stream from scratch: for providers that stall without an error. */
    fun restartStream() {
        val exo = player ?: return
        val item = currentItem ?: return
        // A channel opening now is a fresh stream already.
        if (waitingToOpen) return
        reconnectAttempts = 0
        refusedOnce = false
        _reconnecting.value = true
        reopen(exo, item)
    }

    /**
     * Opens [item] again once the old connection has closed, unless another request to open a stream comes first
     * (a second press of restart, a channel change).
     */
    private fun reopen(exo: ExoPlayer, item: MediaItem) {
        val ticket = ++opens
        exo.stop()
        viewModelScope.launch {
            openStreams.awaitClosed()
            if (ticket != opens) return@launch
            exo.setMediaItem(item)
            exo.prepare()
            exo.playWhenReady = intent.playOnLoad()
        }
    }

    private fun startWatchdog() {
        if (watchdog?.isActive == true) return
        watchdog = viewModelScope.launch {
            while (true) {
                delay(1_000)
                val exo = player ?: continue
                if (!autoRestart) continue
                val state = when (exo.playbackState) {
                    Player.STATE_BUFFERING -> StallDetector.State.BUFFERING
                    Player.STATE_READY -> StallDetector.State.READY
                    Player.STATE_ENDED -> StallDetector.State.ENDED
                    else -> StallDetector.State.IDLE
                }
                when (stall.check(System.currentTimeMillis(), exo.playWhenReady, state, exo.isPlaying, exo.currentPosition)) {
                    StallDetector.Verdict.OK -> Unit
                    StallDetector.Verdict.RESTART -> restartStream()
                    StallDetector.Verdict.GIVE_UP -> giveUp("This channel keeps stalling. Try again later or pick another channel.")
                    StallDetector.Verdict.NEVER_STARTED -> giveUp(neverStarted(exo.totalBufferedDuration))
                }
            }
        }
    }

    /** Why a channel never started: nothing came, or what came ([bufferedMs] of it waiting) couldn't be shown here. */
    private fun neverStarted(bufferedMs: Long): String =
        if (bufferedMs > ARRIVED_MS) "This device can't play this channel. Pick another channel."
        else "This channel isn't sending anything. Try again later or pick another channel."

    private fun giveUp(message: String) {
        player?.stop()
        _reconnecting.value = false
        _state.value = PlayerUiState.Failed(message)
    }

    private var reconnectAttempts = 0
    /**
     * Counts requests to open a stream. A retry or account check that waited checks it is still the latest before it
     * acts, so it never reopens or fails a stream that has been replaced meanwhile.
     */
    private var opens = 0
    /** True while a channel change waits for the old connection to close. */
    private var waitingToOpen = false
    /** Whether the account has refused this channel once already; a refusal gets one more try, not three. */
    private var refusedOnce = false

    /** Whether the channel's account has said how many streams it allows. */
    private fun hasStreamLimit(): Boolean = watching?.let { manager.status.value[it.playlist]?.streamLimit } != null

    /**
     * The account refused the channel: one more try after a moment, as a provider may still be freeing the stream
     * just closed; then ask the account whether its streams are all in use, and say so if they are.
     */
    private fun refused(p: ExoPlayer, error: PlaybackException, retry: Boolean) {
        val channel = watching ?: return
        val ticket = opens
        _reconnecting.value = true
        viewModelScope.launch {
            if (retry && !refusedOnce) {
                refusedOnce = true
                // One count of retries for every kind of failure, so a refusal and then other errors never add up to more.
                reconnectAttempts++
                delay(StreamLimit.RETRY_MS)
                openStreams.awaitClosed()
                if (ticket != opens) return@launch
                p.prepare()
                p.playWhenReady = intent.playOnLoad()
                return@launch
            }
            val allowance = manager.source(channel.playlist)?.let { source -> runCatchingCancellable { source.streams() }.getOrNull() }
            if (ticket != opens) return@launch
            _reconnecting.value = false
            val name = manager.playlists.value.firstOrNull { it.id == channel.playlist }?.let { tv.halko.app.ui.sources.shownName(it) }
            _state.value = if (allowance != null && name != null && StreamLimit.full(allowance)) {
                PlayerUiState.Failed(StreamLimit.message(name, allowance.max), checkSetUp = false)
            } else {
                PlayerUiState.Failed(tv.halko.app.player.PlaybackProblem.message("The channel isn't playing", error))
            }
        }
    }

    private val _reconnecting = MutableStateFlow(false)
    /** True while a dropped stream is being retried. */
    val reconnecting: StateFlow<Boolean> = _reconnecting.asStateFlow()
    private var droppedFrames = 0

    /** The connections this player's streams hold open; declared before [httpFactory], which reports to it. */
    private val openStreams = OpenStreams()

    /** Shared by every stream this player opens; its User-Agent is set per playlist before each load. */
    private val httpFactory = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setTransferListener(openStreams)

    /** Builds ExoPlayer with the user's buffer size and decoder preference. */
    private fun buildPlayer(settings: LiveSettings, passthrough: tv.halko.app.player.AudioPassthrough): ExoPlayer {
        val (minMs, maxMs) = BUFFERS[settings.bufferLevel.coerceIn(0, BUFFERS.lastIndex)]
        // The read-ahead is capped to the app's memory here too, as for films and shows (tv.halko.app.player.readAheadBytes).
        val loadControl = DefaultLoadControl.Builder()
            .apply { if (settings.bufferLevel != 0) setBufferDurationsMs(minMs, maxMs, START_BUFFER_MS, REBUFFER_MS) }
            .setTargetBufferBytes(tv.halko.app.player.readAheadBytes(Runtime.getRuntime().maxMemory()))
            .build()
        // Adds the FFmpeg audio decoders (Dolby, DTS, MPEG-2 audio on IPTV channels) behind the device's own.
        val renderers = tv.halko.app.player.HalkoRenderersFactory(app, passthrough).apply {
            softwareDecoder = settings.preferSoftwareDecoder
            setMediaCodecSelector { mime, secure, tunneling ->
                val found = MediaCodecUtil.getDecoderInfos(mime, secure, tunneling)
                if (softwareDecoder) found.sortedBy { if (it.softwareOnly) 0 else 1 } else found
            }
        }
        return ExoPlayer.Builder(app, renderers)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            // Takes the sound from other apps and gives it up for calls, the voice button and other media: a short
            // interruption pauses or lowers the channel, another app starting to play pauses it.
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            .build()
            .also { p ->
                p.addAnalyticsListener(object : AnalyticsListener {
                    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, count: Int, elapsedMs: Long) {
                        droppedFrames += count
                    }
                })
                p.addListener(object : Player.Listener {
                    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                        intent.viewerChose(playWhenReady)
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_ENDED && _startOver.value != null) playNext()
                        if (playbackState == Player.STATE_READY) {
                            reconnectAttempts = 0
                            refusedOnce = false
                            _reconnecting.value = false
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        when {
                            error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                                p.seekToDefaultPosition()
                                p.prepare()
                            }
                            StreamLimit.mayBeFull(tv.halko.app.player.PlaybackProblem.httpStatus(error)) && hasStreamLimit() ->
                                refused(p, error, retry = settings.autoReconnect)
                            settings.autoReconnect && reconnectAttempts < MAX_RECONNECTS -> {
                                // Providers drop streams briefly; retry with back-off.
                                val wait = RECONNECT_BASE_MS shl reconnectAttempts
                                reconnectAttempts++
                                _reconnecting.value = true
                                val ticket = opens
                                viewModelScope.launch {
                                    delay(wait)
                                    openStreams.awaitClosed()
                                    if (ticket != opens) return@launch
                                    p.prepare()
                                    // A channel paused because Halko went out of sight stays paused.
                                    p.playWhenReady = intent.playOnLoad()
                                }
                            }
                            else -> {
                                _reconnecting.value = false
                                _state.value = PlayerUiState.Failed(
                                    tv.halko.app.player.PlaybackProblem.message("The channel isn't playing", error),
                                )
                            }
                        }
                    }
                })
            }
    }

    /** Technical details for the stream information panel. */
    fun streamInfo(): List<Pair<String, String>> {
        val p = player ?: return emptyList()
        val video = p.videoFormat
        val audio = p.audioFormat
        val bufferedS = ((p.bufferedPosition - p.currentPosition).coerceAtLeast(0) / 1000.0)
        return listOfNotNull(
            video?.let { "Video" to listOfNotNull(
                if (it.width > 0) "${it.width}×${it.height}" else null,
                it.frameRate.takeIf { f -> f > 0 }?.let { f -> "%.2f fps".format(f) },
                (it.codecs ?: it.sampleMimeType)?.substringBefore('.')?.uppercase(),
            ).joinToString(" · ") },
            audio?.let { a -> "Audio" to listOfNotNull(
                a.language,
                (a.codecs ?: a.sampleMimeType?.substringAfter('/'))?.substringBefore('.')?.uppercase(),
                a.channelCount.takeIf { it > 0 }?.let { n -> when (n) { 1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> "$n ch" } },
                a.sampleRate.takeIf { it > 0 }?.let { "${it / 1000.0} kHz" },
            ).joinToString(" · ") },
            listOfNotNull(video?.bitrate, audio?.bitrate).filter { it > 0 }.sum().takeIf { it > 0 }
                ?.let { "Bitrate" to "%,d kbps".format(it / 1000) },
            "Buffer" to "%.1f s".format(bufferedS),
            "Dropped frames" to droppedFrames.toString(),
            "Decoder" to (p.videoDecoderCounters?.let { "${it.renderedOutputBufferCount} frames rendered" } ?: "—"),
        )
    }

    // ---- In-player channel list

    private val _channelList = MutableStateFlow<List<LiveChannelRow>>(emptyList())
    val channelList: StateFlow<List<LiveChannelRow>> = _channelList.asStateFlow()
    val currentIndex: Int get() = index

    fun loadChannelList() {
        viewModelScope.launch {
            val settings = settingsRepository.live.first()
            val now = System.currentTimeMillis()
            val list = channels
            val guide = withContext(Dispatchers.IO) { manager.shiftedGuide(list, now, now + 4 * HOUR_MS, settings.epgShiftHours) }
            _channelList.value = list.map { ch ->
                val programmes = guide[ch].orEmpty()
                val current = programmes.firstOrNull { it.isLiveAt(now) }
                LiveChannelRow(ch, current, programmes.firstOrNull { it.startEpochMs >= (current?.endEpochMs ?: now) })
            }
        }
    }

    fun playAt(position: Int) {
        val target = channels.getOrNull(position) ?: return
        rememberCurrent()
        index = position
        plays.launch { play(target) }
    }

    // ---- Start over, recent channels and the channel browser

    private val _startOver = MutableStateFlow<Programme?>(null)
    /** The programme being watched from its start (catch-up), or null when watching live. */
    val startOver: StateFlow<Programme?> = _startOver.asStateFlow()
    private val _canStartOver = MutableStateFlow(false)
    val canStartOver: StateFlow<Boolean> = _canStartOver.asStateFlow()

    /** Plays the programme on now from its beginning, from the provider's catch-up archive. */
    fun startOverProgramme() {
        val channel = channels.getOrNull(index) ?: _info.value?.channel ?: return
        val programme = _info.value?.now ?: return
        plays.launch { play(channel, startOver = programme) }
    }

    /** Back to the live broadcast after starting over. */
    fun backToLive() {
        val channel = _info.value?.channel ?: return
        plays.launch { play(channel) }
    }

    /** How far into the programme the current catch-up stream begins (a re-requested stream starts part-way in). */
    private var replayOffsetMs = 0L
    /** A skip being gathered from repeated presses; applied once they pause. */
    @Volatile private var pendingSeekMs: Long? = null
    private var seekJob: Job? = null

    /**
     * Position in the catch-up or started-over programme, or, while scrubbing back from live, where the scrub will
     * land in the programme on now. Null when simply watching live.
     */
    fun replayPosition(): ReplayPosition? {
        val pending = pendingSeekMs
        val programme = _startOver.value ?: scrubProgramme?.takeIf { pending != null } ?: return null
        val exo = player ?: return null
        val duration = programme.endEpochMs - programme.startEpochMs
        val position = pending ?: (replayOffsetMs + exo.currentPosition)
        return ReplayPosition(position.coerceIn(0, duration), duration, pending != null)
    }

    /** The live programme a scrub back from live is heading into. */
    private var scrubProgramme: Programme? = null

    /** Whether scrubbing works here: a catch-up or started-over programme, or live with an archive for what's on. */
    val canScrub: Boolean get() = _startOver.value != null || _canStartOver.value

    /**
     * Skips within a catch-up or started-over programme, or back from live into the programme on now (when the
     * channel has an archive). Presses add up and apply once they pause: the player seeks when the stream allows it,
     * otherwise the archive is asked for the programme from the new point. Scrubbing forward to live returns to it.
     */
    fun seekBy(deltaMs: Long) {
        val exo = player ?: return
        val replaying = _startOver.value
        val programme = replaying ?: _info.value?.now?.takeIf { _canStartOver.value } ?: return
        val now = System.currentTimeMillis()
        // A programme still on air can only be followed up to a little behind live.
        val limit = (minOf(programme.endEpochMs, now - LIVE_EDGE_MS) - programme.startEpochMs).coerceAtLeast(0)
        // Already live and asked to go forward: nothing to do.
        if (replaying == null && pendingSeekMs == null && deltaMs >= 0) return
        val base = pendingSeekMs ?: if (replaying != null) replayOffsetMs + exo.currentPosition else limit
        val target = (base + deltaMs).coerceIn(0, limit)
        pendingSeekMs = target
        if (replaying == null) scrubProgramme = programme
        seekJob?.cancel()
        seekJob = viewModelScope.launch {
            delay(SEEK_SETTLE_MS)
            if (_startOver.value == null) {
                val channel = _info.value?.channel ?: return@launch
                if (target >= limit) {
                    pendingSeekMs = null // scrubbed back up to live
                } else {
                    plays.launch { play(channel, startOver = programme, offsetMs = target / 60_000L * 60_000L) }
                }
            } else {
                applySeek(programme, target, forward = deltaMs > 0)
            }
        }
    }

    private suspend fun applySeek(programme: Programme, target: Long, forward: Boolean) {
        val exo = player ?: return
        val local = target - replayOffsetMs
        val length = exo.duration
        if (exo.isCurrentMediaItemSeekable && local >= 0 && (length == androidx.media3.common.C.TIME_UNSET || local <= length)) {
            exo.seekTo(local)
            pendingSeekMs = null
            return
        }
        // Archives take whole minutes: round the way the viewer was going.
        val minute = 60_000L
        val limit = (minOf(programme.endEpochMs, System.currentTimeMillis() - LIVE_EDGE_MS) - programme.startEpochMs) / minute * minute
        val rounded = if (forward) (target + minute - 1) / minute * minute else target / minute * minute
        val channel = _info.value?.channel ?: return
        plays.launch { play(channel, startOver = programme, offsetMs = rounded.coerceIn(0, limit.coerceAtLeast(0))) }
    }

    /** Pauses or resumes a catch-up programme (live channels keep playing). */
    fun togglePause() {
        val exo = player ?: return
        if (_startOver.value == null) return
        exo.playWhenReady = !exo.playWhenReady
    }

    /** At the end of a catch-up programme: on to the next one from the archive, or back to live when it's on now. */
    private fun playNext() {
        val programme = _startOver.value ?: return
        val channel = _info.value?.channel ?: return
        plays.launch {
            val now = System.currentTimeMillis()
            val next = guideFor(channel).firstOrNull { it.startEpochMs >= programme.endEpochMs }
            when {
                next == null || next.isLiveAt(now) || next.startEpochMs > now -> play(channel)
                else -> play(channel, startOver = next)
            }
        }
    }

    // ---- Peeking: Up / Down look through the group's channels without leaving this one

    private val _peek = MutableStateFlow<LiveChannelRow?>(null)
    /** The channel being looked at with Up / Down (OK switches to it), or null. */
    val peek: StateFlow<LiveChannelRow?> = _peek.asStateFlow()
    private var peekIndex: Int? = null

    /** Moves the look-ahead [delta] channels through the group; the playing channel carries on. */
    fun peekBy(delta: Int) {
        if (channels.size < 2) return
        val i = ((peekIndex ?: index) + delta).mod(channels.size)
        peekIndex = i
        val channel = channels[i]
        _peek.value = LiveChannelRow(channel, null, null)
        viewModelScope.launch {
            val settings = settingsRepository.live.first()
            val now = System.currentTimeMillis()
            val guide = withContext(Dispatchers.IO) {
                manager.shiftedGuide(listOf(channel), now - HOUR_MS, now + 6 * HOUR_MS, settings.epgShiftHours)[channel].orEmpty()
            }
            if (peekIndex != i) return@launch
            val current = guide.firstOrNull { it.isLiveAt(now) }
            _peek.value = LiveChannelRow(channel, current, guide.firstOrNull { it.startEpochMs >= (current?.endEpochMs ?: now) })
        }
    }

    /** Switches to the channel being looked at. False when nothing is being looked at. */
    fun confirmPeek(): Boolean {
        val i = peekIndex ?: return false
        clearPeek()
        if (i != index) playAt(i)
        return true
    }

    fun clearPeek() {
        peekIndex = null
        _peek.value = null
    }

    // ---- Catch-up list

    private val _catchup = MutableStateFlow<List<Programme>?>(null)
    /** Past programmes on the playing channel that its archive still holds, newest first; null while loading. */
    val catchup: StateFlow<List<Programme>?> = _catchup.asStateFlow()

    fun loadCatchup() {
        val channel = _info.value?.channel ?: return
        _catchup.value = null
        viewModelScope.launch {
            val source = manager.source(channel.playlist)
            val settings = settingsRepository.live.first()
            val shift = settings.epgShiftHours * HOUR_MS
            val now = System.currentTimeMillis()
            _catchup.value = guideFor(channel)
                .filter { it.startEpochMs < now && it.startEpochMs >= now - channel.catchupDays * 24 * HOUR_MS }
                .filter { p ->
                    source != null && runCatching {
                        source.catchupUrl(channel, p.copy(startEpochMs = p.startEpochMs - shift, endEpochMs = p.endEpochMs - shift), now)
                    }.getOrNull() != null
                }
                .sortedByDescending { it.startEpochMs }
        }
    }

    /** Plays a programme from the playing channel's archive, from its start. */
    fun playCatchup(programme: Programme) {
        val channel = _info.value?.channel ?: return
        plays.launch { play(channel, startOver = programme) }
    }

    private val _recents = MutableStateFlow<List<LiveChannelRow>>(emptyList())
    /** Channels watched before this one, most recent first (up to [RECENT_SHOWN]). */
    val recents: StateFlow<List<LiveChannelRow>> = _recents.asStateFlow()

    private suspend fun loadRecents(current: Channel) {
        val settings = settingsRepository.live.first()
        val now = System.currentTimeMillis()
        _recents.value = withContext(Dispatchers.IO) {
            val list = manager.recentChannels().filterNot { it.playlist == current.playlist && it.id == current.id }.take(RECENT_SHOWN)
            val guide = manager.shiftedGuide(list, now, now + 4 * HOUR_MS, settings.epgShiftHours)
            list.map { ch -> LiveChannelRow(ch, guide[ch].orEmpty().firstOrNull { it.isLiveAt(now) }, null) }
        }
    }

    /** Forgets every recent channel; the OK menu's row empties. */
    fun clearRecents() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { manager.clearRecent() }
            _recents.value = emptyList()
        }
    }

    private val _browseGroups = MutableStateFlow<List<LiveGroup>>(emptyList())
    /** Categories for the in-player channel browser. */
    val browseGroups: StateFlow<List<LiveGroup>> = _browseGroups.asStateFlow()
    private val _browse = MutableStateFlow<Pair<String, List<LiveChannelRow>>?>(null)
    /** The browser's open category and its channels with now / next. */
    val browse: StateFlow<Pair<String, List<LiveChannelRow>>?> = _browse.asStateFlow()
    private var browseJob: Job? = null

    /** The group the player is switching within ("all" when it came from the guide's All channels). */
    val currentGroupKey: String get() = groupKeyNow ?: LiveGroup.ALL.key
    private var groupKeyNow: String? = groupKey

    fun openBrowser() {
        _browse.value = null // fresh now / next every time it opens
        viewModelScope.launch {
            _browseGroups.value = withContext(Dispatchers.IO) {
                val showAll = settingsRepository.live.first().showAllAndRecentGroups
                buildList {
                    if (manager.favourites().isNotEmpty()) add(LiveGroup.FAVOURITES)
                    if (showAll) {
                        if (manager.recentChannels().isNotEmpty()) add(LiveGroup.RECENT)
                        add(LiveGroup.ALL)
                    }
                    val playlists = manager.playlists.value
                    val names = playlists.associate { it.id to tv.halko.app.ui.sources.shownName(it) }
                    manager.visibleGroups().forEach { g ->
                        val title = if (playlists.size > 1) "${g.name} · ${names[g.playlist] ?: ""}" else g.name
                        add(LiveGroup("${g.playlist.value}/${g.id}", title, g.playlist, g.id))
                    }
                }
            }
            browseGroup(currentGroupKey)
        }
    }

    /** Loads a category into the browser without touching what's playing. */
    fun browseGroup(key: String) {
        if (_browse.value?.first == key) return
        browseJob?.cancel()
        browseJob = viewModelScope.launch {
            val settings = settingsRepository.live.first()
            val now = System.currentTimeMillis()
            val rows = withContext(Dispatchers.IO) {
                val list = manager.channelsFor(key)
                val guide = manager.shiftedGuide(list, now, now + 6 * HOUR_MS, settings.epgShiftHours)
                list.map { ch ->
                    val programmes = guide[ch].orEmpty()
                    val current = programmes.firstOrNull { it.isLiveAt(now) }
                    // The browser's details list what's on for the next few hours, so keep the programmes.
                    LiveChannelRow(ch, current, programmes.firstOrNull { it.startEpochMs >= (current?.endEpochMs ?: now) }, programmes = programmes)
                }
            }
            _browse.value = key to rows
        }
    }

    /** Switches to [channel]; Up / Down then move through [groupKey]'s channels. */
    fun playChannel(channel: Channel, groupKey: String?) {
        rememberCurrent()
        plays.launch {
            if (groupKey != null && groupKey != groupKeyNow) {
                channels = withContext(Dispatchers.IO) { manager.channelsFor(groupKey) }
                groupKeyNow = groupKey
            }
            index = channels.indexOfFirst { it.playlist == channel.playlist && it.id == channel.id }.let { found ->
                if (found >= 0) found else {
                    // Not in the switching list (e.g. a recent channel from another category): use its own category.
                    channels = withContext(Dispatchers.IO) { manager.channels(channel.playlist, channel.groupId) }
                    groupKeyNow = channel.groupId?.let { "${channel.playlist.value}/$it" }
                    channels.indexOfFirst { it.playlist == channel.playlist && it.id == channel.id }.coerceAtLeast(0)
                }
            }
            play(channel)
        }
    }

    // ---- Refreshing the playlist

    private val _playlistNote = MutableStateFlow<String?>(null)
    /** How the playlist update asked for here is going, or null when there is nothing to say. */
    val playlistNote: StateFlow<String?> = _playlistNote.asStateFlow()
    private var playlistJob: Job? = null

    /** Downloads the playing channel's playlist and guide again. What's playing carries on. */
    fun refreshPlaylist() {
        val id = _info.value?.channel?.playlist ?: return
        if (playlistJob?.isActive == true) return
        playlistJob = viewModelScope.launch {
            _playlistNote.value = "Updating playlist…"
            val before = manager.status.value[id]?.lastRefreshEpochMs
            manager.startRefreshing(id).join()
            val status = manager.status.value[id]
            val note = playlistUpdateNote(status, before)
            // Even after a failure: the channels are saved before the guide is downloaded.
            if (status != null) takeUpdatedPlaylist()
            _playlistNote.value = note
            delay(PLAYLIST_NOTE_MS)
            _playlistNote.value = null
        }
    }

    // The same after an update that started by itself. Below everything it reads: an init block runs in its place.
    init {
        viewModelScope.launch {
            var updating: SourceId? = null
            manager.status.collect { status ->
                val id = _info.value?.channel?.playlist
                val refreshing = id != null && status[id]?.refreshing == true
                val ended = id != null && updating == id && !refreshing
                updating = id.takeIf { refreshing }
                if (ended && playlistJob?.isActive != true) takeUpdatedPlaylist()
            }
        }
    }

    /** The updated channels and guide, for switching, "Try again" and the details on screen. */
    private suspend fun takeUpdatedPlaylist() {
        val key = groupKeyNow
        val asked = requested ?: return
        val old = channels
        val (updated, list) = withContext(Dispatchers.IO) {
            val updated = UpdatedChannels(manager.channels())
            val list = when {
                old.isEmpty() -> emptyList()
                // These keep the order they were opened in; Recent's own changes with every channel watched.
                key == LiveGroup.RECENT.key || key == LiveGroup.FAVOURITES.key -> old.mapNotNull(updated::find)
                else -> manager.channelsFor(key)
            }
            updated to list
        }
        val fresh = updated.find(asked.channel)
            ?: withContext(Dispatchers.IO) { manager.channel(asked.channel.playlist, asked.channel.id) }
        val guide = fresh?.let { guideFor(it) }.orEmpty()
        val startOverNow = fresh != null && asked.startOver == null && canStartOver(fresh, guide)
        // The viewer went to another channel or group while this was read: theirs stays.
        if (requested !== asked || groupKeyNow != key) return
        if (list.isNotEmpty()) {
            val looking = peekIndex?.let(channels::getOrNull)?.let(updated::find)
            channels = list
            // A channel that has gone leaves its place, so Up / Down go on from there.
            index = list.indexOfFirst { it.isSameAs(fresh) }.takeIf { it >= 0 } ?: index.coerceIn(list.indices)
            val at = list.indexOfFirst { it.isSameAs(looking) }
            if (at >= 0) peekIndex = at else clearPeek()
        }
        if (fresh == null) return
        requested = asked.copy(channel = fresh)
        _canStartOver.value = startOverNow
        showGuide(asked, fresh, guide)
    }

    /** Puts [guide] on screen for the channel [asked] plays, which is now [fresh]. */
    private fun showGuide(asked: PlayRequest, fresh: Channel, guide: List<Programme>) {
        val shown = _info.value?.takeIf { it.channel.isSameAs(asked.channel) } ?: return
        val now = System.currentTimeMillis()
        val current = if (asked.startOver != null) shown.now else guide.firstOrNull { it.isLiveAt(now) }
        _info.value = shown.copy(
            channel = fresh,
            now = current,
            next = guide.firstOrNull { it.startEpochMs >= (current?.endEpochMs ?: now) },
            position = if (channels.isNotEmpty()) "${index + 1} / ${channels.size}" else "",
        )
    }

    // ---- Favourite, guide time and decoder

    /** Whether the playing channel is a favourite. */
    val favourite: StateFlow<Boolean> = combine(_info, manager.revision) { info, _ -> info?.channel }
        .mapLatest { channel -> channel != null && withContext(Dispatchers.IO) { manager.isFavourite(channel) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), false)

    // One press at a time, so a second one sees what the first did.
    private val toggling = Mutex()

    fun toggleFavourite() {
        val channel = _info.value?.channel ?: return
        viewModelScope.launch {
            toggling.withLock { withContext(Dispatchers.IO) { manager.setFavourite(channel, !manager.isFavourite(channel)) } }
        }
    }

    /** Moves the guide by [hours], for every channel, and shows what that puts on now. */
    fun setGuideShift(hours: Int) {
        viewModelScope.launch {
            val moved = (hours - settingsRepository.live.first().epgShiftHours) * HOUR_MS
            settingsRepository.updateLive { it.copy(epgShiftHours = hours) }
            // A programme from the archive that couldn't be played moves too, so "Try again" asks for the same one.
            requested = requested?.let { r -> r.copy(startOver = r.startOver?.let { it.copy(startEpochMs = it.startEpochMs + moved, endEpochMs = it.endEpochMs + moved) }) }
            val asked = requested ?: return@launch
            val guide = guideFor(asked.channel)
            val startOverNow = asked.startOver == null && canStartOver(asked.channel, guide)
            if (requested !== asked) return@launch
            _canStartOver.value = startOverNow
            showGuide(asked, asked.channel, guide)
            loadRecents(asked.channel)
        }
    }

    /** Changes the decoder for every channel, and opens this one again to use it. */
    fun setSoftwareDecoder(software: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateLive { it.copy(preferSoftwareDecoder = software) }
            if (softwareDecoder == software) return@launch
            softwareDecoder = software
            val asked = requested
            val exo = player
            when {
                _state.value is PlayerUiState.Failed -> start()
                // From the archive, go on from the same place, which it takes in whole minutes.
                asked?.startOver != null && exo != null -> {
                    val offset = (pendingSeekMs ?: (replayOffsetMs + exo.currentPosition)) / 60_000L * 60_000L
                    exo.stop()
                    plays.launch { play(asked.channel, asked.startOver, offset) }
                }
                else -> restartStream()
            }
        }
    }

    // ---- Sleep timer

    private val _sleepAt = MutableStateFlow<Long?>(null)
    val sleepAt: StateFlow<Long?> = _sleepAt.asStateFlow()
    private val _external = MutableStateFlow<tv.halko.app.player.ExternalRequest?>(null)
    /** A channel to open in another app; the screen launches it. */
    val external: StateFlow<tv.halko.app.player.ExternalRequest?> = _external.asStateFlow()

    /** The other app closed: back to where the channel was picked. */
    fun onExternalDone() {
        _external.value = null
        history?.setNowPlaying(null)
        _exit.value = true
    }

    fun onExternalMissing() {
        _external.value = null
        _state.value = PlayerUiState.Failed("No other video app is installed. Install one, or choose Halko under Settings › Playback.", checkSetUp = false)
    }

    private val _exit = MutableStateFlow(false)
    /** Set when the sleep timer ends; the screen closes the player. */
    val exit: StateFlow<Boolean> = _exit.asStateFlow()
    private var sleepJob: Job? = null

    fun setSleepTimer(minutes: Int?) {
        sleepJob?.cancel()
        if (minutes == null) {
            _sleepAt.value = null
            return
        }
        val at = System.currentTimeMillis() + minutes * 60_000L
        _sleepAt.value = at
        sleepJob = viewModelScope.launch {
            delay(minutes * 60_000L)
            player?.pause()
            _exit.value = true
        }
    }

    /** The player went out of sight (Home, or another app on top): pause, and start nothing until it is back. */
    fun pause() {
        intent.onStop(hasPlayer = player != null)
        player?.pause()
    }

    /**
     * The player is on screen again. A live channel that was playing, or one that loaded while away, starts again
     * from live; a catch-up programme that loaded while away starts where it is, and a paused one stays paused.
     */
    fun onForeground() {
        val live = _startOver.value == null
        if (!intent.onStart(playerWants = player?.playWhenReady, live = live)) return
        val exo = player ?: return
        if (_state.value !is PlayerUiState.Ready) return
        val item = currentItem
        // A channel change still waiting to open will open a fresh stream itself.
        if (live && item != null && waitingToOpen) return
        if (live && item != null) {
            // A live stream left paused is out of date: open it again at the live point, once the old one has closed.
            stall.newStream()
            reopen(exo, item)
            return
        }
        exo.playWhenReady = intent.playOnLoad()
    }

    override fun onCleared() {
        probe.stop()
        recordChannel()
        history?.setNowPlaying(null)
        sleepJob?.cancel()
        watchdog?.cancel()
        mediaSession?.release()
        mediaSession = null
        player?.release()
        player = null
    }

    private companion object {
        /** min / max buffer per level (ms); level 0 uses ExoPlayer's defaults. */
        val BUFFERS = listOf(0 to 0, 5_000 to 15_000, 15_000 to 30_000, 30_000 to 60_000, 60_000 to 120_000)
        /** With this much waiting to be shown, a channel is sending. */
        const val ARRIVED_MS = 1_000L
        const val START_BUFFER_MS = 2_500
        const val REBUFFER_MS = 5_000
        const val MAX_RECONNECTS = 3
        const val RECONNECT_BASE_MS = 2_000L
        const val RECENT_SHOWN = 8
        const val PLAYLIST_NOTE_MS = 4_000L
    }
}
