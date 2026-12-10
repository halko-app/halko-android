// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme
import tv.halko.app.ui.live.LiveChannelRow
import tv.halko.app.ui.live.archiveHas
import tv.halko.app.ui.live.guideKeyHint
import tv.halko.app.ui.live.startTime
import tv.halko.app.ui.live.timeRange
import tv.halko.app.ui.theme.HalkoColors
import tv.halko.app.ui.theme.TvSurface
import tv.halko.app.ui.theme.onMenuKey
import tv.halko.app.ui.theme.onMouseMove
import tv.halko.app.ui.theme.onWheel
import java.text.DateFormat
import java.util.Date

private const val MINUTE = 60_000L
private const val HALF_HOUR = 30 * MINUTE
private const val VISIBLE_MINUTES = 120
// Dense for 4K: about ten channels on screen with the details panel above.
private val ROW_HEIGHT = 42.dp
private val CHANNEL_WIDTH = 204.dp
private val CELL_SHAPE = RoundedCornerShape(tv.halko.app.ui.theme.Radius.small)
private const val DAY = 24 * 60 * MINUTE
/** Cells narrower than this show only the title. */
private val TWO_LINE_MIN = 72.dp

/** The narrowest cell that fits a programme's start and end times in full. */
private val TIME_RANGE_MIN = 132.dp

/** What the info panel above the grid describes. */
private data class Focused(val channel: Channel, val programme: Programme?)

/**
 * EPG grid: programme details on top, a 30-minute time ruler, and one row per channel.
 * Left/Right moves between programmes and scrolls time at the edges (back into the archive on
 * catch-up channels); Left at the left edge, or the group button above the channels, opens the
 * groups; Back returns to now. OK plays live, catch-up for past programmes, or sets a reminder on
 * future ones; holding OK (or the Menu key) opens the programme's menu, or the channel's on a row with no guide.
 */
@Composable
fun TvGuideGrid(
    rows: List<LiveChannelRow>,
    showNumbers: Boolean,
    earliestMs: Long,
    onPlayLive: (Channel) -> Unit,
    onPlayCatchup: (Channel, Programme) -> Unit,
    /** Holding OK on a programme, or on a row with no guide (null). */
    onOpenMenu: (LiveChannelRow, Programme?) -> Unit,
    reminders: Set<String> = emptySet(),
    onToggleReminder: (Channel, Programme) -> Unit = { _, _ -> },
    now: Long = System.currentTimeMillis(),
    groupTitle: String? = null,
    onOpenGroups: (() -> Unit)? = null,
    /** Bumped by the screen to put focus back into the grid (after picking a group). */
    focusTick: Int = 0,
    /** While the groups are open, focus stays with them even as the channels change. */
    groupsOpen: Boolean = false,
    /** The channel being watched ("playlist/id"); focus starts on it when it changes (back from the player). */
    currentKey: String? = null,
    /** The channel focus goes to ("playlist/id"), else the first channel: [currentKey] unless a menu chose another. */
    focusKey: String? = currentKey,
    /** Focus has landed on [focusKey]'s row. */
    onFocusUsed: () -> Unit = {},
) {
    var viewStart by remember { mutableLongStateOf(floorHalfHour(now)) }
    val nowStart = floorHalfHour(now)
    // Back from the past or future: return to now before leaving the guide.
    var backToNow by remember { mutableStateOf(0) }
    var focusPending by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = viewStart != nowStart) {
        viewStart = nowStart
        backToNow++
    }
    // As the clock passes a half hour, a guide left at now moves with it; focus stays where it is.
    var lastNowStart by remember { mutableLongStateOf(nowStart) }
    if (nowStart != lastNowStart) {
        viewStart = followClock(viewStart, lastNowStart, nowStart)
        lastNowStart = nowStart
    }
    var focused by remember { mutableStateOf<Focused?>(null) }
    val initialFocus = remember { FocusRequester() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val focusIndex = rows.indexOfFirst { tv.halko.app.ui.live.channelKey(it.channel) == focusKey }.coerceAtLeast(0)
    // Brings the focus row on screen (a few rows down from the top) before asking it for focus.
    suspend fun focusCurrent() {
        if (rows.isEmpty()) return
        val visible = listState.layoutInfo.visibleItemsInfo
        if (visible.none { it.index == focusIndex } || visible.lastOrNull()?.index == focusIndex) {
            listState.scrollToItem((focusIndex - 3).coerceAtLeast(0))
        }
        androidx.compose.runtime.withFrameNanos { }
        if (runCatching { initialFocus.requestFocus(androidx.compose.ui.focus.FocusDirection.Enter) }.getOrDefault(false)) onFocusUsed()
    }
    val viewEnd = viewStart + VISIBLE_MINUTES * MINUTE

    // The wheel moves time without the remote: a programme it scrolls away takes the focus with it, so the row's next one
    // takes over, or the remote would start again from the side rail.
    var gridFocused by remember { mutableStateOf(false) }
    var remoteIndex by remember { mutableStateOf(-1) }
    val remoteFocus = remember { FocusRequester() }
    var wheeled by remember { mutableStateOf(0) }
    LaunchedEffect(wheeled) {
        if (wheeled == 0) return@LaunchedEffect
        repeat(2) { androidx.compose.runtime.withFrameNanos { } }
        if (!gridFocused && listState.layoutInfo.visibleItemsInfo.any { it.index == remoteIndex }) {
            runCatching { (if (remoteIndex == focusIndex) initialFocus else remoteFocus).requestFocus() }
        }
    }

    fun scrollTime(deltaMs: Long) {
        viewStart = (viewStart + deltaMs).coerceIn(floorHalfHour(minOf(earliestMs, now)), now + 10 * 60 * MINUTE)
    }

    Column(Modifier.fillMaxSize()) {
        InfoPanel(focused, now, reminders, viewStart)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val dpPerMinute = (maxWidth - CHANNEL_WIDTH) / VISIBLE_MINUTES
            Column {
                Box(
                    Modifier.onWheel { by ->
                        if (by.y != 0f) {
                            val held = gridFocused
                            scrollTime(if (by.y > 0) HALF_HOUR else -HALF_HOUR)
                            if (held) wheeled++
                        }
                        by.y != 0f
                    },
                ) { TimeRuler(viewStart, now, dpPerMinute, groupTitle, onOpenGroups) }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = TvSafeVertical),
                    modifier = Modifier.onFocusChanged { gridFocused = it.hasFocus },
                ) {
                    itemsIndexed(rows, key = { _, it -> "${it.channel.playlist.value}/${it.channel.id}" }) { index, row ->
                        GuideRow(
                            row = row,
                            showNumber = showNumbers,
                            viewStart = viewStart,
                            viewEnd = viewEnd,
                            now = now,
                            dpPerMinute = dpPerMinute,
                            focusRequester = when (index) {
                                focusIndex -> initialFocus
                                remoteIndex -> remoteFocus
                                else -> null
                            },
                            onFocus = {
                                focused = Focused(row.channel, it)
                                focusPending = false
                                remoteIndex = index
                            },
                            onHover = { focused = Focused(row.channel, it) },
                            // Only channels with an archive scroll back past now; elsewhere Left goes to the groups.
                            earliest = if (row.channel.catchupDays > 0) {
                                floorHalfHour(maxOf(earliestMs, now - row.channel.catchupDays * DAY))
                            } else {
                                nowStart
                            },
                            onScroll = ::scrollTime,
                            onLeftEdge = { onOpenGroups?.invoke() },
                            onClick = { programme ->
                                when {
                                    programme == null || programme.isLiveAt(now) -> onPlayLive(row.channel)
                                    row.channel.archiveHas(programme, now) -> onPlayCatchup(row.channel, programme)
                                    programme.startEpochMs > now -> onToggleReminder(row.channel, programme)
                                    else -> Unit // past, and this channel has no catch-up
                                }
                            },
                            onLongClick = { programme -> onOpenMenu(row, programme) },
                            reminders = reminders,
                        )
                    }
                }
            }
            // The "now" line across all rows.
            if (now in viewStart until viewEnd) {
                Box(
                    Modifier
                        .offset(x = CHANNEL_WIDTH + dpPerMinute * ((now - viewStart) / MINUTE).toInt())
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(HalkoColors.Live),
                )
            }
        }
    }
    // On arrival, and when the current channel changes (back from the player): focus the channel being watched.
    LaunchedEffect(rows.isNotEmpty(), currentKey) { if (rows.isNotEmpty() && !groupsOpen) focusCurrent() }
    // Back to the grid after picking a group (also once that group's channels arrive), or after Back to now.
    // The request stands until a cell has focus, so it also covers channels that arrive a moment later.
    LaunchedEffect(focusTick) { if (focusTick > 0) focusPending = true }
    LaunchedEffect(focusPending, groupsOpen, rows.firstOrNull()?.channel) {
        if (focusPending && !groupsOpen && rows.isNotEmpty()) focusCurrent()
    }
    LaunchedEffect(backToNow) { if (backToNow > 0) focusCurrent() }
}

@Composable
private fun InfoPanel(focused: Focused?, now: Long, reminders: Set<String> = emptySet(), viewStart: Long = now) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .height(108.dp)
            .padding(start = 8.dp, end = TvSafeHorizontal, bottom = 8.dp),
    ) {
        val programme = focused?.programme
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                focused?.channel?.name.orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                color = colors.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(12.dp))
            Text(dayLabel(programme?.startEpochMs ?: viewStart, now), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        Text(
            programme?.title ?: if (focused != null) "No programme information" else "",
            style = MaterialTheme.typography.titleMedium,
            color = colors.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (programme != null) {
            val badges = listOfNotNull(
                programme.timeRange(),
                programme.episodeLabel,
                programme.category,
                when {
                    programme.isLiveAt(now) -> "Live"
                    focused.channel.archiveHas(programme, now) -> "Catch-up available"
                    else -> null
                },
            )
            val channel = focused.channel
            // What OK does here, so the guide's actions can be found without a manual.
            val hint = when {
                programme.isLiveAt(now) -> "OK to watch"
                channel.archiveHas(programme, now) -> "OK to watch from catch-up"
                programme.startEpochMs > now ->
                    if (tv.halko.app.ui.live.reminderKey(channel, programme.startEpochMs) in reminders) "OK to cancel the reminder" else "OK to set a reminder"
                else -> null
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (channel.archiveHas(programme, now)) {
                    CatchupMark(size = 12.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(badges.joinToString("  ·  "), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                // Every cell has a menu, so the hint is there even when OK does nothing.
                Spacer(Modifier.width(16.dp))
                Text(guideKeyHint(hint), style = MaterialTheme.typography.labelSmall, color = colors.primary)
            }
            programme.description?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        } else if (focused != null) {
            // A row with no programme information: OK watches the channel, and holding OK opens the channel's menu.
            Text(guideKeyHint("OK to watch"), style = MaterialTheme.typography.labelSmall, color = colors.primary)
        }
    }
}

@Composable
private fun TimeRuler(viewStart: Long, now: Long, dpPerMinute: Dp, groupTitle: String?, onOpenGroups: (() -> Unit)?) {
    val format = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    Box(Modifier.fillMaxWidth().height(30.dp), contentAlignment = Alignment.CenterStart) {
        if (groupTitle != null && onOpenGroups != null) {
            // The groups, folded away so the guide gets the width; Up from the first row reaches this too.
            TvSurface(
                onClick = onOpenGroups,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(13.dp)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    focusedContainerColor = MaterialTheme.colorScheme.onBackground,
                    focusedContentColor = MaterialTheme.colorScheme.background,
                ),
                modifier = Modifier.width(CHANNEL_WIDTH - 8.dp).height(26.dp),
            ) {
                Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Rounded.List, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(groupTitle, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            Text(
                tv.halko.app.ui.common.DateWords.date(java.time.Instant.ofEpochMilli(viewStart).atZone(java.time.ZoneId.systemDefault()).toLocalDate()),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        var t = viewStart
        while (t < viewStart + VISIBLE_MINUTES * MINUTE) {
            Text(
                format.format(Date(t)),
                style = MaterialTheme.typography.labelSmall,
                color = if (now in t until t + HALF_HOUR) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.offset(x = CHANNEL_WIDTH + dpPerMinute * ((t - viewStart) / MINUTE).toInt() + 6.dp),
            )
            t += HALF_HOUR
        }
    }
}

@Composable
private fun GuideRow(
    row: LiveChannelRow,
    showNumber: Boolean,
    viewStart: Long,
    viewEnd: Long,
    now: Long,
    dpPerMinute: Dp,
    focusRequester: FocusRequester?,
    earliest: Long,
    onFocus: (Programme?) -> Unit,
    /** A mouse is over the programme; it has no focus. */
    onHover: (Programme?) -> Unit,
    onScroll: (Long) -> Unit,
    onLeftEdge: () -> Unit,
    onClick: (Programme?) -> Unit,
    onLongClick: (Programme?) -> Unit,
    reminders: Set<String>,
) {
    val colors = MaterialTheme.colorScheme
    val visible = row.programmes.filter { it.endEpochMs > viewStart && it.startEpochMs < viewEnd }
    Row(Modifier.fillMaxWidth().height(ROW_HEIGHT).padding(vertical = 1.5.dp), verticalAlignment = Alignment.CenterVertically) {
        // Channel cell
        Row(
            Modifier.width(CHANNEL_WIDTH).fillMaxHeight().padding(end = 3.dp).background(colors.surface, CELL_SHAPE),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showNumber) {
                Text(
                    row.channel.number?.toString().orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.width(34.dp).padding(start = 6.dp),
                )
            }
            AsyncImage(
                model = row.channel.logo,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(width = 36.dp, height = 22.dp).padding(start = 2.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(row.channel.name, style = MaterialTheme.typography.labelMedium, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (row.channel.catchupDays > 0) CatchupMark(size = 12.dp, modifier = Modifier.padding(start = 4.dp))
            if (row.favourite) Icon(Icons.Rounded.Star, contentDescription = "Favourite", tint = colors.primary, modifier = Modifier.size(12.dp).padding(start = 2.dp))
            Spacer(Modifier.width(6.dp))
        }

        if (visible.isEmpty()) {
            ProgrammeCell(
                title = "No programme information",
                time = null,
                width = dpPerMinute * VISIBLE_MINUTES,
                live = true,
                past = false,
                catchup = false,
                modifier = (focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) {
                            if (viewStart > earliest) onScroll(-HALF_HOUR) else onLeftEdge()
                            true
                        } else {
                            false
                        }
                    },
                onFocus = { onFocus(null) },
                onHover = { onHover(null) },
                onClick = { onClick(null) },
                onLongClick = { onLongClick(null) },
            )
            return@Row
        }
        // Gap before the first programme when the guide has a hole.
        val leadingGap = (visible.first().startEpochMs - viewStart).coerceAtLeast(0) / MINUTE
        if (leadingGap > 0) Spacer(Modifier.width(dpPerMinute * leadingGap.toInt()))

        visible.forEachIndexed { i, p ->
            key(p.startEpochMs) {
                val start = maxOf(p.startEpochMs, viewStart)
                val end = minOf(p.endEpochMs, viewEnd)
                val isFirst = i == 0
                val isLast = i == visible.lastIndex
                val live = p.isLiveAt(now)
                val focusModifier = if (focusRequester != null && (live || (isFirst && visible.none { it.isLiveAt(now) }))) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                }
                ProgrammeCell(
                    title = p.title,
                    time = p.timeRange(),
                    startTime = p.startTime(),
                    width = (dpPerMinute * ((end - start) / MINUTE).toInt()).coerceAtLeast(6.dp),
                    live = live,
                    past = p.endEpochMs <= now,
                    catchup = row.channel.archiveHas(p, now),
                    modifier = focusModifier.onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when {
                            // At the right edge with more of this programme (or later ones) off-screen: scroll time.
                            event.key == Key.DirectionRight && isLast && p.endEpochMs > viewEnd -> { onScroll(HALF_HOUR); true }
                            event.key == Key.DirectionLeft && isFirst && p.startEpochMs < viewStart -> { onScroll(-HALF_HOUR); true }
                            // Further back on a channel with an archive (the cell starts exactly at the left edge).
                            event.key == Key.DirectionLeft && isFirst && viewStart > earliest -> { onScroll(-HALF_HOUR); true }
                            event.key == Key.DirectionLeft && isFirst -> { onLeftEdge(); true }
                            else -> false
                        }
                    },
                    onFocus = { onFocus(p) },
                    onHover = { onHover(p) },
                    onClick = { onClick(p) },
                    onLongClick = { onLongClick(p) },
                    reminder = tv.halko.app.ui.live.reminderKey(row.channel, p.startEpochMs) in reminders,
                )
            }
        }
    }
}

@Composable
private fun ProgrammeCell(
    title: String,
    time: String?,
    /** Shown instead of [time] when the cell is too narrow for both ends. */
    startTime: String? = null,
    width: Dp,
    live: Boolean,
    past: Boolean,
    catchup: Boolean,
    modifier: Modifier,
    onFocus: () -> Unit,
    onHover: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    reminder: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    TvSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(CELL_SHAPE),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = when {
                live -> colors.surfaceVariant
                past -> colors.background
                else -> colors.surface
            },
            contentColor = if (past && !catchup) colors.onSurfaceVariant else colors.onSurface,
            focusedContainerColor = colors.onBackground,
            focusedContentColor = colors.background,
        ),
        modifier = modifier
            .onMenuKey(onLongClick)
            .width(width)
            .fillMaxHeight()
            .padding(end = 3.dp)
            .onFocusChanged { if (it.isFocused) onFocus() }
            // The panel above describes the programme under a mouse too, so it can be read without a click.
            .onMouseMove(onMove = onHover),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (catchup) {
                CatchupMark(size = 12.dp, tint = androidx.tv.material3.LocalContentColor.current)
                Spacer(Modifier.width(4.dp))
            }
            if (reminder) {
                Icon(Icons.Rounded.NotificationsActive, contentDescription = "Reminder set", modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(4.dp))
            }
            Column {
                Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (time != null && width >= TWO_LINE_MIN) {
                    Text(
                        if (width >= TIME_RANGE_MIN + (if (catchup) 16.dp else 0.dp) + (if (reminder) 16.dp else 0.dp)) time else startTime ?: time,
                        style = MaterialTheme.typography.labelSmall,
                        color = androidx.tv.material3.LocalContentColor.current.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                    )
                }
            }
        }
    }
}

private fun floorHalfHour(ms: Long) = ms - ms % HALF_HOUR

/** Where the guide's window starts once the clock passes a half hour: it follows now unless the viewer scrolled away. */
internal fun followClock(viewStart: Long, oldNowStart: Long, newNowStart: Long): Long =
    if (viewStart == oldNowStart) newNowStart else viewStart
