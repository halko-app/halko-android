// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.AvTimer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import tv.halko.app.ui.theme.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import tv.halko.app.provider.PlaybackMarker
import tv.halko.app.ui.theme.HalkoColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import tv.halko.app.ui.theme.onMouseMove

/** One selectable audio or subtitle track. */
data class TrackChoice(val label: String, val selected: Boolean, val select: (Player) -> Unit)

/**
 * Halko's player controls for TV and phone, drawn over a controller-less PlayerView.
 *
 * Remote: OK shows the controls; with them hidden, Left/Right seek 10 s and Up/Down
 * show them. Back hides them before it leaves the player. They hide after 5 s of play.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerControls(
    player: Player,
    title: String?,
    subtitle: String?,
    hasNext: Boolean,
    onNext: () -> Unit,
    /** Lets overlays (skip / Up Next) take focus back from the controls. */
    rootFocus: FocusRequester,
    /** Live TV: reconnect the stream from scratch (shown as a Restart button when set). */
    onRestart: (() -> Unit)? = null,
    /** Intro, recap and credits, marked on the seek bar. */
    markers: List<PlaybackMarker> = emptyList(),
    /** Chapters: ticks on the seek bar, the current one's name, and a list to jump between them. */
    chapters: List<tv.halko.app.provider.Chapter> = emptyList(),
    /** "Direct play" or "Transcoding", added to the picture line under the title. */
    delivery: String? = null,
    /** Media: the quality cap and a way to change it (restarts the server session at the same spot). */
    quality: Int? = null,
    onQuality: ((Int?) -> Unit)? = null,
    /** The server's own quality choices (label to name; a null label is automatic), replacing the bitrate caps. */
    serverQualities: List<Pair<String?, String>> = emptyList(),
    serverQuality: String? = null,
    onServerQuality: ((String?) -> Unit)? = null,
    /** Cycles fit / zoom / stretch; [aspectLabel] names the current one. */
    onCycleAspect: (() -> Unit)? = null,
    aspectLabel: String? = null,
    /** Media: pictures shown over the seek bar while scrubbing. */
    previews: SeekPreviewLoader? = null,
    /** Media episodes: back to the previous one, and the season's list. */
    onPrevious: (() -> Unit)? = null,
    episodes: List<tv.halko.app.core.model.MediaItem> = emptyList(),
    currentEpisode: tv.halko.app.core.model.MediaRef? = null,
    onEpisode: (tv.halko.app.core.model.MediaRef) -> Unit = {},
    /** Media: audio and subtitle delays in ms (positive is later); no Sync button when null. */
    sync: Pair<Long, Long>? = null,
    onAudioOffset: (Long) -> Unit = {},
    onSubtitleOffset: (Long) -> Unit = {},
    /** Called just before the viewer picks an audio or subtitle track. */
    onTracksPicked: () -> Unit = {},
    /** Media: looking for subtitles online through the server, offered in the Subtitles menu; null when it can't. */
    subtitleSearch: SubtitleSearch? = null,
    /** Buttons drawn over the player (cinema mode's) keep the remote: the controls stay away and leave focus alone. */
    focusHeld: Boolean = false,
    /** A back button at the top left, for a touch screen (a remote has its Back key); null draws none. */
    onClose: (() -> Unit)? = null,
) {
    var visible by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(player.isPlaying) }
    var picture by remember { mutableStateOf<String?>(null) }
    var speed by remember { mutableStateOf(1f) }
    var dialog by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val playFocus = remember { FocusRequester() }
    val panelFocus = remember { PANEL_BUTTONS.associateWith { FocusRequester() } }
    /** The panel last opened: its button gets focus back when the panel closes, until the controls hide. */
    var lastPanel by remember { mutableStateOf<String?>(null) }
    /** The player area itself holds focus rather than a control: right while the controls are hidden. */
    var areaFocused by remember { mutableStateOf(false) }
    /** It or one of its controls holds focus, rather than something drawn over it (Skip intro). */
    var areaHasFocus by remember { mutableStateOf(false) }

    /** A mouse brought the controls up: the remote's focus stays where it is (Skip intro, say). */
    var shownByMouse by remember { mutableStateOf(false) }

    fun poke(mouse: Boolean = false) {
        if (!visible || !mouse) shownByMouse = mouse
        visible = true
        interaction++
    }

    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
            buffered = player.bufferedPosition
            playing = player.isPlaying
            picture = pictureLabel(player)
            speed = player.playbackParameters.speed
            delay(250)
        }
    }
    // Auto-hide while playing.
    LaunchedEffect(visible, interaction, playing, dialog) {
        if (visible && playing && dialog == null) {
            delay(HIDE_AFTER_MS)
            visible = false
        }
    }
    LaunchedEffect(focusHeld) { if (focusHeld) visible = false }
    LaunchedEffect(dialog) { dialog?.let { lastPanel = it } }
    LaunchedEffect(visible) {
        if (focusHeld || visible) return@LaunchedEffect
        lastPanel = null
        // Controls that only a mouse brought up leave the remote where it was.
        if (!shownByMouse || areaHasFocus) runCatching { rootFocus.requestFocus() }
    }
    // While the controls show with no panel open, a control holds the remote: Play / Pause when they appear, the
    // panel's button when a panel closes, and either when something else (an overlay leaving, a return to the app)
    // hands focus to the player area, where the arrows would do nothing.
    suspend fun focusControl() {
        val target = lastPanel?.let { panelFocus[panelButton(it)] } ?: playFocus
        if (focusNow(target) || focusWhenLaidOut(target)) return
        if (target !== playFocus) focusWhenLaidOut(playFocus)
    }
    LaunchedEffect(visible, dialog) {
        if (visible && dialog == null && !focusHeld && (!shownByMouse || areaFocused || lastPanel != null)) focusControl()
    }
    LaunchedEffect(areaFocused) {
        if (areaFocused && visible && dialog == null && !focusHeld) focusControl()
    }
    BackHandler(enabled = visible || dialog != null) {
        if (dialog != null) dialog = null else visible = false
    }

    fun seekBy(deltaMs: Long) {
        val target = (player.currentPosition + deltaMs).coerceIn(0, duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
        player.seekTo(target)
        position = target
        poke()
    }

    fun seekTo(targetMs: Long) {
        val target = targetMs.coerceIn(0, duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
        player.seekTo(target)
        position = target
        poke()
    }

    Box(
        Modifier
            .fillMaxSize()
            .onFocusChanged {
                areaFocused = it.isFocused
                areaHasFocus = it.hasFocus
            }
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (visible) {
                    // A mouse leaves the buttons unable to take focus until a key is pressed, so a remote that follows it
                    // would find the player area focused, where the arrows do nothing.
                    val arrow = event.key == Key.DirectionUp || event.key == Key.DirectionDown ||
                        event.key == Key.DirectionLeft || event.key == Key.DirectionRight
                    val stuck = arrow && areaFocused && dialog == null && !focusHeld
                    if (stuck) {
                        poke()
                        scope.launch { focusControl() }
                    }
                    return@onPreviewKeyEvent stuck
                }
                when (event.key) {
                    Key.DirectionLeft -> { seekBy(-SEEK_MS); true }
                    Key.DirectionRight -> { seekBy(SEEK_MS); true }
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                        // A held key repeats: only its first press counts, so a press that opened the player from a
                        // card doesn't go on to pause it.
                        if (event.nativeKeyEvent.repeatCount == 0) {
                            if (player.isPlaying) player.pause() else player.play()
                            poke()
                        }
                        true
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.DirectionUp, Key.DirectionDown, Key.Menu -> { poke(); true }
                    else -> false
                }
            }
            .onMouseMove { if (!focusHeld) poke(mouse = true) }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (visible) visible = false else poke()
            },
    ) {
        AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                // Top: what's playing.
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent)))
                        .padding(horizontal = tv.halko.app.ui.tv.TvSafeHorizontal, vertical = 24.dp),
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        onClose?.let { close ->
                            IconButton(onClick = close, modifier = Modifier.padding(end = 8.dp).size(48.dp)) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            subtitle?.let { Text(it, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.titleSmall) }
                            title?.let { Text(it, color = Color.White, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            listOfNotNull(picture, delivery).joinToString("  ·  ").takeIf { it.isNotEmpty() }?.let {
                                Text(it, color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                        Clock(remainingMs = if (duration > 0) ((duration - position) / speed).toLong() else null)
                    }
                }
                // Bottom: seek bar and buttons.
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                        // The remote's focused button has its name under it: keep that inside the safe area too.
                        .padding(horizontal = tv.halko.app.ui.tv.TvSafeHorizontal)
                        .padding(top = 24.dp, bottom = if (onClose == null) 40.dp else 24.dp),
                ) {
                    SeekBar(
                        position, buffered, duration, markers,
                        onSeekBy = ::seekBy, onSeekTo = ::seekTo, onInteract = ::poke,
                        previews = previews, chapters = chapters, touch = onClose != null,
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(formatTime(position), color = Color.White, style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.weight(1f))
                        chapterAt(chapters, position)?.let { chapter ->
                            Text(
                                chapter.title,
                                color = Color.White.copy(alpha = 0.8f),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 480.dp),
                            )
                            Spacer(Modifier.weight(1f))
                        }
                        Text(
                            if (duration > 0) "-" + formatTime(duration - position) else "",
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    // A touch screen gets 48 dp buttons. When the row doesn't fit (a phone held upright), the
                    // transport buttons take a line of their own and the rest wrap below, so none goes off screen.
                    val buttonSize = if (onClose != null) TOUCH_BUTTON_DP else REMOTE_BUTTON_DP
                    val transportCount = 3 + (if (onRestart == null && duration > 0) 1 else 0)
                    val toolCount = 3 + listOf(
                        onQuality != null, sync != null, onCycleAspect != null, chapters.size > 1,
                        episodes.isNotEmpty(), onPrevious != null, hasNext, onRestart != null,
                    ).count { it }
                    val transportButtons: @Composable () -> Unit = {
                        ControlButton(size = buttonSize, icon = Icons.Rounded.Replay10, "Back 10 seconds") { seekBy(-SEEK_MS) }
                        ControlButton(
                            size = buttonSize,
                            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            if (playing) "Pause" else "Play",
                            Modifier.focusRequester(playFocus),
                        ) {
                            if (player.isPlaying) player.pause() else player.play()
                            poke()
                        }
                        ControlButton(size = buttonSize, icon = Icons.Rounded.Forward10, "Forward 10 seconds") { seekBy(SEEK_MS) }
                        if (onRestart == null && duration > 0) {
                            ControlButton(size = buttonSize, icon = Icons.Rounded.Replay, "Start over") {
                                player.seekTo(0)
                                position = 0
                                poke()
                            }
                        }
                    }
                    val toolButtons: @Composable () -> Unit = {
                        ControlButton(size = buttonSize, icon = Icons.Rounded.Audiotrack, "Audio", Modifier.focusRequester(panelFocus.getValue(DIALOG_AUDIO))) { dialog = DIALOG_AUDIO }
                        ControlButton(size = buttonSize, icon = Icons.Rounded.Subtitles, "Subtitles", Modifier.focusRequester(panelFocus.getValue(DIALOG_TEXT))) { dialog = DIALOG_TEXT }
                        ControlButton(size = buttonSize, icon = Icons.Rounded.Speed, "Playback speed", Modifier.focusRequester(panelFocus.getValue(DIALOG_SPEED))) { dialog = DIALOG_SPEED }
                        if (onQuality != null) ControlButton(size = buttonSize, icon = Icons.Rounded.HighQuality, "Quality", Modifier.focusRequester(panelFocus.getValue(DIALOG_QUALITY))) { dialog = DIALOG_QUALITY }
                        if (sync != null) ControlButton(size = buttonSize, icon = Icons.Rounded.AvTimer, "Audio and subtitle sync", Modifier.focusRequester(panelFocus.getValue(DIALOG_SYNC))) { dialog = DIALOG_SYNC }
                        onCycleAspect?.let { cycle ->
                            ControlButton(size = buttonSize, icon = Icons.Rounded.AspectRatio, aspectLabel?.let { "Picture: $it" } ?: "Picture size") {
                                cycle()
                                poke()
                            }
                        }
                        if (chapters.size > 1) ControlButton(size = buttonSize, icon = Icons.Rounded.Bookmarks, "Chapters", Modifier.focusRequester(panelFocus.getValue(DIALOG_CHAPTERS))) { dialog = DIALOG_CHAPTERS }
                        if (episodes.isNotEmpty()) ControlButton(size = buttonSize, icon = Icons.Rounded.VideoLibrary, "Episodes", Modifier.focusRequester(panelFocus.getValue(DIALOG_EPISODES))) { dialog = DIALOG_EPISODES }
                        onPrevious?.let { ControlButton(size = buttonSize, icon = Icons.Rounded.SkipPrevious, "Previous episode", onClick = it) }
                        if (hasNext) ControlButton(size = buttonSize, icon = Icons.Rounded.SkipNext, "Next episode", onClick = onNext)
                        onRestart?.let { restart ->
                            ControlButton(size = buttonSize, icon = Icons.Rounded.RestartAlt, "Restart stream") {
                                restart()
                                poke()
                            }
                        }
                    }
                    val oneRow: @Composable () -> Unit = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BUTTON_GAP_DP.dp)) {
                            transportButtons()
                            Spacer(Modifier.weight(1f))
                            toolButtons()
                        }
                    }
                    // A remote's screen is always wide enough, so the TV skips the measuring.
                    if (onClose == null) oneRow() else BoxWithConstraints(Modifier.fillMaxWidth()) {
                        if (controlsFitOneRow(transportCount + toolCount, maxWidth.value, buttonSize, BUTTON_GAP_DP)) {
                            oneRow()
                        } else {
                            Column(
                                Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BUTTON_GAP_DP.dp)) {
                                    transportButtons()
                                }
                                androidx.compose.foundation.layout.FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(BUTTON_GAP_DP.dp, Alignment.CenterHorizontally),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    toolButtons()
                                }
                            }
                        }
                    }
                }
            }
        }

        if (dialog == DIALOG_FIND && subtitleSearch != null) {
            SubtitleSearchPanel(
                search = subtitleSearch,
                onDone = { dialog = null; poke() },
                onInteract = ::poke,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        } else if (dialog == DIALOG_CHAPTERS) {
            ChaptersPanel(
                chapters = chapters,
                current = chapterAt(chapters, position),
                onPick = { chapter ->
                    player.seekTo(chapter.startMs)
                    position = chapter.startMs
                    dialog = null
                    poke()
                },
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        } else if (dialog == DIALOG_SYNC && sync != null) {
            SyncDialog(
                audioMs = sync.first,
                subtitleMs = sync.second,
                onAudio = { onAudioOffset(it); poke() },
                onSubtitle = { onSubtitleOffset(it); poke() },
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        } else dialog?.let { kind ->
            val choices = when (kind) {
                DIALOG_EPISODES -> episodes.map { ep ->
                    val number = ep.episodeNumber?.let { "E$it  " }.orEmpty()
                    TrackChoice(number + ep.title, ep.ref == currentEpisode) { onEpisode(ep.ref) }
                }
                DIALOG_AUDIO -> trackChoices(player.currentTracks, C.TRACK_TYPE_AUDIO, allowOff = false)
                DIALOG_TEXT -> trackChoices(player.currentTracks, C.TRACK_TYPE_TEXT, allowOff = true) +
                    listOfNotNull(subtitleSearch?.let { TrackChoice(findLabel(it), false) {} })
                DIALOG_QUALITY -> if (serverQualities.isNotEmpty() && onServerQuality != null) {
                    serverQualities.map { (label, name) -> TrackChoice(name, serverQuality == label) { onServerQuality(label) } }
                } else {
                    PlayOptions.QUALITIES.map { (kbps, label) ->
                        TrackChoice(label, quality == kbps) { onQuality?.invoke(kbps) }
                    }
                }
                else -> SPEEDS.map { speed ->
                    TrackChoice(if (speed == 1f) "Normal" else "${speed}×", player.playbackParameters.speed == speed) { it.setPlaybackSpeed(speed) }
                }
            }
            ChoiceDialog(
                title = when (kind) {
                    DIALOG_EPISODES -> episodes.firstOrNull()?.seasonNumber?.let { "Season $it" } ?: "Episodes"
                    DIALOG_AUDIO -> "Audio"
                    DIALOG_TEXT -> "Subtitles"
                    DIALOG_QUALITY -> "Quality"
                    else -> "Playback speed"
                },
                choices = choices,
                onChoose = { choice ->
                    if (kind == DIALOG_TEXT && subtitleSearch != null && choice.label == findLabel(subtitleSearch) && !choice.selected) {
                        dialog = DIALOG_FIND
                        poke()
                        return@ChoiceDialog
                    }
                    if (kind == DIALOG_AUDIO || kind == DIALOG_TEXT) onTracksPicked()
                    choice.select(player)
                    dialog = null
                    poke()
                },
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

@Composable
private fun SeekBar(
    position: Long,
    buffered: Long,
    duration: Long,
    markers: List<PlaybackMarker>,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onInteract: () -> Unit,
    previews: SeekPreviewLoader? = null,
    chapters: List<tv.halko.app.provider.Chapter> = emptyList(),
    /** A touch screen: the band that a tap or drag seeks in is 48 dp high. */
    touch: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    // While a finger drags, the bar shows where it will land; the seek happens once, on release.
    var dragTarget by remember { mutableStateOf<Long?>(null) }
    val scrubbing = focused || dragTarget != null
    val shown = dragTarget ?: position
    val fraction = if (duration > 0) (shown.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val currentDuration by rememberUpdatedState(duration)
    val seekTo by rememberUpdatedState(onSeekTo)
    val interact by rememberUpdatedState(onInteract)
    val bufferedFraction = if (duration > 0) (buffered.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val barHeight = if (focused) 6.dp else 4.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth
        Column {
            // While scrubbing, a picture of that moment (when the server has previews) above the time.
            if (previews != null && scrubbing && duration > 0) {
                val frameIndex = previews.frameIndex(shown)
                var frame by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
                LaunchedEffect(frameIndex) { previews.frame(shown)?.let { frame = it } }
                frame?.let { image ->
                    val previewWidth = 240.dp
                    androidx.compose.foundation.Image(
                        bitmap = image,
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier
                            .offset(x = (width * fraction - previewWidth / 2).coerceIn(0.dp, (width - previewWidth).coerceAtLeast(0.dp)))
                            .width(previewWidth)
                            .aspectRatio(image.width.toFloat() / image.height.coerceAtLeast(1))
                            .border(2.dp, Color.White, RoundedCornerShape(6.dp))
                            .padding(2.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                }
            }
            // The time label, the bar and (on touch) room below it make one band: a finger or a mouse anywhere in it seeks,
            // and a screen reader hears it as one slider.
            Column(
                Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            interact()
                            // Until the length is known, every place on the bar would be the start.
                            if (currentDuration > 0) seekTo(seekTargetAt(offset.x, size.width.toFloat(), currentDuration))
                        }
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                interact()
                                if (currentDuration > 0) dragTarget = seekTargetAt(offset.x, size.width.toFloat(), currentDuration)
                            },
                            onDragEnd = {
                                dragTarget?.let(seekTo)
                                dragTarget = null
                            },
                            onDragCancel = { dragTarget = null },
                        ) { change, _ ->
                            change.consume()
                            interact()
                            if (currentDuration > 0) dragTarget = seekTargetAt(change.position.x, size.width.toFloat(), currentDuration)
                        }
                    }
                    .semantics(mergeDescendants = true) {
                        contentDescription = "Position"
                        if (duration > 0) {
                            stateDescription = spokenPosition(shown, duration)
                            progressBarRangeInfo = ProgressBarRangeInfo(shown / 1000f, 0f..(duration / 1000f))
                            setProgress { seconds ->
                                seekTo((seconds * 1000).toLong())
                                true
                            }
                        }
                    },
            ) {
                Box(Modifier.fillMaxWidth().height(28.dp)) {
                    if (scrubbing && duration > 0) {
                        Text(
                            formatTime(shown),
                            color = Color.Black,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier
                                .offset(x = (width * fraction - 32.dp).coerceIn(0.dp, (width - 64.dp).coerceAtLeast(0.dp)))
                                .width(64.dp)
                                .background(Color.White, RoundedCornerShape(tv.halko.app.ui.theme.Radius.small))
                                .padding(vertical = 2.dp)
                                .clearAndSetSemantics {},
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(barHeight)
                        .focusable(interactionSource = interaction)
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            // Holding the key repeats; the longer it's held, the bigger each step.
                            val step = seekStep(event.nativeKeyEvent.repeatCount)
                            when (event.key) {
                                Key.DirectionLeft -> { onSeekBy(-step); true }
                                Key.DirectionRight -> { onSeekBy(step); true }
                                else -> { onInteract(); false }
                            }
                        }
                        .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(3.dp)),
                ) {
                    Box(Modifier.fillMaxWidth(bufferedFraction).height(barHeight).background(Color.White.copy(alpha = 0.35f), RoundedCornerShape(3.dp)))
                    // Intro, recap and credits as lighter bands.
                    if (duration > 0) markers.forEach { m ->
                        val start = (m.startMs.toFloat() / duration).coerceIn(0f, 1f)
                        val end = (m.endMs.toFloat() / duration).coerceIn(start, 1f)
                        Box(
                            Modifier
                                .offset(x = width * start)
                                .width(width * (end - start))
                                .height(barHeight)
                                .background(Color.White.copy(alpha = 0.45f)),
                        )
                    }
                    Box(Modifier.fillMaxWidth(fraction).height(barHeight).background(HalkoColors.Primary, RoundedCornerShape(3.dp)))
                    // Chapter starts as small gaps in the bar.
                    if (duration > 0) chapters.drop(1).forEach { c ->
                        val at = (c.startMs.toFloat() / duration).coerceIn(0f, 1f)
                        Box(Modifier.offset(x = width * at - 1.dp).width(2.dp).height(barHeight).background(Color.Black.copy(alpha = 0.7f)))
                    }
                    // Focused: a round handle at the playhead, overlapping the bar without moving anything.
                    if (scrubbing && duration > 0) {
                        Box(
                            Modifier
                                .offset(x = (width * fraction - 7.dp).coerceIn(0.dp, (width - 14.dp).coerceAtLeast(0.dp)))
                                .requiredSize(14.dp)
                                .background(Color.White, androidx.compose.foundation.shape.CircleShape),
                        )
                    }
                }
                // 28 dp above the bar and 16 below make the 48 dp touch band; a remote needs no extra room.
                if (touch) Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/** 10 s per press; held down, 30 s after a moment and a minute after a few seconds. */
internal fun seekStep(repeatCount: Int): Long = when {
    repeatCount >= 20 -> 60_000L
    repeatCount >= 6 -> 30_000L
    else -> SEEK_MS
}

/** The point of the title under a finger [x] pixels along a bar [width] pixels wide. */
internal fun seekTargetAt(x: Float, width: Float, duration: Long): Long {
    if (width <= 0f || duration <= 0) return 0
    return ((x / width).coerceIn(0f, 1f) * duration).toLong()
}

/** The position for a screen reader: "12 minutes of 45", or "1 hour 5 minutes of 2 hours 10 minutes". */
internal fun spokenPosition(position: Long, duration: Long): String {
    if (duration <= 0) return spokenTime(position)
    val pos = (position / 1000).coerceAtLeast(0)
    val total = duration / 1000
    if (pos >= 60 && pos < 3600 && total >= 60 && total < 3600) return "${plural(pos / 60, "minute")} of ${total / 60}"
    return "${spokenTime(position)} of ${spokenTime(duration)}"
}

private fun spokenTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    if (total < 60) return plural(total, "second")
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    return listOfNotNull(
        plural(hours, "hour").takeIf { hours > 0 },
        plural(minutes, "minute").takeIf { minutes > 0 || hours == 0L },
    ).joinToString(" ")
}

private fun plural(n: Long, unit: String) = if (n == 1L) "1 $unit" else "$n ${unit}s"

/** The time now, and when the title will finish at the current speed. */
@Composable
private fun Clock(remainingMs: Long?) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val format = remember { java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT) }
    Column(horizontalAlignment = Alignment.End) {
        Text(format.format(java.util.Date(now)), color = Color.White, style = MaterialTheme.typography.titleMedium)
        remainingMs?.let {
            Text("Ends at " + format.format(java.util.Date(now + it)), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** "2160p · HDR · 23.976 fps" for the playing video. */
@OptIn(UnstableApi::class)
private fun pictureLabel(player: Player): String? {
    val format = player.exoPlayer()?.videoFormat ?: return null
    val height = format.height.takeIf { it > 0 } ?: return null
    val hdr = when (format.colorInfo?.colorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> if (format.sampleMimeType == androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION) "Dolby Vision" else "HDR10"
        C.COLOR_TRANSFER_HLG -> "HLG"
        else -> null
    }
    val fps = format.frameRate.takeIf { it > 0 }?.let { "%.3f".format(it).trimEnd('0').trimEnd('.') + " fps" }
    return listOfNotNull("${height}p", hdr, fps).joinToString(" · ")
}

@Composable
private fun ControlButton(
    size: Float,
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    tv.halko.app.ui.theme.HoverLooksFocused(interaction)
    Box(contentAlignment = Alignment.TopCenter) {
        IconButton(
            onClick = onClick,
            interactionSource = interaction,
            modifier = modifier
                .size(size.dp)
                .background(if (focused) Color.White else Color.Transparent, RoundedCornerShape((size / 2).dp)),
        ) {
            Icon(icon, contentDescription = label, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(24.dp))
        }
        // The focused button's name, drawn below it without moving the row.
        if (focused) {
            Text(
                label,
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.wrapContentWidth(unbounded = true).offset(y = 50.dp),
            )
        }
    }
}

@Composable
private fun ChoiceDialog(title: String, choices: List<TrackChoice>, onChoose: (TrackChoice) -> Unit, modifier: Modifier = Modifier) {
    val first = remember { FocusRequester() }
    val start = choices.indexOfFirst { it.selected }.coerceAtLeast(0)
    tv.halko.app.ui.tv.PlayerSidePanel(title, modifier) {
        if (choices.isEmpty()) Text("Nothing to choose from.", color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(8.dp))
        LazyColumn(
            state = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (start - 2).coerceAtLeast(0)),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(choices) { i, choice ->
                tv.halko.app.ui.theme.ListItem(
                    selected = choice.selected,
                    onClick = { onChoose(choice) },
                    headlineContent = { Text(choice.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingContent = if (choice.selected) {
                        { Icon(Icons.Rounded.Check, contentDescription = "Selected") }
                    } else {
                        null
                    },
                    modifier = if (i == start) Modifier.focusRequester(first) else Modifier,
                )
            }
        }
    }
    LaunchedEffect(Unit) { focusWhenLaidOut(first) }
}

internal fun trackChoices(tracks: Tracks, type: Int, allowOff: Boolean): List<TrackChoice> {
    val out = ArrayList<TrackChoice>()
    var anySelected = false
    for (group in tracks.groups.filter { it.type == type }) {
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val format = group.getTrackFormat(i)
            val selected = group.isTrackSelected(i)
            anySelected = anySelected || selected
            val language = format.language?.let { Locale.forLanguageTag(it).displayLanguage.takeIf { d -> d.isNotBlank() } ?: it }
            val details = listOfNotNull(
                format.codecs?.substringBefore('.')?.uppercase()?.takeIf { type == C.TRACK_TYPE_AUDIO },
                format.channelCount.takeIf { it > 0 && type == C.TRACK_TYPE_AUDIO }?.let { channels(it) },
            ).joinToString(" ")
            val label = listOfNotNull(format.label ?: language ?: "Track ${out.size + 1}", details.takeIf { it.isNotEmpty() }).joinToString(" · ")
            out += TrackChoice(label, selected) { p ->
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(type, false)
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                    .build()
            }
        }
    }
    if (allowOff) {
        out.add(0, TrackChoice("Off", !anySelected) { p ->
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, true).build()
        })
    }
    return out
}

private fun channels(count: Int) = when (count) {
    1 -> "Mono"
    2 -> "Stereo"
    6 -> "5.1"
    8 -> "7.1"
    else -> "$count ch"
}

internal fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private const val HIDE_AFTER_MS = 5_000L
private const val SEEK_MS = 10_000L

/** The player's control buttons: a remote's size, and a touch target. */
internal const val REMOTE_BUTTON_DP = 44f
internal const val TOUCH_BUTTON_DP = 48f
internal const val BUTTON_GAP_DP = 6f

/** Whether [buttons] control buttons of [button] dp, [gap] dp apart, fit on one line [width] dp wide. */
internal fun controlsFitOneRow(buttons: Int, width: Float, button: Float, gap: Float): Boolean =
    buttons * button + (buttons - 1).coerceAtLeast(0) * gap <= width

internal const val DIALOG_AUDIO = "audio"
internal const val DIALOG_TEXT = "text"
internal const val DIALOG_FIND = "find"
/** The Subtitles menu's entry for finding more: online search, AI subtitles, or both. */
private fun findLabel(search: SubtitleSearch) = when {
    !search.canSearch -> "Make subtitles with AI…"
    search.aiKinds.isEmpty() -> "Search for subtitles…"
    else -> "Search for or make subtitles…"
}
internal const val DIALOG_SPEED = "speed"
internal const val DIALOG_QUALITY = "quality"
internal const val DIALOG_EPISODES = "episodes"
internal const val DIALOG_CHAPTERS = "chapters"
internal const val DIALOG_SYNC = "sync"
private const val AUDIO_STEP_MS = 50L
private const val SUBTITLE_STEP_MS = 250L
/** The panels that have a button of their own in the controls. */
internal val PANEL_BUTTONS = listOf(DIALOG_AUDIO, DIALOG_TEXT, DIALOG_SPEED, DIALOG_QUALITY, DIALOG_SYNC, DIALOG_CHAPTERS, DIALOG_EPISODES)
internal val PANELS = PANEL_BUTTONS + DIALOG_FIND

/** The button that opened [panel], to take focus back when it closes: subtitle search is reached from Subtitles. */
internal fun panelButton(panel: String): String = if (panel == DIALOG_FIND) DIALOG_TEXT else panel
private val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)

/** Audio and subtitle delays: Left / Right (or − / +) on each row, and Reset. */
@Composable
private fun SyncDialog(audioMs: Long, subtitleMs: Long, onAudio: (Long) -> Unit, onSubtitle: (Long) -> Unit, modifier: Modifier = Modifier) {
    val first = remember { FocusRequester() }
    tv.halko.app.ui.tv.PlayerSidePanel("Sync", modifier) {
        OffsetRow("Audio delay", audioMs, AUDIO_STEP_MS, onAudio, Modifier.focusRequester(first))
        OffsetRow("Subtitle delay", subtitleMs, SUBTITLE_STEP_MS, onSubtitle)
        Text(
            "Positive values play the sound or show subtitles later.",
            color = Color.White.copy(alpha = 0.6f),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(8.dp),
        )
        TextButton(onClick = { onAudio(0); onSubtitle(0) }, modifier = Modifier.fillMaxWidth()) {
            Text("Reset", color = Color.White, modifier = Modifier.fillMaxWidth())
        }
    }
    LaunchedEffect(Unit) { focusWhenLaidOut(first) }
}

@Composable
private fun OffsetRow(label: String, valueMs: Long, step: Long, onChange: (Long) -> Unit, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Text(label, color = Color.White, modifier = Modifier.weight(1f).padding(start = 8.dp))
        TextButton(onClick = { onChange(valueMs - step) }, modifier = modifier) { Text("−", color = Color.White) }
        Text(formatOffset(valueMs), color = Color.White, modifier = Modifier.width(80.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        TextButton(onClick = { onChange(valueMs + step) }) { Text("+", color = Color.White) }
    }
}

/** "+0.25 s", "−1.00 s", "0 s". */
internal fun formatOffset(ms: Long): String = when {
    ms == 0L -> "0 s"
    ms > 0 -> "+%.2f s".format(ms / 1000.0)
    else -> "−%.2f s".format(-ms / 1000.0)
}

/** The chapter playing at [positionMs], or null when the file has none. */
internal fun chapterAt(chapters: List<tv.halko.app.provider.Chapter>, positionMs: Long): tv.halko.app.provider.Chapter? =
    chapters.lastOrNull { it.startMs <= positionMs } ?: chapters.firstOrNull()?.takeIf { chapters.size > 1 }

/** The file's chapters with a picture of each when the server has them; OK jumps to one. Opens on the current chapter. */
@Composable
private fun ChaptersPanel(
    chapters: List<tv.halko.app.provider.Chapter>,
    current: tv.halko.app.provider.Chapter?,
    onPick: (tv.halko.app.provider.Chapter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    val start = chapters.indexOf(current).coerceAtLeast(0)
    val listState = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (start - 1).coerceAtLeast(0))
    tv.halko.app.ui.tv.PlayerSidePanel("Chapters", modifier, width = 440.dp) {
        LazyColumn(state = listState) {
            itemsIndexed(chapters) { i, chapter ->
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                tv.halko.app.ui.theme.HoverLooksFocused(interaction)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.Transparent, RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium))
                        .then(if (i == start) Modifier.focusRequester(focus) else Modifier)
                        .clickable(interactionSource = interaction, indication = null) { onPick(chapter) }
                        .padding(8.dp),
                ) {
                    Box(
                        Modifier
                            .width(120.dp)
                            .aspectRatio(16f / 9f)
                            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                            .then(if (focused) Modifier.border(2.dp, Color.White, RoundedCornerShape(6.dp)) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (chapter.thumb != null) {
                            coil3.compose.AsyncImage(
                                model = chapter.thumb,
                                contentDescription = null,
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)),
                            )
                        } else {
                            Text("${i + 1}", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(chapter.title, color = Color.White, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            formatTime(chapter.startMs) + if (chapter == current) "  ·  Now" else "",
                            color = if (chapter == current) HalkoColors.Primary else Color.White.copy(alpha = 0.6f),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** Lists lay their rows out after the first frame; focus the row once it's there. True once it has focus. */
internal suspend fun focusWhenLaidOut(requester: FocusRequester): Boolean {
    repeat(FOCUS_TRIES) {
        androidx.compose.runtime.withFrameNanos { }
        if (focusNow(requester)) return true
    }
    return false
}

/** Focuses [requester] without waiting for a frame; false when it isn't on screen yet. */
private fun focusNow(requester: FocusRequester): Boolean {
    // Capturing succeeds only once the node really has focus.
    val focused = runCatching { requester.requestFocus(); requester.captureFocus() }.getOrDefault(false)
    if (focused) requester.freeFocus()
    return focused
}

private const val FOCUS_TRIES = 5
