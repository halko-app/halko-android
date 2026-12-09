// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashGateTest {

    @Test
    fun aTvNeverHoldsTheFirstFrame() {
        // Not while Home is loading, not at the start, not for a long time: a window that has not drawn cannot take focus.
        for (since in listOf(0L, 1_000L, 12_000L, 600_000L)) {
            assertFalse(SplashGate.holdsFirstFrame(television = true, ready = false, sinceCreatedMs = since))
            assertFalse(SplashGate.holdsFirstFrame(television = true, ready = true, sinceCreatedMs = since))
        }
    }

    @Test
    fun aPhoneHoldsUntilTheGateIsReleased() {
        assertTrue(SplashGate.holdsFirstFrame(television = false, ready = false, sinceCreatedMs = 0))
        assertTrue(SplashGate.holdsFirstFrame(television = false, ready = false, sinceCreatedMs = 60_000))
    }

    @Test
    fun aPhoneHoldsForTheMinimumLessTheFade() {
        val minimum = SplashGate.MIN_SHOW_MS - SplashGate.FADE_OUT_MS
        assertTrue(SplashGate.holdsFirstFrame(television = false, ready = true, sinceCreatedMs = minimum - 1))
        assertFalse(SplashGate.holdsFirstFrame(television = false, ready = true, sinceCreatedMs = minimum))
    }

    @Test
    fun keysThatActOnHomeAreSwallowedWhileTheLaunchScreenShows() {
        // OK, the D-pad, Menu and Play/Pause would act on a Home the viewer can't see yet.
        for (key in listOf(
            android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER,
            android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
            android.view.KeyEvent.KEYCODE_MENU, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        )) {
            assertEquals(SplashGate.SplashKey.SWALLOW, SplashGate.keyWhileShowing(showing = true, keyCode = key))
        }
    }

    @Test
    fun backIsIgnoredWhileTheLaunchScreenShows() {
        // Neither moves focus on the hidden Home nor closes Halko without the leave confirmation.
        assertEquals(
            SplashGate.SplashKey.SWALLOW,
            SplashGate.keyWhileShowing(showing = true, keyCode = android.view.KeyEvent.KEYCODE_BACK),
        )
    }

    @Test
    fun volumeKeysStillReachTheSystem() {
        for (key in listOf(
            android.view.KeyEvent.KEYCODE_VOLUME_UP, android.view.KeyEvent.KEYCODE_VOLUME_DOWN,
            android.view.KeyEvent.KEYCODE_VOLUME_MUTE, android.view.KeyEvent.KEYCODE_MUTE,
        )) {
            assertEquals(SplashGate.SplashKey.PASS, SplashGate.keyWhileShowing(showing = true, keyCode = key))
        }
    }

    @Test
    fun everyKeyPassesOnceTheLaunchScreenHasGone() {
        for (key in listOf(
            android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_BACK,
            android.view.KeyEvent.KEYCODE_VOLUME_UP,
        )) {
            assertEquals(SplashGate.SplashKey.PASS, SplashGate.keyWhileShowing(showing = false, keyCode = key))
        }
    }
}
