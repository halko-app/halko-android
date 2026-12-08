// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrEncoderTest {

    // ---- Reed–Solomon -----------------------------------------------------------------------------

    /** The standard's worked example: "01234567" as a version 1-M symbol (16 data codewords, 10 check codewords). */
    @Test fun checkBytesMatchTheStandardsWorkedExample() {
        val data = intArrayOf(0x10, 0x20, 0x0C, 0x56, 0x61, 0x80, 0xEC, 0x11, 0xEC, 0x11, 0xEC, 0x11, 0xEC, 0x11, 0xEC, 0x11)
        val expected = intArrayOf(0xA5, 0x24, 0xD4, 0xC1, 0xED, 0x36, 0xC7, 0x87, 0x2C, 0x55)
        assertArrayEquals(expected, QrEncoder.checkBytes(data, 10))
    }

    // ---- format and version information -----------------------------------------------------------

    @Test fun formatBitsForLevelMMatchTheStandardsTable() {
        val table = listOf(
            "101010000010010", "101000100100101", "101111001111100", "101101101001011",
            "100010111111001", "100000011001110", "100111110010111", "100101010100000",
        )
        table.forEachIndexed { mask, bits -> assertEquals("mask $mask", bits.toInt(2), QrEncoder.formatBits(mask)) }
    }

    @Test fun versionBitsMatchTheStandardsTable() {
        assertEquals(0x07C94, QrEncoder.versionBits(7))
        assertEquals(0x085BC, QrEncoder.versionBits(8))
        assertEquals(0x09A99, QrEncoder.versionBits(9))
        assertEquals(0x0A4D3, QrEncoder.versionBits(10))
    }

    // ---- choosing a size --------------------------------------------------------------------------

    @Test fun theSmallestVersionThatHoldsTheTextIsChosen() {
        // Byte capacity at level M: 14, 26, 42, 62, 84, 106, 122, 152, 180, 213 for versions 1 to 10.
        val limits = listOf(14, 26, 42, 62, 84, 106, 122, 152, 180, 213)
        limits.forEachIndexed { i, n ->
            assertEquals("$n bytes", i + 1, QrEncoder.encode("a".repeat(n)).version)
            if (i < limits.lastIndex) assertEquals("${n + 1} bytes", i + 2, QrEncoder.encode("a".repeat(n + 1)).version)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun textTooLongForVersionTenIsRefused() {
        QrEncoder.encode("a".repeat(214))
    }

    @Test fun aSetUpAddressWithItsCodeFitsAVersionThreeSymbol() {
        val qr = QrEncoder.encode("http://255.255.255.255:8642/#pair=12345678")
        assertEquals(3, qr.version)
        assertEquals(29, qr.size)
    }

    // ---- the drawn symbol -------------------------------------------------------------------------

    @Test fun findersTimingAndTheDarkModuleAreInPlace() {
        for (text in samples) {
            val qr = QrEncoder.encode(text)
            val n = qr.size
            assertEquals(17 + 4 * qr.version, n)
            for ((ox, oy) in listOf(0 to 0, n - 7 to 0, 0 to n - 7)) {
                for (y in -1..7) for (x in -1..7) {
                    val gx = ox + x; val gy = oy + y
                    if (gx !in 0 until n || gy !in 0 until n) continue
                    val ring = maxOf(kotlin.math.abs(x - 3), kotlin.math.abs(y - 3))
                    assertEquals("$text finder ($gx,$gy)", ring != 2 && ring != 4, qr[gx, gy])
                }
            }
            for (i in 8 until n - 8) {
                assertEquals("$text timing row $i", i % 2 == 0, qr[i, 6])
                assertEquals("$text timing column $i", i % 2 == 0, qr[6, i])
            }
            assertTrue("$text dark module", qr[8, n - 8])
        }
    }

    @Test fun bothCopiesOfTheFormatBitsAgreeWithTheChosenMask() {
        for (text in samples) {
            val qr = QrEncoder.encode(text)
            val (first, second) = readFormat(qr)
            assertEquals(text, first, second)
            assertEquals(text, QrEncoder.formatBits(qr.mask), first)
        }
    }

    @Test fun bothCopiesOfTheVersionBitsAreDrawnFromSevenUp() {
        val qr = QrEncoder.encode("a".repeat(150))
        assertEquals(8, qr.version)
        val n = qr.size
        var topRight = 0; var bottomLeft = 0
        for (i in 17 downTo 0) {
            val a = n - 11 + i % 3; val b = i / 3
            topRight = (topRight shl 1) or (if (qr[a, b]) 1 else 0)
            bottomLeft = (bottomLeft shl 1) or (if (qr[b, a]) 1 else 0)
        }
        assertEquals(QrEncoder.versionBits(8), topRight)
        assertEquals(QrEncoder.versionBits(8), bottomLeft)
    }

    @Test fun everySymbolReadsBackToItsText() {
        val texts = samples + (1..213 step 7).map { n -> "http://192.168.1.20:8642/#pair=".plus("7".repeat(n)).take(n) }
        for (text in texts) assertEquals(text, TinyQrReader.read(QrEncoder.encode(text)))
    }

    @Test fun everyMaskReadsBack() {
        for (mask in 0..7) {
            val text = "http://192.168.1.20:8642/#pair=12345678"
            val qr = QrEncoder.encode(text, forceMask = mask)
            assertEquals(mask, qr.mask)
            assertEquals("mask $mask", text, TinyQrReader.read(qr))
        }
    }

    @Test fun theMaskWithTheLowestPenaltyIsChosen() {
        for (text in samples) {
            val chosen = QrEncoder.encode(text)
            val best = (0..7).minBy { QrEncoder.penalty(QrEncoder.encode(text, forceMask = it)) }
            assertEquals(text, QrEncoder.penalty(QrEncoder.encode(text, forceMask = best)), QrEncoder.penalty(chosen))
        }
    }

    /** Penalty rules checked on hand-made grids, so the mask choice rests on rules that are right. */
    @Test fun penaltyRulesCountAsTheStandardSays() {
        // A 5-wide run scores 3, each extra module 1 more; a 2 × 2 block scores 3; a finder-like run scores 40.
        assertEquals(3, QrEncoder.runPenalty(booleanArrayOf(true, true, true, true, true, false)))
        assertEquals(5, QrEncoder.runPenalty(booleanArrayOf(true, true, true, true, true, true, true, false)))
        assertEquals(0, QrEncoder.runPenalty(booleanArrayOf(true, true, true, true, false, true)))
        assertEquals(40, QrEncoder.finderLikePenalty(bits("00001011101")))
        assertEquals(40, QrEncoder.finderLikePenalty(bits("10111010000")))
        assertEquals(0, QrEncoder.finderLikePenalty(bits("10111011000")))
        // Half dark scores nothing; 60 % dark scores 20.
        assertEquals(0, QrEncoder.balancePenalty(dark = 50, total = 100))
        assertEquals(10, QrEncoder.balancePenalty(dark = 55, total = 100))
        assertEquals(20, QrEncoder.balancePenalty(dark = 60, total = 100))
    }

    /**
     * A fixed vector: "y" × 130 at level M is a version 8 symbol (four blocks of two lengths, version bits). The rows
     * below came from an independent encoder and match ours module for module, mask choice included.
     */
    @Test fun aVersionEightSymbolMatchesAnIndependentEncoder() {
        val qr = QrEncoder.encode("y".repeat(130))
        val drawn = (0 until qr.size).map { y -> (0 until qr.size).joinToString("") { x -> if (qr[x, y]) "1" else "0" } }
        assertEquals(versionEight, drawn)
    }

    private val versionEight = listOf(
        "1111111000110011011110011000001101011000101111111",
        "1000001000101010110100100101011001000111101000001",
        "1011101011001000000001111010100111110001101011101",
        "1011101010111011010100001100011100011101001011101",
        "1011101011010000000001111110011100011100001011101",
        "1000001010101101110100100011110010100110001000001",
        "1111111010101010101010101010101010101010101111111",
        "0000000010110011010000100010100111110011100000000",
        "1011111000001001010110111110011100011100101111100",
        "1110100101110110011101111100011100011100011101110",
        "0111111011001010011100001111110010100110010010011",
        "1111100000001110000010010010100111110011100110011",
        "0101011111010110101000111100011100011100111100100",
        "1000100101011010010110111100011100011100011101110",
        "1011111111000110110011100111110010100110010010011",
        "0011000100011100110110110011010000110011100110011",
        "0100111001011101000111011100100111111100111100100",
        "0101110011000101011101111101110010111100011101110",
        "1010111100001001100100000110101111000110010010011",
        "0101010000010010001010010110100111110011100110011",
        "1101111001110011101110111010011100011100111100100",
        "0111010011100111010101111110011100011100011101110",
        "0000111110110011111101111111110010100110111110011",
        "1100100010010101100010100010100111110011100010011",
        "0100101010100001100111101010011100011101101010100",
        "1001100011101101011100100010011100011100100011110",
        "0111111111010100100100111111110010100110111110011",
        "0110010011100110110010100000100111110010110010011",
        "1011101111010011110101001010011100011101100110100",
        "0100110000010010111001110100011100011101011101110",
        "1101011110011000010100100101110010100110111100011",
        "1111110010010111100001110110001101010010110010000",
        "0011001111111111001111010011011000011101100110101",
        "0000010011111011100101111100001101011101011101110",
        "0101101010100111110101011101011000000110111100011",
        "1011110001011110100010100110100111110010110010011",
        "1011001011100001110111010010011100011101100110100",
        "1000100110001001001101111100011100011101011101110",
        "0100011110010110010100111101110010100110111100011",
        "0111000110001000100010100110100111110010110010011",
        "1110001010110001000111111110011100011101111110100",
        "0000000011100111010101100010011100011100100011110",
        "1111111000100010010100101011110010100111101010011",
        "1000001010100001111011100010100111110011100010011",
        "1011101011101111111000111110011100011100111110100",
        "1011101010000110011110110000011100011100100111101",
        "1011101010100110100011111101110010100110011100000",
        "1000001000111101010110011001010000110010011100001",
        "1111111010111101100110000100100111111101110010111",
    )

    @Test fun textIsSentAsUtf8() {
        val text = "Ü"
        assertEquals(text, TinyQrReader.read(QrEncoder.encode(text)))
    }

    private fun bits(s: String) = BooleanArray(s.length) { s[it] == '1' }

    private fun readFormat(qr: QrMatrix): Pair<Int, Int> {
        val n = qr.size
        fun b(x: Int, y: Int) = if (qr[x, y]) 1 else 0
        var a = 0; var c = 0
        for (i in 0..14) {
            val first = when {
                i <= 5 -> b(8, i)
                i == 6 -> b(8, 7)
                i == 7 -> b(8, 8)
                i == 8 -> b(7, 8)
                else -> b(14 - i, 8)
            }
            val second = if (i <= 7) b(n - 1 - i, 8) else b(8, n - 15 + i)
            a = a or (first shl i)
            c = c or (second shl i)
        }
        return a to c
    }

    private val samples = listOf(
        "http://192.168.1.20:8642/#pair=12345678",
        "http://192.168.1.20:8642/#pair=00000000",
        "a",
        "HELLO WORLD",
        "x".repeat(60),
        "http://192.168.1.20:8642/".repeat(4),
        "z".repeat(200),
    )
}

/**
 * A reader for the tests only: it finds the mask from the format bits, walks the modules in the standard's zig-zag,
 * undoes the block interleaving and reads the byte-mode text. It does no error correction, so the symbol must be
 * exactly right. It works out the reserved areas itself rather than asking the encoder.
 */
private object TinyQrReader {
    private val blocks = mapOf( // version to (blocks of each data length), check bytes per block, at level M
        1 to (listOf(16) to 10), 2 to (listOf(28) to 16), 3 to (listOf(44) to 26), 4 to (listOf(32, 32) to 18),
        5 to (listOf(43, 43) to 24), 6 to (listOf(27, 27, 27, 27) to 16), 7 to (listOf(31, 31, 31, 31) to 18),
        8 to (listOf(38, 38, 39, 39) to 22), 9 to (listOf(36, 36, 36, 37, 37) to 22),
        10 to (listOf(43, 43, 43, 43, 44) to 26),
    )
    private val alignment = mapOf(
        1 to listOf(), 2 to listOf(6, 18), 3 to listOf(6, 22), 4 to listOf(6, 26), 5 to listOf(6, 30),
        6 to listOf(6, 34), 7 to listOf(6, 22, 38), 8 to listOf(6, 24, 42), 9 to listOf(6, 26, 46), 10 to listOf(6, 28, 50),
    )

    fun read(qr: QrMatrix): String {
        val n = qr.size
        val version = (n - 17) / 4
        // Format: the first copy, unmasked with 0x5412; level M is 00 in the top two data bits.
        var format = 0
        for (i in 0..5) format = format or ((if (qr[8, i]) 1 else 0) shl i)
        format = format or ((if (qr[8, 7]) 1 else 0) shl 6) or ((if (qr[8, 8]) 1 else 0) shl 7) or ((if (qr[7, 8]) 1 else 0) shl 8)
        for (i in 9..14) format = format or ((if (qr[14 - i, 8]) 1 else 0) shl i)
        val data = (format xor 0x5412) shr 10
        check(data shr 3 == 0) { "not level M" }
        val mask = data and 7

        val reserved = Array(n) { BooleanArray(n) }
        fun box(x0: Int, y0: Int, w: Int, h: Int) {
            for (y in y0 until y0 + h) for (x in x0 until x0 + w) if (x in 0 until n && y in 0 until n) reserved[y][x] = true
        }
        box(0, 0, 9, 9); box(n - 8, 0, 8, 9); box(0, n - 8, 9, 8)
        box(6, 0, 1, n); box(0, 6, n, 1)
        val centres = alignment.getValue(version)
        for (cy in centres) for (cx in centres) {
            val corner = (cx == 6 && cy == 6) || (cx == 6 && cy == centres.last()) || (cx == centres.last() && cy == 6)
            if (!corner) box(cx - 2, cy - 2, 5, 5)
        }
        if (version >= 7) { box(n - 11, 0, 3, 6); box(0, n - 11, 6, 3) }

        val bits = ArrayList<Boolean>()
        var right = n - 1
        var upward = true
        while (right > 0) {
            if (right == 6) right = 5
            for (k in 0 until n) {
                val y = if (upward) n - 1 - k else k
                for (x in intArrayOf(right, right - 1)) {
                    if (reserved[y][x]) continue
                    bits += qr[x, y] xor masked(mask, x, y)
                }
            }
            upward = !upward
            right -= 2
        }
        val (lengths, check) = blocks.getValue(version)
        val total = lengths.sum() + check * lengths.size
        val codewords = IntArray(total) { i -> (0 until 8).fold(0) { acc, b -> (acc shl 1) or (if (bits[i * 8 + b]) 1 else 0) } }
        // Undo the interleaving: data codewords go round the blocks in turn, skipping a short block's missing last one.
        val perBlock = lengths.map { ArrayList<Int>() }
        var at = 0
        for (i in 0 until lengths.max()) for ((b, len) in lengths.withIndex()) if (i < len) perBlock[b] += codewords[at++]
        val stream = perBlock.flatten()

        var pos = 0
        fun take(count: Int): Int {
            var v = 0
            repeat(count) { v = (v shl 1) or ((stream[pos / 8] shr (7 - pos % 8)) and 1); pos++ }
            return v
        }
        check(take(4) == 0b0100) { "not byte mode" }
        val length = take(if (version < 10) 8 else 16)
        return String(ByteArray(length) { take(8).toByte() }, Charsets.UTF_8)
    }

    private fun masked(mask: Int, x: Int, y: Int): Boolean = when (mask) {
        0 -> (y + x) % 2 == 0
        1 -> y % 2 == 0
        2 -> x % 3 == 0
        3 -> (y + x) % 3 == 0
        4 -> (y / 2 + x / 3) % 2 == 0
        5 -> (y * x) % 2 + (y * x) % 3 == 0
        6 -> ((y * x) % 2 + (y * x) % 3) % 2 == 0
        else -> ((y + x) % 2 + (y * x) % 3) % 2 == 0
    }
}
