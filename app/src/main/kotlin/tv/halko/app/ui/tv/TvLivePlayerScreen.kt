// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.halko.app.player.PlayerUiState
import tv.halko.app.ui.live.LiveInfo
import tv.halko.app.ui.live.progressAt
import tv.halko.app.ui.live.timeRange
import tv.halko.app.ui.theme.HalkoColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.halko.app.ui.theme.onMouseMove
import tv.halko.app.ui.theme.onWheel

/**
 * Live TV playback without on-screen controls: Up/Down and Channel+/- switch channels;
 * Up / Down look through the group's channels without leaving this one (OK switches to the one shown);
 * Channel+ / Channel- switch straight away. OK opens the now-playing overlay (restart, a seek bar to scrub
 * back into the archive, EPG, start over, catch-up, recent channels, tracks), which closes by itself after
 * a quiet spell. Left or Guide opens the channel browser; Info/Menu opens player options; Right shows the
 * banner. In catch-up and start over, Left/Right (held: faster), rewind / fast-forward skip and
 * play/pause pauses. Back closes a panel, then exits.
 */
@OptIn(UnstableApi::class)
@Composable
fun TvLivePlayerScreen(
    state: PlayerUiState,
    info: LiveInfo?,
    onZap: (Int) -> Unit,
    invertSwitching: suspend () -> Boolean,
    onPause: () -> Unit,
    onRetry: () -> Unit,
    /** Opens Check my set-up from a channel that failed. */
    onCheckSetUp: () -> Unit = {},
    onNumber: (Int) -> Unit = {},
    onLastChannel: () -> Unit = {},
    channelList: List<tv.halko.app.ui.live.LiveChannelRow> = emptyList(),
    currentIndex: Int = 0,
    onOpenChannelList: () -> Unit = {},
    onPlayAt: (Int) -> Unit = {},
    streamInfo: () -> List<Pair<String, String>> = { emptyList() },
    aspectMode: Int = 0,
    onAspect: (Int) -> Unit = {},
    sleepAt: Long? = null,
    onSleep: (Int?) -> Unit = {},
    onRestart: () -> Unit = {},
    matchFrameRate: Boolean = false,
    reconnecting: Boolean = false,
    live: tv.halko.app.ui.live.LivePlayerViewModel? = null,
    onOpenGuide: () -> Unit = {},
    overlayTimeoutSec: Int = 10,
) {
    val peek by (live?.peek ?: remember { kotlinx.coroutines.flow.MutableStateFlow(null) }).collectAsStateWithLifecycle()
    val startOver by (live?.startOver ?: remember { kotlinx.coroutines.flow.MutableStateFlow(null) }).collectAsStateWithLifecycle()
    val canStartOver by (live?.canStartOver ?: remember { kotlinx.coroutines.flow.MutableStateFlow(false) }).collectAsStateWithLifecycle()
    val recents by (live?.recents ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList()) }).collectAsStateWithLifecycle()
    val browseGroups by (live?.browseGroups ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList()) }).collectAsStateWithLifecycle()
    val browse by (live?.browse ?: remember { kotlinx.coroutines.flow.MutableStateFlow(null) }).collectAsStateWithLifecycle()
    val catchup by (live?.catchup ?: remember { kotlinx.coroutines.flow.MutableStateFlow(null) }).collectAsStateWithLifecycle()
    val playlistNote by (live?.playlistNote ?: remember { kotlinx.coroutines.flow.MutableStateFlow(null) }).collectAsStateWithLifecycle()
    val favourite by (live?.favourite ?: remember { kotlinx.coroutines.flow.MutableStateFlow(false) }).collectAsStateWithLifecycle()
    val liveSettings by tv.halko.app.ui.appContainer().settings.live
        .collectAsStateWithLifecycle(tv.halko.app.data.settings.LiveSettings())
    var optionsPage by remember { mutableStateOf(OptionPage.MENU) }
    val playerPrefs by tv.halko.app.ui.appContainer().settings.player
        .collectAsStateWithLifecycle(tv.halko.app.data.settings.PlayerSettings())
    val focus = remember { FocusRequester() }
    val context = androidx.compose.ui.platform.LocalContext.current
    var panel by remember { mutableStateOf<String?>(null) }
    // OK acts when it's released: a panel opened on the press would take focus and its first button would receive
    // the release as a click (the overlay's "Channels" opened the browser straight away).
    var okPressed by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = panel != null) { panel = null }
    androidx.activity.compose.BackHandler(enabled = panel == null && peek != null) { live?.clearPeek() }
    // The channel being looked at goes away after a few seconds without a press.
    LaunchedEffect(peek?.channel) {
        if (peek != null) {
            delay(PEEK_MS)
            live?.clearPeek()
        }
    }
    LaunchedEffect(panel) { if (panel == null) runCatching { focus.requestFocus() } }
    if (matchFrameRate) tv.halko.app.player.HoldDisplayMode(context)
    if (matchFrameRate && state is PlayerUiState.Ready) tv.halko.app.player.FrameRateMatcher(context, state.player)
    // Typed channel number; jumps after a short pause, like a TV remote.
    var typed by remember { mutableStateOf("") }
    LaunchedEffect(typed) {
        if (typed.isNotEmpty()) {
            delay(NUMBER_ENTRY_MS)
            typed.toIntOrNull()?.let(onNumber)
            typed = ""
        }
    }
    val scope = rememberCoroutineScope()
    var bannerTick by remember { mutableIntStateOf(0) }
    var bannerVisible by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { live?.onForeground() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { onPause() }

    // Show the banner briefly after every channel change or OK press.
    LaunchedEffect(bannerTick, info?.channel) {
        bannerVisible = true
        delay(BANNER_MS)
        bannerVisible = false
    }

    fun zap(next: Boolean) {
        scope.launch { onZap(if (next != invertSwitching()) 1 else -1) }
    }

    /** OK, or a click on the picture. */
    fun choose() {
        if (live != null && live.confirmPeek()) {
            // Switched to the channel that Up / Down was showing.
        } else if (live != null) {
            // Nothing is known of a channel that has left the playlist, so there is no menu to open over it.
            if (info != null) panel = PANEL_NOW else if ((state as? PlayerUiState.Failed)?.checkSetUp == true) onCheckSetUp()
        } else {
            onOpenChannelList()
            panel = PANEL_CHANNELS
        }
    }

    /** Looks at the next channel up or down, without switching to it. */
    fun peek(up: Boolean) {
        if (live != null) scope.launch { live.peekBy(if (up != invertSwitching()) 1 else -1) }
    }

    /** A mouse is in use: the overlay opens with all its rows, as there is no Down to open them with. */
    var mouse by remember { mutableStateOf(false) }
    val click by rememberUpdatedState(::choose)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onMouseMove(presses = true) { mouse = true }
            .onPreviewKeyEvent {
                if (panel == null) mouse = false
                false
            }
            .focusRequester(focus)
            .focusable()
            .then(
                if (panel != null) {
                    Modifier
                } else {
                    Modifier
                        .onWheel { by ->
                            if (by.y != 0f) peek(up = by.y < 0)
                            live != null
                        }
                        .pointerInput(Unit) { detectTapGestures { click() } }
                },
            )
            .onKeyEvent { event ->
                val ok = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (ok && panel == null) {
                    when (event.type) {
                        KeyEventType.KeyDown -> okPressed = true
                        KeyEventType.KeyUp -> if (okPressed) {
                            okPressed = false
                            choose()
                        }
                    }
                    return@onKeyEvent true
                }
                if (event.type != KeyEventType.KeyDown || panel != null) return@onKeyEvent false
                val code = event.nativeKeyEvent.keyCode
                val digit = when (code) {
                    in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 -> code - android.view.KeyEvent.KEYCODE_0
                    in android.view.KeyEvent.KEYCODE_NUMPAD_0..android.view.KeyEvent.KEYCODE_NUMPAD_9 -> code - android.view.KeyEvent.KEYCODE_NUMPAD_0
                    else -> null
                }
                if (digit != null) {
                    if (typed.length < 4) typed += digit
                    return@onKeyEvent true
                }
                if (code == android.view.KeyEvent.KEYCODE_LAST_CHANNEL) {
                    onLastChannel()
                    return@onKeyEvent true
                }
                if (live != null && code == android.view.KeyEvent.KEYCODE_GUIDE) {
                    live.openBrowser()
                    panel = PANEL_BROWSE
                    return@onKeyEvent true
                }
                // Catch-up and start over: skip with Left / Right (held down, the steps grow), rewind / fast-forward and pause.
                if (live != null && startOver != null) {
                    val repeats = event.nativeKeyEvent.repeatCount
                    val step = when {
                        repeats > 20 -> 5 * 60_000L
                        repeats > 6 -> 60_000L
                        else -> null
                    }
                    when (event.key) {
                        Key.DirectionLeft, Key.MediaRewind -> { live.seekBy(-(step ?: SKIP_BACK_MS)); bannerTick++; return@onKeyEvent true }
                        Key.DirectionRight, Key.MediaFastForward -> { live.seekBy(step ?: SKIP_FORWARD_MS); bannerTick++; return@onKeyEvent true }
                        Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> { live.togglePause(); bannerTick++; return@onKeyEvent true }
                        else -> Unit
                    }
                }
                when (event.key) {
                    Key.ChannelUp -> { live?.clearPeek(); zap(next = true); true }
                    Key.ChannelDown -> { live?.clearPeek(); zap(next = false); true }
                    // Up / Down only look: the channel changes when OK is pressed on the one shown.
                    Key.DirectionUp, Key.DirectionDown -> {
                        if (live == null) {
                            zap(next = event.key == Key.DirectionUp)
                        } else {
                            peek(up = event.key == Key.DirectionUp)
                        }
                        true
                    }
                    Key.Info, Key.Menu -> {
                        optionsPage = OptionPage.MENU
                        panel = PANEL_OPTIONS
                        true
                    }
                    Key.DirectionLeft, Key.DirectionRight -> {
                        val right = event.key == Key.DirectionRight
                        when {
                            // A key held down acts once (a retry on a failed channel, or the browser), not with every repeat.
                            event.nativeKeyEvent.repeatCount > 0 -> Unit
                            live != null && !right && state !is PlayerUiState.Failed -> { live.openBrowser(); panel = PANEL_BROWSE }
                            else -> bannerTick++
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        when (state) {
            is PlayerUiState.Ready -> AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        keepScreenOn = true
                        isFocusable = false
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                        player = state.player
                    }
                },
                update = {
                    it.player = state.player
                    tv.halko.app.player.SubtitleStyles.apply(it.subtitleView, playerPrefs)
                    it.resizeMode = when (aspectMode) {
                        1 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        2 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                        else -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                // The player outlives this screen; a view left attached keeps the old activity alive.
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize(),
            )
            PlayerUiState.External -> Text("Playing in another app…", color = Color.White, modifier = Modifier.align(Alignment.Center))
            is PlayerUiState.Failed -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(state.message, color = Color.White)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (live != null && state.checkSetUp) "Press Up or Down and OK for another channel, Left or Right to retry, or OK to check your set-up."
                    else "Press Up or Down and OK for another channel, or Left / Right to retry.",
                    color = Color.White.copy(alpha = 0.7f),
                )
                // Retry only on a press made after this failure appeared.
                val tickAtFailure = remember { bannerTick }
                LaunchedEffect(bannerTick) { if (bannerTick > tickAtFailure) onRetry() }
            }
            else -> Unit
        }

        val note = if (reconnecting) "Reconnecting…" else playlistNote
        if (note != null) {
            Text(
                note,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(TvSafeHorizontal)
                    .background(Color.Black.copy(alpha = 0.6f), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        when (panel) {
            PANEL_CHANNELS -> LiveChannelListPanel(
                rows = channelList,
                currentIndex = currentIndex,
                onPick = { i ->
                    onPlayAt(i)
                    panel = null
                },
                modifier = Modifier.align(Alignment.CenterStart),
            )
            PANEL_OPTIONS -> LiveOptionsPanel(
                player = (state as? PlayerUiState.Ready)?.player,
                streamInfo = streamInfo,
                aspectMode = aspectMode,
                onAspect = onAspect,
                sleepAt = sleepAt,
                onSleep = onSleep,
                // A failed channel is opened afresh, as its picture has been taken down.
                onRestart = if (state is PlayerUiState.Failed) onRetry else onRestart,
                onClose = { panel = null },
                modifier = Modifier.align(Alignment.CenterEnd),
                initialPage = optionsPage,
                guideShift = liveSettings.epgShiftHours,
                onGuideShift = { hours -> live?.setGuideShift(hours); if (state !is PlayerUiState.Failed) bannerTick++ },
                softwareDecoder = liveSettings.preferSoftwareDecoder,
                onSoftwareDecoder = { live?.setSoftwareDecoder(it) },
            )
            PANEL_NOW -> if (live != null && info != null) LiveNowOverlay(
                info = info,
                mouse = mouse,
                favourite = favourite,
                player = (state as? PlayerUiState.Ready)?.player,
                canCheckSetUp = (state as? PlayerUiState.Failed)?.checkSetUp == true,
                startOver = startOver,
                canStartOver = canStartOver,
                recents = recents,
                replay = { live.replayPosition() },
                canScrub = startOver != null || canStartOver,
                onScrub = live::seekBy,
                onDismiss = { panel = null },
                timeoutMs = overlayTimeoutSec * 1000L,
                onAction = { action ->
                    when (action) {
                        LiveAction.GUIDE -> { panel = null; onOpenGuide() }
                        LiveAction.PLAY_PAUSE -> live.togglePause()
                        LiveAction.CATCHUP -> { live.loadCatchup(); panel = PANEL_CATCHUP }
                        LiveAction.RESTART -> { onRestart(); panel = null }
                        LiveAction.START_OVER -> { live.startOverProgramme(); panel = null }
                        LiveAction.BACK_TO_LIVE -> { live.backToLive(); panel = null }
                        LiveAction.AUDIO -> { optionsPage = OptionPage.AUDIO; panel = PANEL_OPTIONS }
                        LiveAction.SUBTITLES -> { optionsPage = OptionPage.SUBTITLES; panel = PANEL_OPTIONS }
                        LiveAction.ASPECT -> { optionsPage = OptionPage.ASPECT; panel = PANEL_OPTIONS }
                        LiveAction.SLEEP -> { optionsPage = OptionPage.SLEEP; panel = PANEL_OPTIONS }
                        LiveAction.INFO -> { optionsPage = OptionPage.INFO; panel = PANEL_OPTIONS }
                        LiveAction.FAVOURITE -> live.toggleFavourite()
                        LiveAction.GUIDE_TIME -> { optionsPage = OptionPage.GUIDE_TIME; panel = PANEL_OPTIONS }
                        LiveAction.DECODER -> { optionsPage = OptionPage.DECODER; panel = PANEL_OPTIONS }
                        // The menu stays open; a note in the corner says how the update goes.
                        LiveAction.REFRESH_PLAYLIST -> live.refreshPlaylist()
                        LiveAction.CHECK_SETUP -> { panel = null; onCheckSetUp() }
                    }
                },
                onRecent = { channel -> live.playChannel(channel, null); panel = null },
                onClearRecents = live::clearRecents,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
            PANEL_CATCHUP -> if (live != null && info != null) LiveCatchupPanel(
                channel = info.channel,
                programmes = catchup,
                playing = startOver,
                onPick = { programme -> live.playCatchup(programme); panel = null },
                modifier = Modifier.align(Alignment.CenterEnd),
            )
            PANEL_BROWSE -> if (live != null) LiveChannelBrowser(
                groups = browseGroups,
                browse = browse,
                initialGroup = live.currentGroupKey,
                playing = info?.channel,
                onBrowseGroup = live::browseGroup,
                onPick = { channel, group -> live.playChannel(channel, group); panel = null },
                modifier = Modifier.align(Alignment.CenterStart),
            )
        }

        if (typed.isNotEmpty()) {
            Text(
                typed,
                style = MaterialTheme.typography.displayMedium,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(TvSafeHorizontal)
                    .background(Color.Black.copy(alpha = 0.6f), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }

        AnimatedVisibility(
            visible = (bannerVisible || peek != null) && info != null && panel != PANEL_NOW && panel != PANEL_BROWSE && panel != PANEL_CATCHUP,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val looking = peek
            if (looking != null) {
                PeekBanner(looking)
            } else {
                info?.let { Banner(it, replay = { live?.replayPosition() }) }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
private fun Banner(info: LiveInfo, replay: () -> tv.halko.app.ui.live.ReplayPosition? = { null }) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            now = System.currentTimeMillis()
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))))
            .padding(horizontal = TvSafeHorizontal, vertical = TvSafeVertical),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 120.dp, height = 72.dp), contentAlignment = Alignment.Center) {
                AsyncImage(model = info.channel.logo, contentDescription = null, contentScale = ContentScale.Fit)
            }
            Spacer(Modifier.width(24.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    listOfNotNull(info.channel.number?.toString(), info.channel.name).joinToString("  "),
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                )
                val current = info.now
                if (current != null) {
                    Text(
                        "${current.title}  ·  ${current.timeRange()}",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    val position = now.let { replay() }
                    if (position != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CatchupMark(size = 14.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (current.endEpochMs <= now) "Catch-up" else "From the start",
                                style = MaterialTheme.typography.labelMedium,
                                color = HalkoColors.Primary,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        ReplayBar(position, Modifier.fillMaxWidth(0.7f), hint = "Left / Right to skip · hold to go faster")
                    } else {
                        Box(Modifier.fillMaxWidth(0.6f).height(4.dp).background(Color.White.copy(alpha = 0.25f))) {
                            Box(Modifier.fillMaxWidth(current.progressAt(now)).height(4.dp).background(HalkoColors.Primary))
                        }
                    }
                } else {
                    Text("No programme information", color = Color.White.copy(alpha = 0.7f))
                }
                info.next?.let {
                    Spacer(Modifier.height(6.dp))
                    Text("Next: ${it.title}  ·  ${it.timeRange()}", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.75f), maxLines = 1)
                }
            }
            if (info.position.isNotEmpty()) {
                Text(info.position, style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.6f))
            }
        }
    }
}

/** The channel Up / Down is showing: its now and next, and how to switch to it. */
@Composable
private fun PeekBanner(row: tv.halko.app.ui.live.LiveChannelRow) {
    val now = System.currentTimeMillis()
    Box(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))))
            .padding(horizontal = TvSafeHorizontal, vertical = TvSafeVertical),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 120.dp, height = 72.dp), contentAlignment = Alignment.Center) {
                AsyncImage(model = row.channel.logo, contentDescription = null, contentScale = ContentScale.Fit)
            }
            Spacer(Modifier.width(24.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (row.channel.catchupDays > 0) {
                        CatchupMark(size = 18.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        listOfNotNull(row.channel.number?.toString(), row.channel.name).joinToString("  "),
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val current = row.now
                if (current != null) {
                    Text("${current.title}  ·  ${current.timeRange()}", style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth(0.6f).height(4.dp).background(Color.White.copy(alpha = 0.25f))) {
                        Box(Modifier.fillMaxWidth(current.progressAt(now)).height(4.dp).background(HalkoColors.Primary))
                    }
                } else {
                    Text("No programme information", color = Color.White.copy(alpha = 0.7f))
                }
                row.next?.let {
                    Spacer(Modifier.height(6.dp))
                    Text("Next: ${it.title}  ·  ${it.timeRange()}", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.75f), maxLines = 1)
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(horizontalAlignment = Alignment.End) {
                Box(Modifier.background(Color.White, androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 6.dp)) {
                    Text("OK to watch", style = MaterialTheme.typography.labelLarge, color = Color.Black)
                }
                Spacer(Modifier.height(6.dp))
                Text("Up / Down for more", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
            }
        }
    }
}

private const val BANNER_MS = 4_000L
private const val PEEK_MS = 6_000L
private const val NUMBER_ENTRY_MS = 1_500L
private const val PANEL_CHANNELS = "channels"
private const val PANEL_OPTIONS = "options"
private const val PANEL_NOW = "now"
private const val PANEL_BROWSE = "browse"
private const val PANEL_CATCHUP = "catchup"
private const val SKIP_BACK_MS = 10_000L
private const val SKIP_FORWARD_MS = 30_000L
