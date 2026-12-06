// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import kotlinx.serialization.Serializable
import tv.halko.app.core.model.SyncConflictPolicy

/** Which way watched history goes between a tracking service and the media servers. */
@Serializable
enum class SyncDirection(val label: String, val pushes: Boolean, val pulls: Boolean) {
    TWO_WAY("Two-way", true, true),
    SEND("Send only", true, false),
    RECEIVE("Receive only", false, true),
    OFF("Off", false, false),
    ;

    companion object {
        /** What the one setting for every service, before there were separate ones, meant. */
        fun of(policy: SyncConflictPolicy) = when (policy) {
            SyncConflictPolicy.MOST_RECENT_WINS -> TWO_WAY
            SyncConflictPolicy.SERVER_WINS -> SEND
            SyncConflictPolicy.SYNC_SERVICE_WINS -> RECEIVE
        }
    }
}

/** One service's choices. A null falls back to the settings every service shared before. */
@Serializable
data class ServiceSync(
    val direction: SyncDirection? = null,
    /** Its watchlist in the Home row and the title pages' watchlist button. */
    val watchlist: Boolean = true,
    val scrobble: Boolean? = null,
)

/** The id each service's options are stored under. */
object SyncServiceIds {
    const val MDBLIST = "mdblist"
}

/** The choices for how often to sync and how far back a first sync reaches. */
object SyncTiming {
    val INTERVAL_HOURS = listOf(1, 3, 6, 12, 24)
    /** 0 means everything. */
    val LOOKBACK_DAYS = listOf(7, 30, 90, 365, 0)

    fun lookbackLabel(days: Int) = when (days) {
        0 -> "Everything"
        7 -> "1 week"
        30 -> "1 month"
        90 -> "3 months"
        365 -> "1 year"
        else -> "$days days"
    }

    fun intervalLabel(hours: Int) = if (hours == 1) "Every hour" else "Every $hours hours"
}
