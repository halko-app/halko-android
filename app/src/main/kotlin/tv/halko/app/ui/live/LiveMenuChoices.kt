// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme

/** What a live channel's or a guide programme's menu can do. The screen showing the menu carries each one out. */
enum class LiveMenuAction { FAVOURITE, WATCH, WATCH_FROM_START, OPEN_GUIDE, HIDE, REMIND, DETAILS, CHANNEL_GROUPS, MANAGE_CHANNELS }

data class LiveMenuChoice(val action: LiveMenuAction, val label: String)

/**
 * What a channel's menu knows. [canStartOver]: the channel keeps an archive and has a programme on now, so it can be
 * watched from that programme's start. [inGuide]: the menu is open in the guide, which needs no "Open the guide here".
 * [confirmHide]: Hide channel was pressed once and waits for the second press.
 */
data class ChannelMenuFacts(
    val favourite: Boolean,
    val canStartOver: Boolean,
    val inGuide: Boolean,
    val confirmHide: Boolean = false,
)

/** A channel's facts from its row: [onNow] is the programme on now, if the guide has one. */
fun channelMenuFacts(channel: Channel, onNow: Programme?, favourite: Boolean, inGuide: Boolean): ChannelMenuFacts =
    ChannelMenuFacts(favourite = favourite, canStartOver = channel.catchupDays > 0 && onNow != null, inGuide = inGuide)

/**
 * A channel's menu. The favourite comes first and takes the focus, so holding OK and then pressing OK still adds or
 * removes it. Hiding asks for a second press in the same place.
 */
fun channelMenuChoices(f: ChannelMenuFacts): List<LiveMenuChoice> = listOfNotNull(
    LiveMenuChoice(LiveMenuAction.FAVOURITE, if (f.favourite) "Remove from favourites" else "Add to favourites"),
    LiveMenuChoice(LiveMenuAction.WATCH_FROM_START, WATCH_FROM_START).takeIf { f.canStartOver },
    LiveMenuChoice(LiveMenuAction.OPEN_GUIDE, "Open the guide here").takeIf { !f.inGuide },
    LiveMenuChoice(LiveMenuAction.HIDE, if (f.confirmHide) "Press again to hide" else "Hide channel"),
)

/**
 * What a guide programme's menu knows. [live]: on now. [fromStart]: it can be watched from its start, from the
 * channel's archive (finished and inside the archive's window, or on now on a channel that keeps one). [upcoming]:
 * not started yet, so a reminder can be set.
 */
data class ProgrammeMenuFacts(
    val live: Boolean,
    val fromStart: Boolean,
    val upcoming: Boolean,
    val reminder: Boolean,
    val hasDescription: Boolean,
    val channelFavourite: Boolean,
    val confirmHide: Boolean = false,
)

fun programmeMenuFacts(channel: Channel, programme: Programme, now: Long, reminder: Boolean, channelFavourite: Boolean): ProgrammeMenuFacts {
    val live = programme.isLiveAt(now)
    return ProgrammeMenuFacts(
        live = live,
        fromStart = (live && channel.catchupDays > 0) || channel.archiveHas(programme, now),
        upcoming = programme.startEpochMs > now,
        reminder = reminder,
        hasDescription = !programme.description.isNullOrBlank(),
        channelFavourite = channelFavourite,
    )
}

/** A guide programme's own entries: watch, then the reminder and the full description. */
fun programmeMenuChoices(f: ProgrammeMenuFacts): List<LiveMenuChoice> = listOfNotNull(
    LiveMenuChoice(LiveMenuAction.WATCH, "Watch").takeIf { f.live },
    LiveMenuChoice(LiveMenuAction.WATCH_FROM_START, WATCH_FROM_START).takeIf { f.fromStart },
    LiveMenuChoice(LiveMenuAction.REMIND, if (f.reminder) "Cancel reminder" else "Remind me").takeIf { f.upcoming },
    LiveMenuChoice(LiveMenuAction.DETAILS, "Details").takeIf { f.hasDescription },
)

/**
 * The section under a programme's entries, headed [THIS_CHANNEL_HEADING]: the channel's favourite, then Hide channel,
 * which asks for a second press as in the channel's own menu. The guide's channel names take no focus, so this is
 * how a guide row with programmes reaches its channel.
 */
fun programmeChannelChoices(f: ProgrammeMenuFacts): List<LiveMenuChoice> = channelMenuChoices(
    ChannelMenuFacts(favourite = f.channelFavourite, canStartOver = false, inGuide = true, confirmHide = f.confirmHide),
)

/** The heading over a programme menu's channel entries. */
const val THIS_CHANNEL_HEADING = "This channel"

/**
 * The last section of every channel and programme menu: the pages that arrange channels, one press from the guide
 * rather than deep in Settings.
 */
fun channelListChoices(): List<LiveMenuChoice> = listOf(
    LiveMenuChoice(LiveMenuAction.CHANNEL_GROUPS, "Channel groups"),
    LiveMenuChoice(LiveMenuAction.MANAGE_CHANNELS, "Manage channels"),
)

/** The heading over [channelListChoices]. */
const val CHANNEL_LISTS_HEADING = "All channels"

/**
 * Which entry of a live menu takes the focus: Details again on the way back from its description, else the first.
 * Entries are keyed by action, so the focus stays on its entry when the clock adds or removes others.
 */
fun liveMenuFocus(actions: List<LiveMenuAction>, backFromDetails: Boolean): LiveMenuAction? =
    LiveMenuAction.DETAILS.takeIf { backFromDetails && it in actions } ?: actions.firstOrNull()

/** The guide's key hint: what OK does on the focused cell, if anything, and that holding OK opens its menu. */
fun guideKeyHint(ok: String?): String = if (ok != null) "$ok  ·  hold OK for more" else "Hold OK for more"

/** Whether [programme] can be watched from the archive: finished, and inside the channel's catch-up window. */
fun Channel.archiveHas(programme: Programme, now: Long): Boolean =
    catchupDays > 0 && programme.endEpochMs <= now && programme.startEpochMs >= now - catchupDays * DAY_MS

private const val DAY_MS = 24 * HOUR_MS

private const val WATCH_FROM_START = "Watch from start"

/** Said after a channel is hidden from a menu, with where to bring it back. */
const val CHANNEL_HIDDEN_MESSAGE = "Channel hidden. Bring it back in Settings › Live TV & guide › Manage channels."
