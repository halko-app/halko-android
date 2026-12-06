// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PlayerGapsTest {

    /** A BIF with three frames 10 s apart, each frame's "JPEG" being [size] bytes. */
    private fun bif(vararg sizes: Int): ByteArray {
        val header = 64
        val table = (sizes.size + 1) * 8
        val total = header + table + sizes.sum()
        val b = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        b.put(byteArrayOf(0x89.toByte(), 0x42, 0x49, 0x46, 0x0d, 0x0a, 0x1a, 0x0a))
        b.putInt(8, 0)
        b.putInt(12, sizes.size)
        b.putInt(16, 1000)
        var offset = header + table
        sizes.forEachIndexed { i, size ->
            b.putInt(header + i * 8, i * 10)
            b.putInt(header + i * 8 + 4, offset)
            offset += size
        }
        b.putInt(header + sizes.size * 8, -1)
        b.putInt(header + sizes.size * 8 + 4, offset)
        return b.array()
    }

    @Test
    fun bifFramesAreFoundByTime() {
        val index = SeekPreviewLoader.BifIndex.parse(bif(5, 7, 3))
        assertEquals(0, index.frameAt(9_999))
        assertEquals(1, index.frameAt(10_000))
        assertEquals(2, index.frameAt(99_000))
        val first = 64 + 4 * 8
        assertEquals(first to first + 5, index.range(0))
        assertEquals(first + 12 to first + 15, index.range(2))
    }

    @Test
    fun sheetThumbnailsFillLeftToRightThenDown() {
        assertEquals(SeekPreviewLoader.Cell(0, 0, 0), SeekPreviewLoader.sheetCell(0, 10, 10, 300, 126))
        assertEquals(SeekPreviewLoader.Cell(0, 300 * 3, 126 * 1), SeekPreviewLoader.sheetCell(13, 10, 10, 300, 126))
        assertEquals(SeekPreviewLoader.Cell(1, 300, 0), SeekPreviewLoader.sheetCell(101, 10, 10, 300, 126))
        assertEquals(4, SeekPreviewLoader.sheetFrame(45_000, 10_000, 720))
        assertEquals(719, SeekPreviewLoader.sheetFrame(99_999_999, 10_000, 720))
        assertNull(SeekPreviewLoader.sheetFrame(-1, 10_000, 720))
    }

    @Test
    fun rememberedLanguagesRoundTrip() {
        val choice = TrackMemory.Choice("ja", "en", subtitlesOff = false)
        assertEquals(choice, TrackMemory.Choice.decode(choice.encode()))
        val off = TrackMemory.Choice("en", null, subtitlesOff = true)
        assertEquals(off, TrackMemory.Choice.decode(off.encode()))
        assertNull(TrackMemory.Choice.decode("garbage"))
    }

    @Test
    fun offsetsReadAsSeconds() {
        assertEquals("0 s", formatOffset(0))
        assertEquals("+0.25 s", formatOffset(250))
        assertEquals("−1.50 s", formatOffset(-1500))
    }
}
