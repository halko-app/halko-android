// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StartGuardTest {
    @get:Rule val folder = TemporaryFolder()

    private fun start() = StartGuard(folder.root)

    /** A start that opens a screen and closes without finishing. */
    private fun crashingStart() = start().also { it.begin() }

    @Test
    fun `a first start is not light`() {
        assertFalse(start().light)
    }

    @Test
    fun `a start that finishes leaves nothing behind`() {
        start().apply { begin(); finish() }
        assertFalse(start().light)
        assertEquals("0", folder.root.resolve("unfinished-starts").readText())
    }

    @Test
    fun `one unfinished start is not enough`() {
        crashingStart()
        assertFalse(start().light)
    }

    @Test
    fun `two unfinished starts make the next one light`() {
        crashingStart()
        crashingStart()
        assertTrue(start().light)
    }

    @Test
    fun `a start that never opened a screen is not counted`() {
        repeat(5) { start() }
        assertFalse(start().light)
    }

    @Test
    fun `a light start that finishes stays light until the viewer tries again`() {
        crashingStart()
        crashingStart()
        start().apply { assertTrue(light); begin(); finish() }
        assertTrue(start().light)
        start().apply { tryAgain(); assertFalse(light); begin(); finish() }
        assertFalse(start().light)
    }

    @Test
    fun `an out of memory crash makes the next start light`() {
        start().apply { begin(); crashed(OutOfMemoryError()) }
        assertTrue(start().light)
    }

    @Test
    fun `an out of memory error that caused the crash counts`() {
        start().apply { begin(); crashed(RuntimeException("failed", OutOfMemoryError())) }
        assertTrue(start().light)
    }

    @Test
    fun `another crash does not make the next start light`() {
        start().apply { begin(); crashed(IllegalStateException()) }
        assertFalse(start().light)
    }

    @Test
    fun `trying again clears an out of memory mark`() {
        start().apply { begin(); crashed(OutOfMemoryError()) }
        start().apply { assertTrue(light); tryAgain() }
        assertFalse(start().light)
    }

    @Test
    fun `reading is not paused after two or three unfinished starts`() {
        crashingStart()
        crashingStart()
        assertFalse(start().paused)
        crashingStart()
        start().apply { assertTrue(light); assertFalse(paused) }
    }

    @Test
    fun `four unfinished starts pause reading, and it stays paused start after start`() {
        repeat(4) { crashingStart() }
        start().apply { assertTrue(light); assertTrue(paused); begin(); finish() }
        assertTrue(start().paused)
    }

    @Test
    fun `an out of memory mark alone does not pause reading`() {
        start().apply { begin(); crashed(OutOfMemoryError()) }
        start().apply { assertTrue(light); assertFalse(paused) }
    }

    @Test
    fun `trying again or rebuilding ends the pause`() {
        repeat(4) { crashingStart() }
        start().apply { assertTrue(paused); tryAgain(); assertFalse(paused); assertFalse(light) }
        assertFalse(start().paused)
    }

    @Test
    fun `beginning twice counts once`() {
        start().apply { begin(); begin() }
        assertEquals("1", folder.root.resolve("unfinished-starts").readText())
    }
}
