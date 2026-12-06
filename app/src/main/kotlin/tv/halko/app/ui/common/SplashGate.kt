// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Keeps the launch screen up until the first screen is drawn, so Home appears finished rather than filling in. It is
 * released when Home has its content and the first pictures are in the cache (or it knows it has none), when the profile
 * picker shows, or after [MAX_WAIT_MS] so a slow server never leaves the app on the logo. The launch screen hides a slow
 * load: its minimum time runs alongside the loading, never after it. Once seen it lasts [MIN_SHOW_MS] at least, so it runs
 * the same time each start unless Home is slow.
 */
object SplashGate {
    /** The least time the launch screen stays once it can be seen: long enough to read the logo and see the H light up. */
    const val MIN_SHOW_MS = 4_000L
    /** How long the launch screen takes to fade away into Home, rather than cutting. */
    const val FADE_OUT_MS = 1000
    /** The longest Home may take before the launch screen goes anyway: it hides a slow load, but never traps the app. */
    const val MAX_WAIT_MS = 12_000L

    var ready by mutableStateOf(false)
        private set

    /** When each step of the launch happened, in ms since the process started; the smoke test reads these lines. */
    fun mark(what: String) {
        android.util.Log.d("LaunchTiming", "$what at ${android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()} ms")
    }

    fun release() {
        if (!ready) mark("release")
        ready = true
    }
}
