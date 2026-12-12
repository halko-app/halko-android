// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

class FocusRestoreTest {
    /** A frame clock that runs [tick] with each frame's number before the frame is delivered. */
    private class Frames(val tick: (Int) -> Unit = {}) : MonotonicFrameClock {
        var count = 0
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            count++
            tick(count)
            return onFrame(count * 16_000_000L)
        }
    }

    private fun awaitWith(memory: FocusMemory?, frames: Frames): Boolean =
        runBlocking { withContext(frames) { memory.awaitRestore() } }

    @Test fun aFirstVisitGivesItsOwnFocusAtOnce() {
        val frames = Frames()
        assertFalse(awaitWith(FocusMemory(), frames))
        assertEquals(0, frames.count)
    }

    @Test fun aScreenWithNoCardFocusedGivesItsOwnFocusAtOnce() {
        val memory = FocusMemory().apply { restorePending = true }
        val frames = Frames()
        assertFalse(awaitWith(memory, frames))
        assertEquals(0, frames.count)
    }

    @Test fun aReturningScreenLeavesFocusToTheRememberedCard() {
        val memory = FocusMemory().apply { restorePending = true; lastKey = "p:Den/12" }
        // The card takes focus back on the second frame.
        val frames = Frames { if (it == 2) memory.restorePending = false }
        assertTrue(awaitWith(memory, frames))
        assertEquals(2, frames.count)
    }

    @Test fun aCardThatNeverReturnsHandsFocusBackToTheScreen() {
        val memory = FocusMemory().apply { restorePending = true; lastKey = "p:Den/12" }
        assertFalse(awaitWith(memory, Frames()))
        // It can't pull focus away later, when it is drawn again.
        assertFalse(memory.restorePending)
    }

    @Test fun theNextCardInTheSameRowIsNearerThanTheCardAboveOrBelow() {
        val removed = Offset(1000f, 800f)
        val nextInRow = Offset(1500f, 800f)
        val above = Offset(1000f, 300f)
        val below = Offset(1000f, 1300f)
        assertTrue(nearness(removed, nextInRow) < nearness(removed, above))
        assertTrue(nearness(removed, nextInRow) < nearness(removed, below))
        // A row's last card gone: the one before it, in the same row, rather than the row below.
        assertTrue(nearness(Offset(3000f, 800f), Offset(2500f, 800f)) < nearness(Offset(3000f, 800f), Offset(3000f, 1300f)))
    }

    @Test fun theShellLeavesAScreenThatSettledFocusAlone() {
        val memory = FocusMemory().apply { restorePending = true; lastKey = "p:Den/12" }
        val frames = Frames { if (it == 3) memory.restorePending = false }
        runBlocking { withContext(frames) { memory.settleReturn() } }
        assertEquals(3, frames.count)
    }

    @Test fun theShellEndsAReturnNoCardTookBack() {
        val memory = FocusMemory().apply { restorePending = true; lastKey = "p:Den/12" }
        runBlocking { withContext(Frames()) { memory.settleReturn() } }
        assertFalse(memory.restorePending)
    }

    /** A screen's back-stack entry, as far as its lifecycle goes. */
    private class Entry : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Test fun leavingASectionRestoredFromTheSideMenuStillArmsARestore() {
        val memory = FocusMemory()
        val first = Entry().apply { registry.currentState = Lifecycle.State.RESUMED }
        memory.watch(first.lifecycle)
        // Left for another section: the entry goes, its memory is kept for when the section is chosen again.
        first.registry.currentState = Lifecycle.State.DESTROYED
        memory.restorePending = false
        val again = Entry().apply { registry.currentState = Lifecycle.State.RESUMED }
        memory.watch(again.lifecycle)
        assertFalse(memory.restorePending)
        // Opening a page from it stops the section's entry.
        again.registry.currentState = Lifecycle.State.CREATED
        assertTrue(memory.restorePending)
    }
}
