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

    /**
     * Whether the system launch screen keeps the window's first frame back. Never on a TV: the app draws its own launch
     * screen over Home there, and a window that has not drawn cannot take focus. The timer that ends the wait starts
     * only once the window has focus, so holding the frame left a slow Home on a black screen, where every key press
     * ended in "not responding". On a phone the system screen is the launch screen: it stays until the gate is released
     * and the minimum has passed, less the half second the fade takes.
     */
    fun holdsFirstFrame(television: Boolean, ready: Boolean, sinceCreatedMs: Long): Boolean =
        !television && (!ready || sinceCreatedMs < MIN_SHOW_MS - 500)

    /** When each step of the launch happened, in ms since the process started; the smoke test reads these lines. */
    fun mark(what: String) {
        android.util.Log.d("LaunchTiming", "$what at ${android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()} ms")
    }

    /**
     * In a debug build, how long one start-up step took and when it ended, for measuring what holds Home back. Names a
     * step and a server's type only, never a server's name or address. Release builds drop it ([BuildConfig.DEBUG] is
     * a constant).
     */
    inline fun <T> timed(what: String, block: () -> T): T {
        if (!tv.halko.app.BuildConfig.DEBUG) return block()
        val from = System.nanoTime()
        try {
            return block()
        } finally {
            // Unit tests run without Android's log and clock: a mark that can't be written is skipped.
            runCatching { mark("$what took ${(System.nanoTime() - from) / 1_000_000} ms, ended") }
        }
    }

    fun release() {
        if (!ready) mark("release")
        ready = true
    }

    /** The TV's launch screen is on screen, fading out included. Set by [LaunchSplash]; never on a phone. */
    @Volatile
    var showing = false

    /** What a key press does while the TV's launch screen is up. */
    enum class SplashKey { PASS, SWALLOW }

    /**
     * Home sits under the launch screen with focus already given, so a key pressed then would act on something the
     * viewer can't see (OK would play a film). Those keys are dropped, Back included: a run of Back presses while Halko
     * starts must not close it without the leave confirmation Home asks for. The volume keys still reach the system.
     */
    fun keyWhileShowing(showing: Boolean, keyCode: Int): SplashKey = when {
        !showing -> SplashKey.PASS
        keyCode in SYSTEM_KEYS -> SplashKey.PASS
        else -> SplashKey.SWALLOW
    }

    private val SYSTEM_KEYS = setOf(
        android.view.KeyEvent.KEYCODE_VOLUME_UP,
        android.view.KeyEvent.KEYCODE_VOLUME_DOWN,
        android.view.KeyEvent.KEYCODE_VOLUME_MUTE,
        android.view.KeyEvent.KEYCODE_MUTE,
    )
}
