// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import tv.halko.app.ui.theme.ListItem
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.halko.app.player.trackChoices
import tv.halko.app.ui.live.LiveChannelRow
import tv.halko.app.ui.live.LiveSettingsViewModel
import java.text.DateFormat
import java.util.Date

/** In-player channel list: the current group with what's on now. */
@Composable
fun LiveChannelListPanel(rows: List<LiveChannelRow>, currentIndex: Int, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 3).coerceAtLeast(0))
    val current = remember { FocusRequester() }
    PlayerSidePanel("Channels", modifier, width = 440.dp) {
        LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = TvFocusRoom)) {
            itemsIndexed(rows, key = { _, r -> "${r.channel.playlist.value}/${r.channel.id}" }) { i, row ->
                ListItem(
                    selected = i == currentIndex,
                    onClick = { onPick(i) },
                    headlineContent = {
                        Text(
                            listOfNotNull(row.channel.number?.toString(), row.channel.name).joinToString("  "),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    supportingContent = { Text(row.now?.title ?: "No programme information", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = if (i == currentIndex) Modifier.focusRequester(current) else Modifier,
                )
            }
        }
    }
    LaunchedEffect(rows.size) { if (rows.isNotEmpty()) runCatching { current.requestFocus() } }
}

enum class OptionPage { MENU, AUDIO, SUBTITLES, ASPECT, SLEEP, GUIDE_TIME, DECODER, INFO }

/** Player options (Info / Menu): tracks, aspect ratio, sleep timer, stream information. */
@Composable
fun LiveOptionsPanel(
    /** Null while nothing plays: there are no tracks to choose then. */
    player: Player?,
    streamInfo: () -> List<Pair<String, String>>,
    aspectMode: Int,
    onAspect: (Int) -> Unit,
    sleepAt: Long?,
    onSleep: (Int?) -> Unit,
    onRestart: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    initialPage: OptionPage = OptionPage.MENU,
    guideShift: Int = 0,
    onGuideShift: (Int) -> Unit = {},
    softwareDecoder: Boolean = false,
    onSoftwareDecoder: (Boolean) -> Unit = {},
) {
    var page by remember { mutableStateOf(initialPage) }
    val first = remember { FocusRequester() }
    PlayerSidePanel(
        when (page) {
            OptionPage.MENU -> "Options"
            OptionPage.AUDIO -> "Audio"
            OptionPage.SUBTITLES -> "Subtitles"
            OptionPage.ASPECT -> "Aspect ratio"
            OptionPage.SLEEP -> "Sleep timer"
            OptionPage.GUIDE_TIME -> "EPG time shift"
            OptionPage.DECODER -> "Decoder"
            OptionPage.INFO -> "Stream information"
        },
        modifier,
    ) {
        val entries: List<Triple<String, Boolean, () -> Unit>> = when (page) {
            OptionPage.MENU -> listOf(
                Triple("Restart stream", false) { onRestart(); onClose() },
                Triple("Audio", false) { page = OptionPage.AUDIO },
                Triple("Subtitles", false) { page = OptionPage.SUBTITLES },
                Triple("Aspect ratio · ${LiveSettingsViewModel.ASPECT_LABELS[aspectMode.coerceIn(0, 2)]}", false) { page = OptionPage.ASPECT },
                Triple("Sleep timer · ${sleepAt?.let { "until " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) } ?: "Off"}", false) { page = OptionPage.SLEEP },
                Triple("Stream information", false) { page = OptionPage.INFO },
            )
            OptionPage.AUDIO -> player?.let { trackChoices(it.currentTracks, C.TRACK_TYPE_AUDIO, allowOff = false) }.orEmpty().map { c ->
                Triple(c.label, c.selected) { player?.let(c.select); onClose() }
            }
            OptionPage.SUBTITLES -> player?.let { trackChoices(it.currentTracks, C.TRACK_TYPE_TEXT, allowOff = true) }.orEmpty().map { c ->
                Triple(c.label, c.selected) { player?.let(c.select); onClose() }
            }
            OptionPage.ASPECT -> LiveSettingsViewModel.ASPECT_LABELS.mapIndexed { i, label ->
                Triple(label, i == aspectMode) { onAspect(i); onClose() }
            }
            OptionPage.SLEEP -> listOf<Int?>(null, 15, 30, 60, 90, 120).map { minutes ->
                Triple(minutes?.let { "$it minutes" } ?: "Off", minutes == null && sleepAt == null) { onSleep(minutes); onClose() }
            }
            OptionPage.GUIDE_TIME -> LiveSettingsViewModel.SHIFT_HOURS.map { hours ->
                Triple(LiveSettingsViewModel.shiftLabel(hours), hours == guideShift) { onGuideShift(hours); onClose() }
            }
            OptionPage.DECODER -> LiveSettingsViewModel.DECODER_LABELS.mapIndexed { i, label ->
                Triple(label, (i == 1) == softwareDecoder) { onSoftwareDecoder(i == 1); onClose() }
            }
            OptionPage.INFO -> emptyList()
        }
        if (page == OptionPage.INFO) {
            var info by remember { mutableStateOf(streamInfo()) }
            LaunchedEffect(Unit) {
                while (true) {
                    kotlinx.coroutines.delay(1_000)
                    info = streamInfo()
                }
            }
            info.forEachIndexed { i, (label, value) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.width(130.dp))
                    Text(value, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                }
            }
            Spacer(Modifier.height(12.dp))
            ListItem(selected = false, onClick = { page = OptionPage.MENU }, headlineContent = { Text("Back") }, modifier = Modifier.focusRequester(first))
        } else {
            if (entries.isEmpty()) Text("Nothing to choose from.", color = Color.White.copy(alpha = 0.7f))
            // Start on the current choice so OK/Back behaves predictably; fall back to the first row.
            val start = entries.indexOfFirst { it.second }.coerceAtLeast(0)
            // Scrolled to the current choice: one further down a long list couldn't take the focus.
            val state = androidx.compose.runtime.key(page) { rememberLazyListState(initialFirstVisibleItemIndex = (start - 3).coerceAtLeast(0)) }
            LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = TvFocusRoom)) {
                itemsIndexed(entries) { i, (label, chosen, action) ->
                    ListItem(
                        selected = chosen,
                        onClick = action,
                        headlineContent = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingContent = if (chosen) {
                            { Icon(Icons.Rounded.Check, contentDescription = "Selected") }
                        } else {
                            null
                        },
                        modifier = if (i == start) Modifier.focusRequester(first) else Modifier,
                    )
                }
            }
        }
    }
    LaunchedEffect(page) { runCatching { first.requestFocus() } }
}

