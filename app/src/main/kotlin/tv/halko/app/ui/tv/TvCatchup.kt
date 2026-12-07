// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme
import tv.halko.app.player.formatTime
import tv.halko.app.ui.live.ReplayPosition
import tv.halko.app.ui.live.timeRange
import tv.halko.app.ui.theme.HalkoColors
import tv.halko.app.ui.theme.ListItem

/**
 * The one catch-up symbol (a clock turning back), used wherever a channel or programme can be watched from the
 * provider's archive: guide, channel lists, the in-player browser and the player itself.
 */
@Composable
fun CatchupMark(modifier: Modifier = Modifier, size: Dp = 16.dp, tint: Color = HalkoColors.Primary) {
    Icon(Icons.Rounded.History, contentDescription = "Catch-up", tint = tint, modifier = modifier.size(size))
}

/** The mark with the archive length ("7 days"), for channel rows and details. */
@Composable
fun CatchupLabel(days: Int, modifier: Modifier = Modifier, color: Color = HalkoColors.Primary) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        CatchupMark(size = 12.dp, tint = color)
        Spacer(Modifier.width(4.dp))
        Text(if (days == 1) "1 day" else "$days days", style = MaterialTheme.typography.labelSmall, color = color)
    }
}

/** Progress through a catch-up programme with its times; the thumb is where a gathered skip will land. */
@Composable
fun ReplayBar(replay: ReplayPosition, modifier: Modifier = Modifier, hint: String? = null) {
    val fraction = if (replay.durationMs > 0) (replay.positionMs.toFloat() / replay.durationMs).coerceIn(0f, 1f) else 0f
    Column(modifier) {
        Box(Modifier.fillMaxWidth().height(6.dp).background(Color.White.copy(alpha = 0.25f), RoundedCornerShape(3.dp))) {
            Box(Modifier.fillMaxWidth(fraction).height(6.dp).background(HalkoColors.Primary, RoundedCornerShape(3.dp)))
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                formatTime(replay.positionMs) + if (replay.seeking) "  ·  seeking" else "",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
            )
            Spacer(Modifier.weight(1f))
            hint?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f)) }
            Spacer(Modifier.width(12.dp))
            Text("-" + formatTime((replay.durationMs - replay.positionMs).coerceAtLeast(0)), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.75f))
        }
    }
}

/**
 * The playing channel's archive: past programmes by day, newest first. OK plays one from its start; playback
 * carries on behind until then.
 */
@Composable
fun LiveCatchupPanel(
    channel: Channel,
    programmes: List<Programme>?,
    playing: Programme?,
    onPick: (Programme) -> Unit,
    modifier: Modifier = Modifier,
) {
    val first = remember { FocusRequester() }
    Column(
        modifier
            .width(460.dp)
            .fillMaxHeight()
            .background(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f), Color.Black.copy(alpha = 0.95f))))
            .padding(start = 32.dp, end = TvSafeHorizontal, top = 24.dp, bottom = 24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CatchupMark(size = 20.dp)
            Spacer(Modifier.width(8.dp))
            Text("Catch-up", style = MaterialTheme.typography.titleMedium, color = Color.White)
        }
        Text(channel.name, style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))
        when {
            programmes == null -> Text("Loading…", color = Color.White.copy(alpha = 0.7f))
            programmes.isEmpty() -> Text(
                "Nothing to watch back yet. The guide has no earlier programmes for this channel inside its archive.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.7f),
            )
            else -> {
                val rows = remember(programmes) { catchupRows(programmes) }
                val days = rows.groupBy { dayLabel(it.startEpochMs) }
                val target = rows.indexOfFirst { it.startEpochMs == playing?.startEpochMs }.coerceAtLeast(0)
                val state = rememberLazyListState()
                LazyColumn(state = state) {
                    days.forEach { (day, list) ->
                        item(key = "day:$day") {
                            Text(day, style = MaterialTheme.typography.labelLarge, color = HalkoColors.Primary, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp, start = 8.dp))
                        }
                        items(list, key = { it.startEpochMs }) { p ->
                            val isTarget = rows.indexOf(p) == target
                            ListItem(
                                selected = p.startEpochMs == playing?.startEpochMs,
                                onClick = { onPick(p) },
                                leadingContent = {
                                    Text(TIME.format(Date(p.startEpochMs)), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(72.dp))
                                },
                                headlineContent = { Text(p.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = {
                                    Text(
                                        listOfNotNull(p.timeRange(), p.episodeLabel, if (p.endEpochMs > System.currentTimeMillis()) "On now" else null).joinToString("  ·  "),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = if (isTarget) Modifier.focusRequester(first) else Modifier,
                            )
                        }
                    }
                }
                LaunchedEffect(rows) {
                    // Bring the starting row on screen (day headers sit between rows) before focusing it.
                    val index = days.entries.takeWhile { (_, list) -> rows[target] !in list }.sumOf { it.value.size + 1 } +
                        1 + (days.entries.first { rows[target] in it.value }.value.indexOf(rows[target]))
                    runCatching { state.scrollToItem((index - 2).coerceAtLeast(0)) }
                    runCatching { first.requestFocus() }
                }
            }
        }
    }
}

private val TIME = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)

/**
 * The archive's rows, one for each start time. A channel can't show two programmes at once, so a second one at the
 * same time is a repeat (a playlist that lists two guides for one channel, or a guide that lists a programme twice).
 */
internal fun catchupRows(programmes: List<Programme>): List<Programme> = programmes.distinctBy { it.startEpochMs }

/** "Today", "Yesterday", or the weekday and date. */
internal fun dayLabel(epochMs: Long, now: Long = System.currentTimeMillis()): String {
    val day = Calendar.getInstance().apply { timeInMillis = epochMs }
    val today = Calendar.getInstance().apply { timeInMillis = now }
    fun sameDay(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    if (sameDay(day, today)) return "Today"
    today.add(Calendar.DAY_OF_YEAR, -1)
    if (sameDay(day, today)) return "Yesterday"
    return SimpleDateFormat("EEEE d MMM", Locale.getDefault()).format(Date(epochMs))
}
