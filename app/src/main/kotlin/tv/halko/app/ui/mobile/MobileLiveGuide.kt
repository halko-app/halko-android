// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlin.math.roundToInt
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme
import tv.halko.app.ui.live.LiveChannelRow
import tv.halko.app.ui.live.LiveUiState
import tv.halko.app.ui.live.reminderKey
import tv.halko.app.ui.theme.HalkoColors

private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 60 * MINUTE_MS

/** How wide the guide draws an hour: wide enough for a half-hour programme's title on a phone. */
private val HOUR_WIDTH = 240.dp
private val LOGO_WIDTH = 72.dp
private val ROW_HEIGHT = 64.dp

/** Pixels between an hour label and the line it names, and between a held label and the next. */
private const val LABEL_GAP = 6

/** A text style's line height, or its size with ordinary leading when the style doesn't set one. */
private fun lineOf(style: androidx.compose.ui.text.TextStyle): androidx.compose.ui.unit.TextUnit =
    if (style.lineHeight.isSpecified) style.lineHeight else (style.fontSize.value * 1.3f).sp

/** Where the timeline starts and ends: the loaded window, from a whole half hour to 12 hours after now. */
internal fun guideSpan(windowStartMs: Long, nowMs: Long): Pair<Long, Long> {
    val half = HOUR_MS / 2
    val start = (if (windowStartMs > 0) windowStartMs else nowMs) / half * half
    return start to nowMs + 12 * HOUR_MS
}

/**
 * The phone's programme guide: channel logos down the left, programmes along a timeline that every row and the hours share,
 * scrolled sideways with one swipe and opening at now. A tap on a programme opens [GuideProgrammeSheet]; holding a logo
 * toggles the favourite, as holding a row does in the list.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MobileLiveGuide(
    state: LiveUiState,
    onPlay: (Channel) -> Unit,
    onToggleFavourite: (Channel) -> Unit,
    onToggleReminder: (Channel, Programme) -> Unit,
) {
    // The clock moves on while the guide is open: the now line, what's on now and the past shading follow it each minute.
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(MINUTE_MS - value % MINUTE_MS)
            value = System.currentTimeMillis()
        }
    }
    val (start, end) = remember(state.windowStartMs, now / (5 * MINUTE_MS)) { guideSpan(state.windowStartMs, now) }
    val density = LocalDensity.current
    val pxPerMs = with(density) { HOUR_WIDTH.toPx() } / HOUR_MS
    val totalPx = (end - start) * pxPerMs
    var picked by remember { mutableStateOf<Pair<LiveChannelRow, Programme>?>(null) }
    // Two lines of text and their padding; rows grow past 64 dp when the system's text is large.
    val type = MaterialTheme.typography
    val rowHeight = maxOf(ROW_HEIGHT, with(density) { lineOf(type.bodyMedium).toDp() + lineOf(type.bodySmall).toDp() } + 16.dp)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewportPx = with(density) { (maxWidth - LOGO_WIDTH).toPx() }
        val maxOffset = (totalPx - viewportPx).coerceAtLeast(0f)
        // One offset for the whole timeline, read only while placing, so scrolling moves everything without recomposing.
        // It opens with now a little in from the left, so what is on now and what comes next both show. It is kept as the
        // time at the left edge, so a reload that moves the window's start, or turning the phone, keeps the same programmes
        // in view.
        val lead = with(density) { 48.dp.toPx() }
        var leftMs by remember { mutableLongStateOf(now - (lead / pxPerMs).toLong()) }
        val offsetAt = { left: Long -> ((left - start) * pxPerMs).coerceIn(0f, maxOffset) }
        val offset = { offsetAt(leftMs) }
        val scroll = rememberScrollableState { delta ->
            val before = offsetAt(leftMs)
            val after = (before - delta).coerceIn(0f, maxOffset)
            leftMs = start + (after / pxPerMs).toLong()
            before - after
        }
        Column(Modifier.fillMaxSize().scrollable(scroll, Orientation.Horizontal)) {
            GuideHours(start, end, pxPerMs, offset)
            HorizontalDivider()
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = tv.halko.app.ui.common.LocalBottomBarInset.current),
            ) {
                items(state.rows, key = { "${it.channel.playlist.value}/${it.channel.id}" }) { row ->
                    Row(Modifier.fillMaxWidth().height(rowHeight)) {
                        GuideLogo(row, state.settings.showChannelNumbers, onPlay, onToggleFavourite)
                        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                            if (row.programmes.isEmpty()) {
                                Text(
                                    "No programme information",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp),
                                )
                            }
                            row.programmes.filter { it.endEpochMs > start && it.startEpochMs < end }.forEach { p ->
                                GuideBlock(p, live = p.isLiveAt(now), past = p.endEpochMs <= now, reminded = reminderKey(row.channel, p.startEpochMs) in state.reminders,
                                    xPx = (p.startEpochMs.coerceAtLeast(start) - start) * pxPerMs,
                                    widthPx = (p.endEpochMs.coerceAtMost(end) - p.startEpochMs.coerceAtLeast(start)) * pxPerMs,
                                    offset = offset,
                                ) { picked = row to p }
                            }
                            // The current time, across every row.
                            Box(
                                Modifier
                                    .offset { IntOffset(((now - start) * pxPerMs - offset()).roundToInt(), 0) }
                                    .width(2.dp).fillMaxHeight()
                                    .background(HalkoColors.Live),
                            )
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
    picked?.let { (row, p) ->
        GuideProgrammeSheet(
            row, p, now,
            reminded = reminderKey(row.channel, p.startEpochMs) in state.reminders,
            onPlay = { picked = null; onPlay(row.channel) },
            onToggleReminder = { onToggleReminder(row.channel, p) },
            onDismiss = { picked = null },
        )
    }
}

/** The hours along the top, every half hour, moving with the timeline. */
@Composable
private fun GuideHours(start: Long, end: Long, pxPerMs: Float, offset: () -> Float) {
    val format = android.text.format.DateFormat.getTimeFormat(LocalContext.current)
    val style = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // A label needs room before the next one: with large text, label every hour instead of every half hour.
    val step = remember(style, density, pxPerMs) {
        val sample = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 12); set(java.util.Calendar.MINUTE, 30) }.time
        val widest = measurer.measure(format.format(sample), style).size.width
        if (widest + with(density) { 16.dp.toPx() } > HOUR_MS / 2 * pxPerMs) HOUR_MS else HOUR_MS / 2
    }
    Row(Modifier.fillMaxWidth().height(maxOf(32.dp, with(density) { style.lineHeight.toDp() } + 8.dp))) {
        Spacer(Modifier.width(LOGO_WIDTH))
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            var t = start
            while (t < end) {
                val at = t
                Text(
                    format.format(java.util.Date(at)),
                    style = style,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // A label scrolled past the left edge stays whole at the edge, as the programme titles do, and goes
                    // once the next one comes too close: the edge never shows half a time ("30 AM").
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .layout { measurable, constraints ->
                            val label = measurable.measure(constraints)
                            val apart = 8.dp.roundToPx()
                            layout(label.width, label.height) {
                                val x = ((at - start) * pxPerMs - offset()).roundToInt() + LABEL_GAP
                                val next = x + (step * pxPerMs).roundToInt()
                                when {
                                    x >= LABEL_GAP -> label.place(x, 0)
                                    next >= LABEL_GAP + label.width + apart -> label.place(LABEL_GAP, 0)
                                }
                            }
                        },
                )
                t += step
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GuideLogo(row: LiveChannelRow, showNumber: Boolean, onPlay: (Channel) -> Unit, onToggleFavourite: (Channel) -> Unit) {
    val name = row.channel.name
    Box(
        Modifier
            .width(LOGO_WIDTH).fillMaxHeight()
            .combinedClickable(
                // A tap watches the channel, as in the list: the only way in for a channel with no guide.
                onClickLabel = "Watch",
                onClick = { onPlay(row.channel) },
                onLongClickLabel = if (row.favourite) "Remove from favourites" else "Add to favourites",
                onLongClick = { onToggleFavourite(row.channel) },
            )
            .semantics { contentDescription = listOfNotNull(row.channel.number?.toString()?.takeIf { showNumber }, name, "favourite".takeIf { row.favourite }).joinToString(", ") }
            .padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            // A dark tile in every theme, so white logos show on a light theme as coloured ones do.
            Modifier.fillMaxSize().background(tv.halko.app.ui.theme.HalkoColors.LogoTile, RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (row.channel.logo != null) {
                AsyncImage(model = row.channel.logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.padding(4.dp))
            } else {
                Text(name, style = MaterialTheme.typography.labelSmall, color = androidx.compose.ui.graphics.Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(2.dp))
            }
        }
        // On a small circle of the page's colour, so the star reads against the dark logo tile in every theme.
        if (row.favourite) Icon(Icons.Rounded.Star, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.TopEnd).background(MaterialTheme.colorScheme.surface, androidx.compose.foundation.shape.CircleShape).padding(1.dp).size(14.dp))
    }
}

@Composable
private fun GuideBlock(
    p: Programme,
    live: Boolean,
    past: Boolean,
    reminded: Boolean,
    xPx: Float,
    widthPx: Float,
    offset: () -> Float,
    onClick: () -> Unit,
) {
    val density = LocalDensity.current
    val colours = MaterialTheme.colorScheme
    val context = LocalContext.current
    // What a screen reader says: the whole title and its times, even when the block shows only part of it.
    val spoken = remember(p, live, reminded) {
        val format = android.text.format.DateFormat.getTimeFormat(context)
        listOfNotNull(
            p.title,
            p.episodeLabel,
            "${format.format(java.util.Date(p.startEpochMs))} to ${format.format(java.util.Date(p.endEpochMs))}",
            "on now".takeIf { live },
            "reminder set".takeIf { reminded },
        ).joinToString(", ")
    }
    Box(
        Modifier
            .offset { IntOffset((xPx - offset()).roundToInt(), 0) }
            .width(with(density) { widthPx.toDp() })
            .fillMaxHeight()
            .padding(2.dp)
            // The TV guide's tones: on now a step lighter, still to come the surface, over and done the page itself.
            .background(
                when {
                    live -> colours.surfaceVariant
                    past -> colours.background
                    else -> colours.surface
                },
                RoundedCornerShape(6.dp),
            )
            .clickable(onClickLabel = "Show details", onClick = onClick)
            .semantics { contentDescription = spoken }
            .clipToBounds()
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        // A programme that began before the left edge keeps its title in view: the words move to the edge and narrow to
        // what is left of the block, so a long title loses its end ("…"), never its start.
        Column(
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxHeight().clearAndSetSemantics {}.layout { measurable, constraints ->
                val shift = (offset() - xPx).coerceIn(0f, constraints.maxWidth.toFloat()).roundToInt()
                val room = constraints.maxWidth - shift
                val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = room))
                // Too narrow to read: leave the sliver plain rather than show a lone "…".
                layout(constraints.maxWidth, placeable.height) { if (room >= 32.dp.roundToPx()) placeable.place(shift, 0) }
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (reminded) {
                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    p.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (past) colours.onSurfaceVariant else colours.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            p.episodeLabel?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A programme's details, with Watch when it is on now and Set a reminder when it is still to come (the TV's words). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GuideProgrammeSheet(
    row: LiveChannelRow,
    p: Programme,
    now: Long,
    reminded: Boolean,
    onPlay: () -> Unit,
    onToggleReminder: () -> Unit,
    onDismiss: () -> Unit,
) {
    val format = android.text.format.DateFormat.getTimeFormat(LocalContext.current)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(p.title, style = MaterialTheme.typography.titleLarge)
            Text(
                listOfNotNull(
                    "${format.format(java.util.Date(p.startEpochMs))} to ${format.format(java.util.Date(p.endEpochMs))}",
                    row.channel.name,
                    p.episodeLabel,
                    p.category,
                    "Live".takeIf { p.isLiveAt(now) },
                ).joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            p.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Spacer(Modifier.height(8.dp))
            when {
                p.isLiveAt(now) -> Button(onClick = onPlay) { Text("Watch ${row.channel.name}") }
                p.startEpochMs > now -> OutlinedButton(onClick = onToggleReminder) { Text(if (reminded) "Cancel the reminder" else "Set a reminder") }
                else -> Text("This has ended.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
