// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadRetryTest {
    private val retry = ReadRetry(first = 100, longest = 350)

    @Test
    fun `a library never tried is due`() = assertTrue(retry.due("a/films", 0))

    @Test
    fun `each failure waits twice as long, up to the longest wait`() {
        retry.after("a/films", succeeded = false, now = 0)
        assertFalse(retry.due("a/films", 99))
        assertTrue(retry.due("a/films", 100))

        retry.after("a/films", succeeded = false, now = 100)
        assertFalse(retry.due("a/films", 299))
        assertTrue(retry.due("a/films", 300))

        retry.after("a/films", succeeded = false, now = 300)
        assertFalse(retry.due("a/films", 649))
        assertTrue(retry.due("a/films", 650))
    }

    @Test
    fun `a success forgets the failures, and other libraries are not held back`() {
        retry.after("a/films", succeeded = false, now = 0)
        assertTrue(retry.due("a/kids", 1))
        retry.after("a/films", succeeded = true, now = 1)
        assertTrue(retry.due("a/films", 2))
    }
}
