// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationAdd
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme
import tv.halko.app.ui.live.LiveChannelRow
import tv.halko.app.ui.live.LiveMenuAction
import tv.halko.app.ui.live.THIS_CHANNEL_HEADING
import tv.halko.app.ui.live.channelMenuChoices
import tv.halko.app.ui.live.channelMenuFacts
import tv.halko.app.ui.live.liveMenuFocus
import tv.halko.app.ui.live.programmeChannelChoices
import tv.halko.app.ui.live.programmeMenuChoices
import tv.halko.app.ui.live.programmeMenuFacts
import tv.halko.app.ui.live.reminderKey
import tv.halko.app.ui.live.timeRange
import tv.halko.app.ui.theme.ListItem

/** What a live TV menu is open for: a channel (in the list, or a guide row with no programmes) or a guide programme. */
internal sealed interface LiveMenuTarget {
    val row: LiveChannelRow

    data class ChannelMenu(override val row: LiveChannelRow, val inGuide: Boolean) : LiveMenuTarget

    data class ProgrammeMenu(override val row: LiveChannelRow, val programme: Programme) : LiveMenuTarget
}

/**
 * The hold-OK menu on a live channel or a guide programme (the remote's Menu key opens it too). Entries come from
 * [channelMenuChoices] and [programmeMenuChoices]; a programme's menu ends with its channel's entries
 * ([programmeChannelChoices]) under their own heading. Details shows a programme's whole description, and Back returns.
 * Choosing an entry closes the menu first, so only one action runs.
 */
@Composable
internal fun TvLiveMenu(
    target: LiveMenuTarget,
    now: Long,
    reminders: Set<String>,
    onDismiss: () -> Unit,
    onPlay: (Channel) -> Unit,
    onPlayFromStart: (Channel, Programme) -> Unit,
    onToggleFavourite: (Channel) -> Unit,
    onToggleReminder: (Channel, Programme) -> Unit,
    onOpenGuide: (Channel) -> Unit,
    onHide: (Channel) -> Unit,
    onChannelGroups: () -> Unit = {},
    onManageChannels: () -> Unit = {},
) {
    val row = target.row
    val channel = row.channel
    val programme = (target as? LiveMenuTarget.ProgrammeMenu)?.programme
    var confirmHide by remember(target) { mutableStateOf(false) }
    var showingDetails by remember(target) { mutableStateOf(false) }
    var backFromDetails by remember(target) { mutableStateOf(false) }
    val programmeFacts = programme?.let {
        programmeMenuFacts(
            channel,
            it,
            now,
            reminder = reminderKey(channel, it.startEpochMs) in reminders,
            channelFavourite = row.favourite,
        ).copy(confirmHide = confirmHide)
    }
    val choices = when (target) {
        is LiveMenuTarget.ChannelMenu ->
            channelMenuChoices(channelMenuFacts(channel, row.now, row.favourite, target.inGuide).copy(confirmHide = confirmHide))
        is LiveMenuTarget.ProgrammeMenu -> programmeFacts?.let(::programmeMenuChoices).orEmpty()
    }
    // A programme's menu ends with its channel's entries, under their own heading.
    val channelChoices = programmeFacts?.let(::programmeChannelChoices).orEmpty()
    val listChoices = tv.halko.app.ui.live.channelListChoices()

    fun run(action: LiveMenuAction) {
        if (action == LiveMenuAction.HIDE && !confirmHide) {
            confirmHide = true
            return
        }
        if (action == LiveMenuAction.DETAILS) {
            showingDetails = true
            return
        }
        onDismiss()
        when (action) {
            LiveMenuAction.FAVOURITE -> onToggleFavourite(channel)
            LiveMenuAction.WATCH -> onPlay(channel)
            LiveMenuAction.WATCH_FROM_START -> (programme ?: row.now)?.let { onPlayFromStart(channel, it) }
            LiveMenuAction.OPEN_GUIDE -> onOpenGuide(channel)
            LiveMenuAction.HIDE -> onHide(channel)
            LiveMenuAction.REMIND -> programme?.let { onToggleReminder(channel, it) }
            LiveMenuAction.DETAILS -> Unit
            LiveMenuAction.CHANNEL_GROUPS -> onChannelGroups()
            LiveMenuAction.MANAGE_CHANNELS -> onManageChannels()
        }
    }

    val actions = (choices + channelChoices + listChoices).map { it.action }
    // The entry that has (or last had) the focus. When the clock takes that entry away, the focus goes to the top.
    var focused by remember(target) { mutableStateOf<LiveMenuAction?>(null) }
    val focusGone = focused != null && focused !in actions
    val focusOn = liveMenuFocus(actions, backFromDetails)
    val entryFocus = remember(target) { FocusRequester() }
    val details = remember(target) { FocusRequester() }
    // Keyed by action, so the focus stays on its entry when the clock adds or removes the ones above it.
    @Composable
    fun Entry(choice: tv.halko.app.ui.live.LiveMenuChoice) = key(choice.action) {
        ListItem(
            selected = false,
            onClick = { run(choice.action) },
            leadingContent = { Icon(liveMenuIcon(choice.action, target, row, programme, reminders), contentDescription = null, modifier = Modifier.size(22.dp)) },
            headlineContent = { Text(choice.label) },
            modifier = Modifier
                .onFocusChanged {
                    if (it.hasFocus) {
                        focused = choice.action
                    } else if (choice.action == LiveMenuAction.HIDE) {
                        // Leaving "Press again to hide" puts it back: a later single press never hides.
                        confirmHide = false
                    }
                }
                .then(if (choice.action == focusOn) Modifier.focusRequester(entryFocus) else Modifier),
        )
    }

    TvMenuDialog(
        target = target,
        heading = programme?.title ?: channel.name,
        subheading = programme?.let { listOf(channel.name, dayLabel(it.startEpochMs, now), it.timeRange()).joinToString(" · ") },
        onDismiss = {
            if (showingDetails) {
                showingDetails = false
                backFromDetails = true
            } else {
                onDismiss()
            }
        },
    ) {
        if (showingDetails && programme != null) {
            ProgrammeDetails(programme, Modifier.focusRequester(details))
        } else {
            choices.forEach { choice -> Entry(choice) }
            if (channelChoices.isNotEmpty()) {
                if (choices.isNotEmpty()) androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text(
                    THIS_CHANNEL_HEADING,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, bottom = 2.dp),
                )
                channelChoices.forEach { choice -> Entry(choice) }
            }
            androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text(
                tv.halko.app.ui.live.CHANNEL_LISTS_HEADING,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, bottom = 2.dp),
            )
            listChoices.forEach { choice -> Entry(choice) }
        }
    }
    // On opening, focus the first entry; in and out of Details, focus the description, then Details again. When the
    // clock removes the focused entry, focus the first again.
    LaunchedEffect(target, showingDetails, focusGone) {
        if (showingDetails) focusSoon(details) else if (focusOn != null) focusSoon(entryFocus)
        if (!showingDetails) backFromDetails = false
    }
}

/** A programme's episode, category and whole description; Up and Down scroll a long one. */
@Composable
private fun ProgrammeDetails(programme: Programme, modifier: Modifier) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { 80.dp.toPx() }
    val colors = MaterialTheme.colorScheme
    listOfNotNull(programme.episodeLabel, programme.category).takeIf { it.isNotEmpty() }?.let {
        Text(
            it.joinToString("  ·  "),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, bottom = 6.dp),
        )
    }
    Box(
        modifier
            .heightIn(max = 300.dp)
            .onPreviewKeyEvent { e ->
                val by = when (e.key) {
                    Key.DirectionDown -> step
                    Key.DirectionUp -> -step
                    else -> return@onPreviewKeyEvent false
                }
                if (e.type == KeyEventType.KeyDown) scope.launch { scroll.animateScrollBy(by) }
                true
            }
            .focusable()
            .verticalScroll(scroll),
    ) {
        Text(
            programme.description.orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurface,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}

private fun liveMenuIcon(
    action: LiveMenuAction,
    target: LiveMenuTarget,
    row: LiveChannelRow,
    programme: Programme?,
    reminders: Set<String>,
): ImageVector = when (action) {
    LiveMenuAction.FAVOURITE -> if (row.favourite) Icons.Rounded.Star else Icons.Rounded.StarBorder
    LiveMenuAction.WATCH -> Icons.Rounded.PlayArrow
    LiveMenuAction.WATCH_FROM_START -> Icons.Rounded.Replay
    LiveMenuAction.OPEN_GUIDE -> Icons.Rounded.GridView
    LiveMenuAction.HIDE -> Icons.Rounded.VisibilityOff
    LiveMenuAction.REMIND ->
        if (programme != null && target is LiveMenuTarget.ProgrammeMenu && reminderKey(row.channel, programme.startEpochMs) in reminders) {
            Icons.Rounded.NotificationsOff
        } else {
            Icons.Rounded.NotificationAdd
        }
    LiveMenuAction.DETAILS -> Icons.Rounded.Info
    LiveMenuAction.CHANNEL_GROUPS -> Icons.Rounded.Folder
    LiveMenuAction.MANAGE_CHANNELS -> Icons.Rounded.Edit
}
