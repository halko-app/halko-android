// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import tv.halko.app.provider.PlaybackMarker
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import tv.halko.app.ui.theme.Button
import androidx.compose.material3.MaterialTheme
import tv.halko.app.ui.theme.OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text

/**
 * Full-screen player shared by TV and phone. Uses Media3's PlayerView, whose
 * controller supports both D-pad and touch, including audio/subtitle selection.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    state: PlayerUiState,
    isTelevision: Boolean,
    onPause: () -> Unit,
    onRetry: () -> Unit,
    onExit: () -> Unit,
    overlay: PlayerOverlay = PlayerOverlay(),
    /** Plays the title from the other server a failure offers. */
    onAlternative: () -> Unit = {},
    /** Plays the second server offered ([PlayerUiState.Failed.other]). */
    onOther: () -> Unit = {},
    /** Opens Check my set-up from a failure. */
    onCheckSetUp: (() -> Unit)? = null,
    nowPlaying: tv.halko.app.core.model.MediaItem? = null,
    hasNext: Boolean = false,
    matchFrameRate: Boolean = false,
    onSkip: () -> Unit = {},
    onPlayNextNow: () -> Unit = {},
    onDismissUpNext: () -> Unit = {},
    onSkipToFilm: () -> Unit = {},
    /** Live TV only: adds a Restart stream button to the controls. */
    onRestart: (() -> Unit)? = null,
    /** Media: how the stream is delivered (markers, transcode, quality cap). */
    stream: StreamInfo? = null,
    onQuality: ((Int?) -> Unit)? = null,
    /** Media playback: previews, episodes and sync; null for live TV. */
    media: PlayerViewModel? = null,
) {
    var aspect by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val context = LocalContext.current
    if (!isTelevision) ImmersiveLandscape(context)
    // A film or episode also holds back a stream that loads while Halko is out of sight, until it is back.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { media?.onForeground() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (media != null) media.onBackground() else onPause() }
    if (isTelevision && matchFrameRate) HoldDisplayMode(context)
    if (isTelevision && matchFrameRate && state is PlayerUiState.Ready) FrameRateMatcher(context, state.player)
    val controlsFocus = remember { FocusRequester() }
    val playerPrefs by tv.halko.app.ui.appContainer().settings.player
        .collectAsStateWithLifecycle(tv.halko.app.data.settings.PlayerSettings())
    val serverSubtitleStyle = media?.serverSubtitleStyle?.collectAsStateWithLifecycle()?.value

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Any key or touch says someone is watching; seen on the way in, and left for the controls to handle.
            .onPreviewKeyEvent { media?.viewerHere(); false }
            .pointerInput(media) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        media?.viewerHere()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            PlayerUiState.Loading -> Loading(media?.serverShown)
            is PlayerUiState.Ready -> {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            // Halko draws its own controls (PlayerControls).
                            useController = false
                            keepScreenOn = true
                            isFocusable = false
                            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                            player = state.player
                        }
                    },
                    update = { view ->
                        view.player = state.player
                        view.resizeMode = ASPECT_MODES[aspect].second
                        SubtitleStyles.apply(view.subtitleView, playerPrefs, serverSubtitleStyle)
                    },
                    // The player outlives this screen; a view left attached keeps the old activity alive.
                    onRelease = { it.player = null },
                    modifier = Modifier.fillMaxSize(),
                )
                PlayerControls(
                    player = state.player,
                    title = nowPlaying?.title,
                    subtitle = nowPlaying?.let { item ->
                        listOfNotNull(
                            item.showTitle,
                            item.seasonNumber?.let { s -> item.episodeNumber?.let { e -> "S$s · E$e" } },
                        ).joinToString("  ·  ").ifEmpty { null }
                    },
                    hasNext = hasNext,
                    onNext = onPlayNextNow,
                    rootFocus = controlsFocus,
                    onRestart = onRestart,
                    markers = stream?.markers.orEmpty(),
                    chapters = stream?.chapters.orEmpty(),
                    delivery = stream?.let { if (it.transcoding) "Transcoding" else "Direct play" },
                    quality = stream?.maxBitrateKbps,
                    onQuality = onQuality,
                    serverQualities = stream?.qualities?.takeIf { it.isNotEmpty() }
                        ?.let { list -> listOf<Pair<String?, String>>(null to "Automatic") + list.map { it.label to it.name } }
                        .orEmpty(),
                    serverQuality = stream?.quality,
                    onServerQuality = media?.let { it::setServerQuality },
                    onCycleAspect = if (onRestart == null) ({ aspect = (aspect + 1) % ASPECT_MODES.size }) else null,
                    aspectLabel = ASPECT_MODES[aspect].first,
                    previews = media?.previews?.collectAsStateWithLifecycle()?.value,
                    onPrevious = media?.takeIf { it.hasPrevious.collectAsStateWithLifecycle().value }?.let { it::playPrevious },
                    episodes = media?.episodes?.collectAsStateWithLifecycle()?.value.orEmpty(),
                    currentEpisode = nowPlaying?.ref,
                    onEpisode = { media?.playEpisode(it) },
                    sync = media?.sync?.collectAsStateWithLifecycle()?.value,
                    onAudioOffset = { media?.setAudioOffset(it) },
                    onSubtitleOffset = { media?.setSubtitleOffset(it) },
                    onTracksPicked = { media?.onTracksPicked() },
                    subtitleSearch = media?.subtitleSearch?.collectAsStateWithLifecycle()?.value,
                    focusHeld = overlay.trailer,
                    onClose = if (isTelevision) null else onExit,
                )
            }
            is PlayerUiState.Failed -> Column(
                Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(state.message, color = Color.White)
                if (state.other == null) state.alternative?.let { Text("${it} has this title too.", color = Color.White) }
                Spacer(Modifier.height(16.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.other?.let { Button(onClick = onOther) { Text("Play from $it") } }
                    state.alternative?.let { Button(onClick = onAlternative) { Text("Play from $it") } }
                    Button(onClick = onRetry) { Text(state.retry) }
                    if (state.checkSetUp) onCheckSetUp?.let { Button(onClick = it) { Text("Check my set-up") } }
                }
            }
            PlayerUiState.Finished -> LaunchedEffect(Unit) { onExit() }
            PlayerUiState.External -> Text("Playing in another app…", color = Color.White)
            is PlayerUiState.Stopped -> Column(
                Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(state.message, color = Color.White)
                Spacer(Modifier.height(16.dp))
                val back = remember { FocusRequester() }
                Button(onClick = onExit, modifier = Modifier.focusRequester(back)) { Text("Back") }
                LaunchedEffect(Unit) { runCatching { back.requestFocus() } }
            }
        }

        if (media != null) {
            LaunchExternalPlayer(
                request = media.external.collectAsStateWithLifecycle().value,
                onResult = media::onExternalResult,
                onMissing = media::onExternalMissing,
            )
        }

        media?.notice?.collectAsStateWithLifecycle()?.value?.let { notice ->
            ServerNotice(notice, Modifier.align(Alignment.TopCenter))
        }

        if (state is PlayerUiState.Ready) {
            SkipAndUpNext(
                overlay = overlay,
                onSkip = onSkip,
                onPlayNextNow = onPlayNextNow,
                onDismissUpNext = onDismissUpNext,
                onSkipToFilm = onSkipToFilm,
                // Hand D-pad focus back to the player controls when the overlay goes away.
                onOverlayGone = { runCatching { controlsFocus.requestFocus() } },
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

/**
 * The spinner while playback starts. A start that takes longer than usual names the server being waited for, so a
 * server that is off or busy isn't a silent spinner.
 */
@Composable
private fun Loading(server: String?) {
    var slow by remember(server) { androidx.compose.runtime.mutableStateOf(false) }
    if (server != null) {
        androidx.compose.runtime.LaunchedEffect(server) {
            kotlinx.coroutines.delay(SLOW_START_MS)
            slow = true
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        if (slow && server != null) {
            Text(
                "Waiting for $server…",
                color = Color.White.copy(alpha = 0.85f),
                style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

/** A live server answers in well under this; past it, the loading screen says what it's waiting for. */
private const val SLOW_START_MS = 3_000L

/** A message the server sent to this playback, at the top of the screen. */
@Composable
private fun ServerNotice(notice: tv.halko.app.provider.RemoteCommand.Message, modifier: Modifier = Modifier) {
    Column(
        modifier
            .padding(top = 24.dp, start = 48.dp, end = 48.dp)
            .widthIn(max = 560.dp)
            .background(Color.Black.copy(alpha = 0.8f), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        notice.title?.let { Text(it, color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.titleMedium) }
        Text(notice.text, color = Color.White.copy(alpha = 0.85f), style = androidx.compose.material3.MaterialTheme.typography.bodyLarge)
    }
}

private const val TRAILER_FOCUS_DELAY_MS = 450L

@Composable
private fun SkipAndUpNext(
    overlay: PlayerOverlay,
    onSkip: () -> Unit,
    onPlayNextNow: () -> Unit,
    onDismissUpNext: () -> Unit,
    onOverlayGone: () -> Unit,
    onSkipToFilm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val skipFocus = remember { FocusRequester() }
    val nextFocus = remember { FocusRequester() }
    Column(modifier.padding(48.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (overlay.trailer) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onPlayNextNow, modifier = Modifier.focusRequester(nextFocus)) { Text("Skip trailer") }
                OutlinedButton(onClick = onSkipToFilm) { Text("Go to the film", color = Color.White) }
            }
            // After the controls have gone, which would otherwise take the focus with them.
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(TRAILER_FOCUS_DELAY_MS)
                runCatching { nextFocus.requestFocus() }
            }
        }
        val skip = overlay.skip
        if (skip != null) {
            Button(onClick = onSkip, modifier = Modifier.focusRequester(skipFocus)) {
                Text(if (skip.type == PlaybackMarker.Type.RECAP) "Skip recap" else "Skip intro")
            }
            LaunchedEffect(skip) { runCatching { skipFocus.requestFocus() } }
        }
        val next = overlay.upNext
        if (next != null) {
            // The next episode's picture and synopsis, so the viewer knows what is coming before it starts.
            Column(
                Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.82f), RoundedCornerShape(12.dp))
                    .padding(16.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val hide = tv.halko.app.data.settings.LocalPosterOverlays.current.hideSpoilers
                    val picture = tv.halko.app.data.settings.Spoilers.picture(next, hide)
                    if (picture != null) {
                        Box(
                            Modifier
                                .width(176.dp)
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.08f)),
                        ) {
                            coil3.compose.AsyncImage(
                                model = picture,
                                contentDescription = null,
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                overlay.stillWatching -> "Still watching? Up next"
                                else -> overlay.countdown?.let { "Up next in $it" } ?: "Up next"
                            },
                            color = Color.White.copy(alpha = 0.7f),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            listOfNotNull(
                                next.seasonNumber?.let { s -> next.episodeNumber?.let { e -> "S$s · E$e" } },
                                next.title,
                            ).joinToString("  "),
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        tv.halko.app.data.settings.Spoilers.synopsis(next, hide)?.let {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                it,
                                color = Color.White.copy(alpha = 0.8f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 3,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                // How long is left before it starts by itself.
                overlay.countdown?.let { left ->
                    Spacer(Modifier.height(10.dp))
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { left.toFloat() / UP_NEXT_SECONDS },
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.2f),
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onPlayNextNow, modifier = Modifier.focusRequester(nextFocus)) { Text("Play now") }
                    OutlinedButton(onClick = onDismissUpNext) { Text("Keep watching", color = Color.White) }
                }
            }
            LaunchedEffect(next.ref) { runCatching { nextFocus.requestFocus() } }
        }
    }
    val showing = overlay.skip != null || overlay.upNext != null || overlay.trailer
    LaunchedEffect(showing) { if (!showing) onOverlayGone() }
}

/**
 * Holds the display mode while this player screen is open ([DisplayModeHold]): the mode from before playback comes
 * back only when no player screen follows this one. Open it for the whole screen, not only once the video is ready, so
 * the next episode's screen takes the hold over before this one lets go.
 */
@Composable
internal fun HoldDisplayMode(context: Context) {
    val activity = remember(context) { context.findActivity() } ?: return
    DisposableEffect(activity) {
        val window = activity.window
        DisplayModeHold.shared.open(window.attributes.preferredDisplayModeId)
        onDispose {
            DisplayModeHold.shared.close { mode -> window.attributes = window.attributes.apply { preferredDisplayModeId = mode } }
        }
    }
}

/**
 * Auto frame-rate: switches the display to a mode whose refresh rate matches the
 * video (23.976 → 23.976/47.95 Hz, 25 → 25/50 Hz…) at the current resolution. Putting
 * the earlier mode back is [HoldDisplayMode]'s job, so the mode carries over to the next episode.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun FrameRateMatcher(context: Context, player: androidx.media3.common.Player) {
    val activity = remember(context) { context.findActivity() } ?: return
    DisposableEffect(player) {
        val window = activity.window
        fun apply(fps: Float) {
            @Suppress("DEPRECATION") // Activity.display needs API 30; minSdk is 28.
            val display = if (android.os.Build.VERSION.SDK_INT >= 30) activity.display else activity.windowManager.defaultDisplay
            val modeId = FrameRates.bestMode(display, fps) ?: return
            if (window.attributes.preferredDisplayModeId != modeId) {
                window.attributes = window.attributes.apply { preferredDisplayModeId = modeId }
            }
        }
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                player.exoPlayer()?.videoFormat?.frameRate?.takeIf { it > 0 }?.let(::apply)
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
}

internal object FrameRates {
    /** The display mode at the current resolution whose refresh rate is the frame rate or a whole multiple of it. */
    fun bestMode(display: android.view.Display?, fps: Float): Int? {
        display ?: return null
        val current = display.mode
        val candidates = display.supportedModes.filter {
            it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight
        }
        return pick(candidates.map { it.modeId to it.refreshRate }, fps)
    }

    /**
     * An exact rate at the lowest whole multiple (1×, 2×…) first: 23.976 fps must not land
     * on 24 Hz, which drops a frame every ~40 s. Then the closest near-match; null if none.
     */
    fun pick(modes: List<Pair<Int, Float>>, fps: Float): Int? {
        fun within(tolerance: Float) = (1..5).firstNotNullOfOrNull { multiple ->
            modes.filter { (_, rate) -> kotlin.math.abs(rate - fps * multiple) < tolerance }
                .minByOrNull { (_, rate) -> kotlin.math.abs(rate - fps * multiple) }?.first
        }
        return within(EXACT) ?: within(NEAR)
    }

    private const val EXACT = 0.01f
    private const val NEAR = 0.05f
}

/** Phones: landscape and hidden system bars while the player is open; restored on exit. */
@Composable
private fun ImmersiveLandscape(context: Context) {
    DisposableEffect(Unit) {
        val activity = context.findActivity() ?: return@DisposableEffect onDispose { }
        val previousOrientation = activity.requestedOrientation
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = previousOrientation
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Picture sizes the media player cycles through. */
private val ASPECT_MODES = listOf(
    "Fit" to androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT,
    "Zoom" to androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
    "Stretch" to androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL,
)
