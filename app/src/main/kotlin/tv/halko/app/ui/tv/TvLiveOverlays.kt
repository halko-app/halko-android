// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.tv.material3.Icon
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme
import tv.halko.app.player.exoPlayer
import tv.halko.app.player.formatTime
import tv.halko.app.ui.live.LiveChannelRow
import tv.halko.app.ui.live.LiveGroup
import tv.halko.app.ui.live.LiveInfo
import tv.halko.app.ui.live.progressAt
import tv.halko.app.ui.live.timeRange
import tv.halko.app.ui.theme.ListItem
import tv.halko.app.ui.theme.HalkoColors
import tv.halko.app.ui.theme.TvSurface
import kotlinx.coroutines.delay
import tv.halko.app.ui.theme.onMouseMove

/** What the OK overlay can do. */
enum class LiveAction { GUIDE, PLAY_PAUSE, CATCHUP, RESTART, START_OVER, BACK_TO_LIVE, AUDIO, SUBTITLES, ASPECT, SLEEP, INFO, REFRESH_PLAYLIST, FAVOURITE, GUIDE_TIME, DECODER, CHECK_SETUP }

/**
 * The OK overlay, top to bottom: channel and programme details with the stream's badges; the seek row (back,
 * the selectable seek bar that scrubs into the archive, forward, then Start over or Back to live, and Restart);
 * on Down, recent channels with "Clear recent" at the end; and, on Down from there, the rest of the actions as named icons
 * (EPG, catch-up, favourite, audio, subtitles, aspect ratio, sleep timer, guide time, decoder, stream info, refresh playlist). Playback carries on behind it, and it closes by itself after [timeoutMs] without a key press (0 = stays open).
 */
@Composable
fun LiveNowOverlay(
    info: LiveInfo,
    player: Player?,
    startOver: Programme?,
    canStartOver: Boolean,
    recents: List<LiveChannelRow>,
    onAction: (LiveAction) -> Unit,
    replay: () -> tv.halko.app.ui.live.ReplayPosition? = { null },
    onRecent: (Channel) -> Unit,
    modifier: Modifier = Modifier,
    onClearRecents: () -> Unit = {},
    canScrub: Boolean = false,
    onScrub: (Long) -> Unit = {},
    onDismiss: () -> Unit = {},
    timeoutMs: Long = 0,
    /** A mouse is in use. */
    mouse: Boolean = false,
    /** The channel is a favourite. */
    favourite: Boolean = false,
    /** The channel failed: offers Check my set-up beside Restart. */
    canCheckSetUp: Boolean = false,
) {
    val seekFocus = remember { FocusRequester() }
    val guideFocus = remember { FocusRequester() }
    val restartFocus = remember { FocusRequester() }
    // The rows below the seek row open one at a time on Down: recent channels, then the other actions (straight to
    // the actions when there are no recents). Going back up to the seek row folds both away.
    val recentFocus = remember { FocusRequester() }
    var recentsOpen by remember { mutableStateOf(false) }
    LaunchedEffect(recentsOpen) {
        if (recentsOpen) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { recentFocus.requestFocus() }
        }
    }
    val openRecentsOnDown = Modifier.onPreviewKeyEvent { e ->
        if (!recentsOpen && recents.isNotEmpty() && e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown) {
            recentsOpen = true
            true
        } else {
            false
        }
    }
    // A mouse has no Down: with one in use, both rows stay in view until the overlay closes.
    var allRows by remember { mutableStateOf(mouse) }
    if (mouse) allRows = true
    var moreOpen by remember { mutableStateOf(false) }
    var moreHadFocus by remember { mutableStateOf(false) }
    var moreFocused by remember { mutableStateOf(false) }
    // Moving from one action to the next reads as no focus for an instant, so the row folds only once it's really gone.
    LaunchedEffect(moreFocused) {
        if (!moreFocused && moreHadFocus) {
            androidx.compose.runtime.withFrameNanos { }
            moreOpen = false
            moreHadFocus = false
        }
    }
    LaunchedEffect(moreOpen) {
        if (moreOpen) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { guideFocus.requestFocus() }
        }
    }
    val openMoreOnDown = Modifier.onPreviewKeyEvent { e ->
        if (!moreOpen && e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown) {
            moreOpen = true
            true
        } else {
            false
        }
    }
    var badges by remember { mutableStateOf(player?.let(::streamBadges).orEmpty()) }
    var tick by remember { mutableStateOf(System.currentTimeMillis()) }
    // Where a catch-up, started-over or scrubbed programme is (null when simply live).
    var playback by remember { mutableStateOf(replay()) }
    LaunchedEffect(player, startOver) {
        while (true) {
            badges = player?.let(::streamBadges).orEmpty()
            tick = System.currentTimeMillis()
            playback = replay()
            delay(250)
        }
    }
    // Close after a quiet spell; every key press or mouse movement starts the count again.
    var activity by remember { mutableStateOf(0) }
    LaunchedEffect(activity, timeoutMs) {
        if (timeoutMs > 0) {
            delay(timeoutMs)
            onDismiss()
        }
    }
    Column(
        modifier
            .fillMaxWidth()
            .onPreviewKeyEvent {
                activity++
                false
            }
            .onMouseMove(presses = true) { activity++ }
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f), Color.Black.copy(alpha = 0.95f))))
            .padding(horizontal = TvSafeHorizontal, vertical = 20.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.size(width = 120.dp, height = 72.dp), contentAlignment = Alignment.Center) {
                AsyncImage(model = info.channel.logo, contentDescription = null, contentScale = ContentScale.Fit)
            }
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (info.channel.catchupDays > 0) {
                        CatchupMark(size = 18.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        listOfNotNull(info.channel.number?.toString(), info.channel.name).joinToString("  "),
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (info.position.isNotEmpty()) {
                        Spacer(Modifier.width(12.dp))
                        Text(info.position, style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.6f))
                    }
                    if (badges.isNotEmpty()) {
                        Spacer(Modifier.width(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { badges.forEach { Tag(it) } }
                    }
                }
                Spacer(Modifier.height(4.dp))
                val programme = info.now
                if (programme != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            programme.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            listOfNotNull(programme.timeRange(), programme.episodeLabel, programme.category).joinToString("  ·  "),
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White.copy(alpha = 0.75f),
                            maxLines = 1,
                        )
                        if (startOver != null) {
                            Spacer(Modifier.width(12.dp))
                            Tag(if (startOver.endEpochMs <= tick) "CATCH-UP" else "FROM THE START")
                        }
                    }
                    programme.description?.takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(0.85f))
                    }
                } else {
                    Text("No programme information", style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.7f))
                }
                info.next?.let {
                    Spacer(Modifier.height(4.dp))
                    Text("Next: ${it.title}  ·  ${it.timeRange()}", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // The seek bar: select it and scrub with Left / Right, like a film.
        Spacer(Modifier.height(10.dp))
        // Seek row: back, the bar, forward, then start over (or back to live) and restart on the right.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = (if (recents.isEmpty()) openMoreOnDown else openRecentsOnDown)
                .onFocusChanged { if (it.hasFocus) { recentsOpen = false; moreOpen = false } },
        ) {
            RoundButton(Icons.Rounded.Replay10, "Back 10 seconds", enabled = canScrub) { onScrub(-SCRUB_BACK_MS) }
            Spacer(Modifier.width(12.dp))
            SeekBarSurface(
                programme = info.now,
                position = playback,
                now = tick,
                canScrub = canScrub,
                paused = player?.playWhenReady == false,
                onScrub = onScrub,
                onClick = { if (startOver != null) onAction(LiveAction.PLAY_PAUSE) else onDismiss() },
                modifier = Modifier.weight(1f).focusRequester(seekFocus),
            )
            Spacer(Modifier.width(12.dp))
            RoundButton(Icons.Rounded.Forward30, "Forward 30 seconds", enabled = canScrub) { onScrub(SCRUB_FORWARD_MS) }
            if (startOver != null) {
                Spacer(Modifier.width(12.dp))
                TvActionButton(Icons.Rounded.LiveTv, "Back to live", onClick = { onAction(LiveAction.BACK_TO_LIVE) })
            } else if (canStartOver) {
                Spacer(Modifier.width(12.dp))
                TvActionButton(Icons.Rounded.Replay, "Start over", onClick = { onAction(LiveAction.START_OVER) })
            }
            Spacer(Modifier.width(8.dp))
            TvActionButton(Icons.Rounded.Refresh, "Restart", onClick = { onAction(LiveAction.RESTART) }, modifier = Modifier.focusRequester(restartFocus))
            if (canCheckSetUp) {
                Spacer(Modifier.width(8.dp))
                TvActionButton(Icons.Rounded.Checklist, "Check my set-up", onClick = { onAction(LiveAction.CHECK_SETUP) })
            }
        }

        if ((recentsOpen || allRows) && recents.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text("Recent channels", style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.75f))
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = openMoreOnDown) {
                itemsIndexed(recents, key = { _, it -> "${it.channel.playlist.value}/${it.channel.id}" }) { i, row ->
                    RecentCard(row, onClick = { onRecent(row.channel) }, modifier = if (i == 0) Modifier.focusRequester(recentFocus) else Modifier)
                }
                // Forget them all, at the end of the row.
                item(key = "clear") { ClearRecentsCard(onClick = onClearRecents) }
            }
        }

        // The rest of the actions, each an icon with its name, shown on Down from the row above.
        if (moreOpen || allRows) {
            Spacer(Modifier.height(14.dp))
            val actions = buildList {
                add(Triple(LiveAction.GUIDE, Icons.Rounded.DateRange, "EPG"))
                if (info.channel.catchupDays > 0) add(Triple(LiveAction.CATCHUP, Icons.Rounded.History, "Catch-up"))
                add(Triple(LiveAction.FAVOURITE, if (favourite) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (favourite) "Remove from favourites" else "Add to favourites"))
                add(Triple(LiveAction.AUDIO, Icons.Rounded.Audiotrack, "Audio"))
                add(Triple(LiveAction.SUBTITLES, Icons.Rounded.Subtitles, "Subtitles"))
                add(Triple(LiveAction.ASPECT, Icons.Rounded.AspectRatio, "Aspect ratio"))
                add(Triple(LiveAction.SLEEP, Icons.Rounded.Bedtime, "Sleep timer"))
                // A programme from the archive is asked for by its time in the guide, so the guide stays put meanwhile.
                if (startOver == null) add(Triple(LiveAction.GUIDE_TIME, Icons.Rounded.Schedule, "EPG time shift"))
                add(Triple(LiveAction.DECODER, Icons.Rounded.Memory, "Decoder"))
                add(Triple(LiveAction.INFO, Icons.Rounded.Info, "Stream info"))
                add(Triple(LiveAction.REFRESH_PLAYLIST, Icons.Rounded.CloudSync, "Refresh playlist"))
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                // Folds away again once focus goes back up.
                modifier = Modifier.onFocusChanged {
                    moreFocused = it.hasFocus
                    if (it.hasFocus) moreHadFocus = true
                },
            ) {
                actions.forEach { (action, icon, label) -> key(action) {
                    PlayerAction(
                        icon,
                        label,
                        onClick = { onAction(action) },
                        modifier = when (action) {
                            LiveAction.GUIDE -> Modifier.focusRequester(guideFocus)
                            // Right stops at the end rather than jumping up to the seek row.
                            actions.last().first -> Modifier.focusProperties { right = FocusRequester.Cancel }
                            else -> Modifier
                        },
                    )
                } }
            }
        }
    }
    // Start on the seek bar when there's anything to scrub through, otherwise on Restart.
    LaunchedEffect(Unit) { runCatching { if (canScrub) seekFocus.requestFocus() else restartFocus.requestFocus() } }
}

/** The overlay's seek bar: live progress through the programme on now, or the catch-up position while scrubbing. */
@Composable
private fun SeekBarSurface(
    programme: Programme?,
    position: tv.halko.app.ui.live.ReplayPosition?,
    now: Long,
    canScrub: Boolean,
    paused: Boolean,
    onScrub: (Long) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    TvSurface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.06f),
            contentColor = Color.White,
            focusedContainerColor = Color.White.copy(alpha = 0.18f),
            focusedContentColor = Color.White,
        ),
        modifier = modifier
            .height(48.dp)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val repeats = event.nativeKeyEvent.repeatCount
                val boost = when {
                    repeats > 20 -> 5 * 60_000L
                    repeats > 6 -> 60_000L
                    else -> null
                }
                when (event.key) {
                    Key.DirectionLeft -> { if (canScrub) onScrub(-(boost ?: SCRUB_BACK_MS)); canScrub }
                    Key.DirectionRight -> { if (canScrub) onScrub(boost ?: SCRUB_FORWARD_MS); canScrub }
                    else -> false
                }
            },
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.Center) {
            if (position != null) {
                ReplayBar(
                    position,
                    hint = when {
                        paused -> "Paused  ·  OK to play"
                        focused -> "Left / Right to scrub · hold to go faster"
                        else -> null
                    },
                )
            } else {
                val fraction = programme?.progressAt(now) ?: 1f
                Box(Modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.25f), RoundedCornerShape(2.dp))) {
                    Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(HalkoColors.Primary, RoundedCornerShape(2.dp)))
                }
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.background(HalkoColors.Live, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                        Text("LIVE", style = MaterialTheme.typography.labelSmall, color = Color.White)
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        when {
                            !focused -> ""
                            canScrub -> "Left to go back into this programme"
                            else -> "This channel has no catch-up"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.6f),
                    )
                    programme?.let {
                        Spacer(Modifier.width(12.dp))
                        Text(it.timeRange(), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.75f))
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    TvSurface(
        onClick = onClick,
        enabled = enabled,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.12f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
            disabledContainerColor = Color.White.copy(alpha = 0.05f),
            disabledContentColor = Color.White.copy(alpha = 0.3f),
        ),
        // Greyed out (nothing to seek on a live-only channel): skipped by focus.
        modifier = Modifier.size(44.dp).focusProperties { canFocus = enabled },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun Tag(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = Color.White,
        modifier = Modifier
            .background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun ClearRecentsCard(onClick: () -> Unit) {
    TvSurface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.06f),
            contentColor = Color.White.copy(alpha = 0.8f),
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
    ) {
        Row(Modifier.height(56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.ClearAll, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Clear recent", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun RecentCard(row: LiveChannelRow, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TvSurface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.10f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
        modifier = modifier.width(220.dp),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 56.dp, height = 36.dp), contentAlignment = Alignment.Center) {
                AsyncImage(model = row.channel.logo, contentDescription = null, contentScale = ContentScale.Fit)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    listOfNotNull(row.channel.number?.toString(), row.channel.name).joinToString("  "),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(row.now?.title ?: "—", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (row.channel.catchupDays > 0) {
                Spacer(Modifier.width(6.dp))
                CatchupMark(size = 14.dp, tint = androidx.tv.material3.LocalContentColor.current)
            }
        }
    }
}

/**
 * Channel browser over the picture: the channels of one category with what's on, and details of the focused
 * channel using the rest of the width. The categories fold away while you're in the channels; Left from a channel
 * opens them. Moving around changes nothing; OK on a channel switches.
 */
@Composable
fun LiveChannelBrowser(
    groups: List<LiveGroup>,
    browse: Pair<String, List<LiveChannelRow>>?,
    initialGroup: String,
    playing: Channel?,
    onBrowseGroup: (String) -> Unit,
    onPick: (Channel, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val channelFocus = remember { FocusRequester() }
    val groupFocus = remember { FocusRequester() }
    var focusedGroup by remember { mutableStateOf(initialGroup) }
    var focusedChannel by remember { mutableStateOf<LiveChannelRow?>(null) }
    var placed by remember { mutableStateOf(false) }
    var categoriesOpen by remember { mutableStateOf(false) }
    var categoriesHadFocus by remember { mutableStateOf(false) }
    // A category chosen with Right or OK before its channels are showing: focus moves into them when they arrive.
    var enterGroup by remember { mutableStateOf<String?>(null) }
    fun enterChannels(key: String) {
        if (key == browse?.first) {
            runCatching { channelFocus.requestFocus() }
        } else {
            enterGroup = key
            onBrowseGroup(key)
        }
    }
    // Load a category once the highlight rests on it, so scrolling through the list stays quick.
    LaunchedEffect(focusedGroup) {
        delay(GROUP_SETTLE_MS)
        onBrowseGroup(focusedGroup)
    }
    LaunchedEffect(categoriesOpen) {
        if (categoriesOpen) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { groupFocus.requestFocus() }
        }
    }
    Row(
        modifier
            .fillMaxSize()
            .background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.95f), 0.7f to Color.Black.copy(alpha = 0.88f), 1f to Color.Black.copy(alpha = 0.55f)))
            .padding(vertical = 24.dp)
            .padding(start = 24.dp),
    ) {
        if (categoriesOpen) {
            Column(
                Modifier
                    .width(200.dp)
                    // Fold away again once focus moves on to the channels.
                    .onFocusChanged {
                        if (it.hasFocus) categoriesHadFocus = true
                        else if (categoriesHadFocus) { categoriesOpen = false; categoriesHadFocus = false }
                    },
            ) {
                Text("Categories", style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(8.dp))
                val start = groups.indexOfFirst { it.key == focusedGroup }.coerceAtLeast(0)
                val state = rememberLazyListState(initialFirstVisibleItemIndex = (start - 3).coerceAtLeast(0))
                LazyColumn(state = state, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = TvFocusRoom)) {
                    itemsIndexed(groups, key = { _, g -> g.key }) { i, group ->
                        ListItem(
                            dense = true,
                            selected = group.key == browse?.first,
                            onClick = { enterChannels(group.key) },
                            headlineContent = { Text(group.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            headlineStyle = MaterialTheme.typography.labelLarge,
                            opensBeside = true,
                            modifier = Modifier
                                .then(if (i == start) Modifier.focusRequester(groupFocus) else Modifier)
                                .onFocusChanged {
                                    if (it.isFocused) {
                                        focusedGroup = group.key
                                        // Moving on to another category drops a wait for the last one.
                                        if (enterGroup != group.key) enterGroup = null
                                    }
                                }
                                .onPreviewKeyEvent { e ->
                                    // Right goes back to the channels.
                                    if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) {
                                        enterChannels(group.key)
                                        true
                                    } else {
                                        false
                                    }
                                },
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.width(320.dp)) {
            val title = groups.firstOrNull { it.key == browse?.first }?.title
                ?: listOf(LiveGroup.ALL, LiveGroup.RECENT).firstOrNull { it.key == browse?.first }?.title ?: ""
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!categoriesOpen) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Categories", tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(2.dp))
                }
                Text(title, style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val rows = browse?.second.orEmpty()
            if (browse != null && rows.isEmpty()) {
                Text("No channels here.", color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(8.dp))
            }
            key(browse?.first) {
                val current = rows.indexOfFirst { it.channel.playlist == playing?.playlist && it.channel.id == playing.id }
                val target = current.coerceAtLeast(0)
                val state = rememberLazyListState(initialFirstVisibleItemIndex = (target - 3).coerceAtLeast(0))
                LazyColumn(state = state, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = TvFocusRoom)) {
                    itemsIndexed(rows, key = { _, r -> "${r.channel.playlist.value}/${r.channel.id}" }) { i, row ->
                        BrowserRow(
                            row = row,
                            playing = i == current,
                            onClick = { browse?.first?.let { onPick(row.channel, it) } },
                            modifier = Modifier
                                .then(if (i == target) Modifier.focusRequester(channelFocus) else Modifier)
                                .onFocusChanged { if (it.isFocused) focusedChannel = row }
                                .onPreviewKeyEvent { e ->
                                    // Left opens the categories.
                                    if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) {
                                        categoriesOpen = true
                                        true
                                    } else {
                                        false
                                    }
                                },
                        )
                    }
                }
                // First time in: start on the channel that's playing.
                LaunchedEffect(rows.isNotEmpty()) {
                    if (!placed && rows.isNotEmpty() && browse?.first == initialGroup) {
                        placed = true
                        runCatching { channelFocus.requestFocus() }
                    }
                    // The category chosen from the list has arrived: go into its channels.
                    if (enterGroup != null && enterGroup == browse?.first && rows.isNotEmpty()) {
                        enterGroup = null
                        androidx.compose.runtime.withFrameNanos { }
                        runCatching { channelFocus.requestFocus() }
                    }
                }
            }
        }
        Spacer(Modifier.width(24.dp))
        focusedChannel?.let { ChannelDetails(it, Modifier.weight(1f).padding(top = 32.dp, end = 40.dp)) }
    }
    // The playing channel's category came back empty: start on the categories instead.
    LaunchedEffect(browse, groups.isNotEmpty()) {
        if (!placed && groups.isNotEmpty() && browse?.first == initialGroup && browse.second.isEmpty()) {
            placed = true
            categoriesOpen = true
        }
    }
}

@Composable
private fun BrowserRow(row: LiveChannelRow, playing: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val now = System.currentTimeMillis()
    ListItem(
        dense = true,
        selected = playing,
        onClick = onClick,
        leadingContent = {
            Box(Modifier.size(width = 44.dp, height = 28.dp), contentAlignment = Alignment.Center) {
                AsyncImage(model = row.channel.logo, contentDescription = null, contentScale = ContentScale.Fit)
            }
        },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOfNotNull(row.channel.number?.toString(), row.channel.name).joinToString("  "),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (row.channel.catchupDays > 0) {
                    Spacer(Modifier.width(6.dp))
                    CatchupMark(size = 12.dp)
                }
            }
        },
        headlineStyle = MaterialTheme.typography.labelLarge,
        supportingContent = {
            Column {
                Text(row.now?.title ?: "No programme information", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                row.now?.let { p ->
                    Spacer(Modifier.height(3.dp))
                    Box(Modifier.fillMaxWidth(0.8f).height(2.dp).background(Color.White.copy(alpha = 0.2f))) {
                        Box(Modifier.fillMaxWidth(p.progressAt(now)).height(2.dp).background(HalkoColors.Primary))
                    }
                }
            }
        },
        modifier = modifier,
    )
}

/** The focused channel: its logo and name, what's on now in full, then what's next and later. */
@Composable
private fun ChannelDetails(row: LiveChannelRow, modifier: Modifier = Modifier) {
    val nowMs = System.currentTimeMillis()
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (row.channel.logo != null) {
                Box(Modifier.size(width = 72.dp, height = 44.dp), contentAlignment = Alignment.CenterStart) {
                    AsyncImage(model = row.channel.logo, contentDescription = null, contentScale = ContentScale.Fit)
                }
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    listOfNotNull(row.channel.number?.toString(), row.channel.name).joinToString("  "),
                    style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (row.channel.catchupDays > 0) CatchupLabel(row.channel.catchupDays)
            }
        }
        Spacer(Modifier.height(16.dp))
        val now = row.now
        if (now != null) {
            val left = ((now.endEpochMs - nowMs) / 60_000).coerceAtLeast(0)
            Text("Now  ·  ${now.timeRange()}  ·  $left min left", style = MaterialTheme.typography.labelMedium, color = HalkoColors.Primary)
            Spacer(Modifier.height(2.dp))
            Text(now.title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(now.episodeLabel, now.category).joinToString("  ·  ")
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f))
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth(0.6f).height(3.dp).background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(2.dp))) {
                Box(Modifier.fillMaxWidth(now.progressAt(nowMs)).height(3.dp).background(HalkoColors.Primary, RoundedCornerShape(2.dp)))
            }
            now.description?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 5, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Text("No programme information", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.7f))
        }
        // What's next and after, one line each.
        val clock = remember { java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT) }
        val later = row.programmes.filter { it.startEpochMs >= (now?.endEpochMs ?: nowMs) }.take(4)
        if (later.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Text("Up next", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.6f))
            Spacer(Modifier.height(4.dp))
            later.forEach { p ->
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(clock.format(java.util.Date(p.startEpochMs)), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.width(72.dp))
                    Text(p.title, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Short labels for what's playing: resolution, frame rate, codecs, audio layout and bitrate. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun streamBadges(player: Player): List<String> {
    val exo = player.exoPlayer() ?: return emptyList()
    val video = exo.videoFormat
    val audio = exo.audioFormat
    return listOfNotNull(
        video?.let(::resolutionLabel),
        video?.frameRate?.takeIf { it > 0 }?.let { "%.3f".format(it).trimEnd('0').trimEnd('.') + " fps" },
        video?.let { codecLabel(it) },
        audio?.let { a ->
            listOfNotNull(codecLabel(a), channelLayout(a.channelCount)).joinToString(" ").takeIf { it.isNotEmpty() }
        },
        audio?.language?.takeIf { it.isNotBlank() && it != "und" }?.uppercase(),
        listOfNotNull(video?.bitrate, audio?.bitrate).filter { it > 0 }.sum().takeIf { it > 0 }?.let { "%.1f Mbps".format(it / 1_000_000.0) },
    )
}

internal fun resolutionLabel(format: Format): String? {
    val h = minOf(format.width, format.height).takeIf { it > 0 } ?: return null
    return when {
        h >= 2000 -> "4K"
        h >= 1000 -> "1080p"
        h >= 700 -> "720p"
        h >= 560 -> "576p"
        else -> "${h}p"
    }
}

internal fun codecLabel(format: Format): String? = when (format.sampleMimeType) {
    MimeTypes.VIDEO_H264 -> "H.264"
    MimeTypes.VIDEO_H265 -> "HEVC"
    MimeTypes.VIDEO_MPEG2 -> "MPEG-2"
    MimeTypes.VIDEO_AV1 -> "AV1"
    MimeTypes.VIDEO_VP9 -> "VP9"
    MimeTypes.AUDIO_AAC -> "AAC"
    MimeTypes.AUDIO_AC3 -> "AC-3"
    MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "E-AC-3"
    MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "DTS"
    MimeTypes.AUDIO_MPEG -> "MP3"
    MimeTypes.AUDIO_MPEG_L2 -> "MP2"
    MimeTypes.AUDIO_OPUS -> "Opus"
    null -> null
    else -> format.sampleMimeType?.substringAfter('/')?.uppercase()
}

private fun channelLayout(count: Int): String? = when (count) {
    1 -> "Mono"
    2 -> "Stereo"
    6 -> "5.1"
    8 -> "7.1"
    in 3..Int.MAX_VALUE -> "$count ch"
    else -> null
}

private const val GROUP_SETTLE_MS = 250L
private const val SCRUB_BACK_MS = 10_000L
private const val SCRUB_FORWARD_MS = 30_000L
