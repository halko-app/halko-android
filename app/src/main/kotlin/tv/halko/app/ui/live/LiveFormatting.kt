// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale
import tv.halko.app.core.model.Programme
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig
import tv.halko.app.data.iptv.PlaylistStatus
import tv.halko.app.provider.iptv.M3uSourceFactory
import tv.halko.app.provider.iptv.XtreamSourceFactory

fun playlistKindLabel(kind: String) = when (kind) {
    XtreamSourceFactory.KIND -> "Xtream Codes"
    M3uSourceFactory.KIND -> "M3U"
    else -> kind
}

/** "2,345 channels · 41,200 guide entries · 1 stream at a time · updated 14:05". */
fun PlaylistStatus.summary(): String = when {
    refreshing -> "Updating…"
    error != null -> "Update failed: $error"
    else -> listOfNotNull(
        "%,d channels".format(channelCount).takeIf { channelCount > 0 },
        "%,d guide entries".format(programmeCount).takeIf { programmeCount > 0 },
        streamLimit?.let { streamsAtATime(it) },
        lastRefreshEpochMs?.let { "updated ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it))}" },
    ).joinToString(" · ").ifEmpty { "Not updated yet" }
}

fun streamsAtATime(limit: Int) = if (limit == 1) "1 stream at a time" else "$limit streams at a time"

/** How many days ahead of an account's end the logo's bell lights, and for how long after it, too. */
const val ACCOUNT_WARN_DAYS = 7L

private val endDate = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)

/** Calendar days from [nowMs] to [endMs] where the viewer is: 0 on the day itself, below 0 once it has passed. */
fun daysUntil(endMs: Long, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    ChronoUnit.DAYS.between(Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate(), Instant.ofEpochMilli(endMs).atZone(zone).toLocalDate())

/** "runs out today", "runs out tomorrow", "runs out in 5 days", "has run out". */
private fun runsOut(endMs: Long, nowMs: Long, zone: ZoneId): String {
    val days = daysUntil(endMs, nowMs, zone)
    return when {
        endMs <= nowMs -> "has run out"
        days <= 0 -> "runs out today"
        days == 1L -> "runs out tomorrow"
        else -> "runs out in $days days"
    }
}

/**
 * The account's line on the playlist's page: "Trial · Runs out in 5 days, on 17 Dec 2026", "Active until 3 Jan 2027",
 * "Ended on 1 Dec 2026"; null when its provider says nothing of either.
 */
fun PlaylistStatus.accountLine(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String? {
    val end = expiresEpochMs?.let { ms ->
        val date = Instant.ofEpochMilli(ms).atZone(zone).format(endDate)
        when {
            ms <= nowMs -> "Ended on $date"
            daysUntil(ms, nowMs, zone) <= ACCOUNT_WARN_DAYS -> runsOut(ms, nowMs, zone).replaceFirstChar { it.uppercase() } + ", on $date"
            else -> "Active until $date"
        }
    }
    // An account the provider has stopped says so, whatever its date; an expired one's date already says it ended.
    val stopped = inactive?.takeIf { end == null || !end.startsWith("Ended") }?.let { "Account $it" }
    return listOfNotNull("Trial".takeIf { trial }, stopped ?: end).joinToString(" · ").ifEmpty { null }
}

/** A playlist account that ends within [ACCOUNT_WARN_DAYS], or ended as recently: the logo's bell says so. */
data class PlaylistEnding(val playlist: SourceId, val name: String, val endMs: Long) {
    /** "Den runs out in 5 days", "Den has run out". */
    fun words(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()) = "$name ${runsOut(endMs, nowMs, zone)}"
}

/** The account ending soonest within [ACCOUNT_WARN_DAYS] either side of today; null when none is. */
fun playlistEnding(
    playlists: List<SourceConfig>,
    status: Map<SourceId, PlaylistStatus>,
    nowMs: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): PlaylistEnding? = playlists
    .mapNotNull { p -> status[p.id]?.expiresEpochMs?.let { PlaylistEnding(p.id, tv.halko.app.ui.sources.shownName(p), it) } }
    .filter { kotlin.math.abs(daysUntil(it.endMs, nowMs, zone)) <= ACCOUNT_WARN_DAYS }
    // The one still to come before one already over, which is old news by then.
    .minWithOrNull(compareBy({ it.endMs <= nowMs }, { it.endMs }))

/**
 * What the player says once a playlist's update has ended: [status] is null when the playlist was removed meanwhile,
 * and [before] is when it had last been updated. An update that was cut short leaves no error and the same time.
 */
fun playlistUpdateNote(status: PlaylistStatus?, before: Long?): String = when {
    status == null -> "This playlist is no longer available"
    status.error != null -> "Update failed: ${status.error}"
    status.lastRefreshEpochMs == before -> "The update stopped before it finished"
    else -> "Playlist updated"
}

fun Programme.timeRange(): String {
    val format = DateFormat.getTimeInstance(DateFormat.SHORT)
    return "${format.format(Date(startEpochMs))} – ${format.format(Date(endEpochMs))}"
}

fun Programme.startTime(): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(startEpochMs))

fun Programme.progressAt(nowMs: Long): Float =
    ((nowMs - startEpochMs).toFloat() / (endEpochMs - startEpochMs).coerceAtLeast(1)).coerceIn(0f, 1f)

/** The logo's warning about a playlist account ending ([playlistEnding]), as its words; null when none is near. */
@androidx.compose.runtime.Composable
fun rememberPlaylistEnding(manager: tv.halko.app.data.iptv.IptvManager): PlaylistEnding? {
    // Read in the shell: it changes only when the warning does, not at each count a refresh moves.
    val ending by androidx.compose.runtime.remember(manager) {
        combine(manager.playlists, manager.status, newDays()) { playlists, status, now ->
            playlistEnding(playlists, status, now)
        }.distinctUntilChanged()
    }.collectAsState(initial = null)
    return ending
}

/** The time now, then again just after each midnight where the viewer is: a warning starts and ends on a new day. */
private fun newDays(zone: ZoneId = ZoneId.systemDefault()) = kotlinx.coroutines.flow.flow {
    while (true) {
        val now = System.currentTimeMillis()
        emit(now)
        val midnight = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        kotlinx.coroutines.delay(midnight - now + 1_000)
    }
}
