// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class ShellBackTest {
    @Test fun backFromHomeContentGoesToTheRail() {
        assertEquals(ShellBack.FOCUS_RAIL, shellBack(hasPreviousScreen = false, railShown = true, railFocused = false))
    }

    @Test fun backFromTheRailOnHomeAsksBeforeLeaving() {
        assertEquals(ShellBack.ASK_TO_LEAVE, shellBack(hasPreviousScreen = false, railShown = true, railFocused = true))
    }

    @Test fun backFromAnotherSectionsContentGoesToTheRailFirst() {
        assertEquals(ShellBack.FOCUS_RAIL, shellBack(hasPreviousScreen = true, railShown = true, railFocused = false))
    }

    @Test fun backFromTheRailOnAnotherSectionGoesHome() {
        assertEquals(ShellBack.GO_BACK, shellBack(hasPreviousScreen = true, railShown = true, railFocused = true))
    }

    @Test fun backOnADeeperScreenGoesBack() {
        assertEquals(ShellBack.GO_BACK, shellBack(hasPreviousScreen = true, railShown = false, railFocused = false))
    }

    @Test fun aScreenWithNothingUnderItAndNoRailAsksBeforeLeaving() {
        // No rail to move to and nothing to go back to: the next step would be leaving the app.
        assertEquals(ShellBack.ASK_TO_LEAVE, shellBack(hasPreviousScreen = false, railShown = false, railFocused = false))
    }

    @Test fun onlyOneOutcomeAsksToLeave() {
        val all = listOf(true, false)
        val asking = all.flatMap { p -> all.flatMap { s -> all.map { f -> Triple(p, s, f) } } }
            .filter { (p, s, f) -> shellBack(p, s, f) == ShellBack.ASK_TO_LEAVE }
        // Never while there is a screen to go back to, and never while Back would only move focus to the rail.
        asking.forEach { (p, s, f) ->
            assertEquals(false, p)
            assertEquals(false, s && !f)
        }
    }
}
