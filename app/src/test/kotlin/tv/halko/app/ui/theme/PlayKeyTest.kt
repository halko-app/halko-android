// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.theme

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayKeyTest {
    @Test fun playPauseAndPlayStartPlaybackOnTheirFirstKeyDown() {
        assertEquals(PlayKey.PLAY, playKey(Key.MediaPlayPause, isDown = true, repeatCount = 0))
        assertEquals(PlayKey.PLAY, playKey(Key.MediaPlay, isDown = true, repeatCount = 0))
    }

    @Test fun aHeldPlayKeyPlaysOnceAndItsReleaseGoesNowhere() {
        // Repeats would start playback again on top of the player; the release would reach whatever is behind.
        assertEquals(PlayKey.USED, playKey(Key.MediaPlayPause, isDown = true, repeatCount = 3))
        assertEquals(PlayKey.USED, playKey(Key.MediaPlayPause, isDown = false, repeatCount = 0))
    }

    @Test fun otherKeysAreLeftForTheCard() {
        assertEquals(PlayKey.NOT_OURS, playKey(Key.DirectionCenter, isDown = true, repeatCount = 0))
        assertEquals(PlayKey.NOT_OURS, playKey(Key.MediaPause, isDown = true, repeatCount = 0))
        assertEquals(PlayKey.NOT_OURS, playKey(Key.Menu, isDown = true, repeatCount = 0))
    }
}
