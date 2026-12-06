// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadBudgetTest {
    private val mb = 1_048_576L
    private var used = 40 * mb
    private var collected = 0
    private var garbage = 0L
    private val notes = mutableListOf<String>()

    private var cached = 0L
    private var dropped = 0

    private fun budget() = ReadBudget(
        maxBytes = { 192 * mb },
        usedBytes = { used },
        collect = { collected++; used -= garbage; garbage = 0 },
        note = { notes += it },
        dropCached = { dropped++; used -= cached; cached = 0 },
    )

    @Test
    fun `a read that fits runs without a collection`() {
        assertEquals("done", budget().reading(50_000, "test") { "done" })
        assertEquals(0, collected)
    }

    @Test
    fun `garbage waiting to be collected does not skip a read`() {
        used = 150 * mb
        garbage = 100 * mb
        assertEquals("done", budget().reading(50_000, "test") { "done" })
        assertEquals(1, collected)
        assertTrue(notes.isEmpty())
    }

    @Test
    fun `a read that still does not fit is skipped and noted`() {
        used = 150 * mb
        var ran = false
        assertNull(budget().reading(50_000, "home") { ran = true })
        assertFalse(ran)
        assertEquals(1, notes.size)
        assertTrue(notes.single().contains("home"))
    }

    @Test
    fun `two reads started together cannot both claim the same room`() {
        val budget = budget()
        // 192 MB, 40 in use, 32 reserved: room for about 80,000 rows. Each of these takes 60,000.
        val first = budget.claim(60_000, "first")
        assertTrue(first != null)
        assertNull(budget.claim(60_000, "second"))
        budget.release(first!!)
        assertTrue(budget.claim(60_000, "second") != null)
    }

    @Test
    fun `the room is given back when a read fails`() {
        val budget = budget()
        runCatching { budget.reading(60_000, "failing") { error("boom") } }
        assertTrue(budget.claim(60_000, "next") != null)
    }

    @Test
    fun `asking whether a read fits holds nothing`() {
        val budget = budget()
        assertTrue(budget.fits(60_000, "probe"))
        assertTrue(budget.fits(60_000, "probe"))
        assertTrue(budget.claim(60_000, "real") != null)
    }

    @Test
    fun `results kept for reuse are let go before giving up`() {
        used = 150 * mb
        cached = 100 * mb
        assertEquals("done", budget().reading(50_000, "test") { "done" })
        assertEquals(1, dropped)
    }

    @Test
    fun `nothing is let go when the read fits`() {
        assertEquals("done", budget().reading(50_000, "test") { "done" })
        assertEquals(0, dropped)
    }

    @Test
    fun `light mode skips every read`() {
        val blocked = ReadBudget(maxBytes = { 192 * mb }, usedBytes = { 10 * mb }, collect = {}, note = { notes += it }, blocked = { true })
        assertNull(blocked.reading(10, "test") { "done" })
        assertFalse(blocked.fits(10, "test"))
    }
}
