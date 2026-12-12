// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import java.text.DateFormat
import java.util.Date
import tv.halko.app.core.model.Programme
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
