// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import java.io.IOException
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SeekPreviewLimitTest {

    private val mb = 1024L * 1024

    @Test
    fun `the limit follows the device's memory`() {
        assertEquals(32 * mb, SeekPreviewLoader.byteLimit(192 * mb))
        assertEquals(24 * mb, SeekPreviewLoader.byteLimit(96 * mb))
        assertEquals(96 * mb, SeekPreviewLoader.byteLimit(1024 * mb))
    }

    @Test
    fun `a file within the limit is read whole`() {
        assertEquals(10, SeekPreviewLoader.readUpTo(Buffer().write(ByteArray(10)), 10).size)
    }

    @Test
    fun `a longer file is refused`() {
        assertThrows(IOException::class.java) { SeekPreviewLoader.readUpTo(Buffer().write(ByteArray(11)), 10) }
    }
}
