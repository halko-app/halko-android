// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.media3.exoplayer.DefaultLoadControl

/**
 * How much of the app's memory the player may use to read ahead.
 *
 * The player keeps what it has read ahead in ordinary app memory, and by default it aims for about 125 MB of
 * video. On a box that gives an app 192 MB, with the library and artwork already using 70 to 90 MB of that,
 * a long read-ahead at a high bitrate runs the app out of memory. A third of the app's limit, kept between
 * 32 and 128 MB, leaves room for everything else and still holds many seconds of even a high-bitrate film.
 */
internal fun readAheadBytes(maxHeapBytes: Long): Int {
    val third = maxHeapBytes / 3
    return third.coerceIn(MIN_READ_AHEAD_BYTES, MAX_READ_AHEAD_BYTES).toInt()
}

private const val MIN_READ_AHEAD_BYTES = 32L * 1024 * 1024
private const val MAX_READ_AHEAD_BYTES = 128L * 1024 * 1024

/** The player's load control: the usual time targets with the read-ahead capped to the app's memory. */
internal fun boundedLoadControl(maxHeapBytes: Long = Runtime.getRuntime().maxMemory()): DefaultLoadControl =
    DefaultLoadControl.Builder()
        .setTargetBufferBytes(readAheadBytes(maxHeapBytes))
        .build()
