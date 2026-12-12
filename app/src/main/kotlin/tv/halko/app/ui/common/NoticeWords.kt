// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import tv.halko.app.core.model.Notice
import tv.halko.app.core.model.NoticeKind
import tv.halko.app.data.notices.NoticeRow
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** Halko's own words for a notification; a server's wording is never shown, apart from a decline's reason. */
object NoticeWords {
    fun title(n: Notice): String = when (n.kind) {
        NoticeKind.REQUEST_READY, NoticeKind.REQUEST_READY_TOLD, NoticeKind.WATCHLIST_READY -> "${n.title} is ready to watch"
        NoticeKind.REQUEST_PARTLY_READY -> "Some of ${n.title} is ready to watch"
        NoticeKind.REQUEST_APPROVED -> "${n.title} was approved"
        NoticeKind.REQUEST_DECLINED -> "${n.title} was declined"
        NoticeKind.NEW_EPISODE -> "A new episode of ${n.title}"
    }

    /** What the second line starts with, before the server and the time; null when there's nothing to add. */
    fun why(n: Notice): String? = when (n.kind) {
        NoticeKind.REQUEST_READY, NoticeKind.REQUEST_PARTLY_READY, NoticeKind.REQUEST_APPROVED -> "Your request"
        NoticeKind.REQUEST_READY_TOLD -> "You asked to be told"
        NoticeKind.WATCHLIST_READY -> "From your watchlist"
        NoticeKind.REQUEST_DECLINED -> n.detail?.let { "“$it”" } ?: "Your request"
        NoticeKind.NEW_EPISODE -> n.detail
    }

    /** "Just now", "5 minutes ago", "2 hours ago", "Yesterday", "Monday", then "3 Dec". */
    fun whenText(atMs: Long, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val minutes = (nowMs - atMs) / 60_000
        if (minutes < 1) return "Just now"
        if (minutes < 60) return if (minutes == 1L) "1 minute ago" else "$minutes minutes ago"
        val at = Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val days = java.time.temporal.ChronoUnit.DAYS.between(at, today)
        return when {
            days <= 0 -> (minutes / 60).let { if (it == 1L) "1 hour ago" else "$it hours ago" }
            days == 1L -> "Yesterday"
            days < 7 -> at.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.UK)
            at.year == today.year -> "${at.dayOfMonth} ${at.month.getDisplayName(TextStyle.SHORT, Locale.UK)}"
            else -> "${at.dayOfMonth} ${at.month.getDisplayName(TextStyle.SHORT, Locale.UK)} ${at.year}"
        }
    }

    /** "2 new", for the menu and Settings; null when nothing is new. */
    fun newCount(count: Int): String? = if (count > 0) "$count new" else null

    /** The logo's second line in the open rail: the most pressing thing. */
    fun railLine(updateWaiting: Boolean, newCount: Int, seerrEnded: Boolean = false, playlistEnding: String? = null): String = when {
        updateWaiting -> "Update available"
        seerrEnded -> "Seerr sign-in has ended"
        playlistEnding != null -> playlistEnding
        newCount == 1 -> "1 new notification"
        newCount > 1 -> "$newCount new notifications"
        else -> "Profile and settings"
    }

    /** The list's groups: what arrived since it was last opened ([openedBefore]), then the rest. */
    fun groups(items: List<NoticeRow>, openedBefore: Long): List<Pair<String, List<NoticeRow>>> {
        val (new, earlier) = items.partition { it.arrivedAt > openedBefore }
        return listOf("New" to new, "Earlier" to earlier).filter { it.second.isNotEmpty() }
    }

    /** The row that stays at the top while Seerr's sign-in has ended. */
    const val SEERR_ENDED = "Your Seerr sign-in has ended"
    const val SEERR_ENDED_DETAIL = "Sign in again to request, and to hear how your requests are going"
    /** The logo menu's row for it. */
    const val SEERR_SIGN_IN = "Sign in to Seerr"

    /** The second line of the logo menu's row for a playlist account that ends soon. */
    const val PLAYLIST_ENDING_DETAIL = "Playlist account"

    const val EMPTY_TITLE = "Nothing new"
    const val EMPTY_MESSAGE = "Requests that are ready, new episodes and updates show here."
}
