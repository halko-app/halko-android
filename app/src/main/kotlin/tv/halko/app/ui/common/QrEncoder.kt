// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

/** A drawn QR code: [size] × [size] modules, true for dark. [get] takes the column, then the row. */
class QrMatrix internal constructor(val version: Int, val mask: Int, private val modules: Array<BooleanArray>) {
    val size: Int get() = modules.size
    operator fun get(x: Int, y: Int): Boolean = modules[y][x]
}

/**
 * Makes QR codes for short text such as a set-up address, written from ISO/IEC 18004: byte mode (UTF-8), error
 * correction level M, versions 1 to 10 (up to 213 bytes), and the mask with the lowest penalty. That narrow slice is
 * all the app needs, so the app carries no barcode library.
 */
object QrEncoder {
    private const val MAX_VERSION = 10

    /** Data codewords per block and check codewords per block at level M, by version. */
    private val blocks: Array<Pair<IntArray, Int>> = arrayOf(
        intArrayOf(16) to 10, intArrayOf(28) to 16, intArrayOf(44) to 26, intArrayOf(32, 32) to 18,
        intArrayOf(43, 43) to 24, intArrayOf(27, 27, 27, 27) to 16, intArrayOf(31, 31, 31, 31) to 18,
        intArrayOf(38, 38, 39, 39) to 22, intArrayOf(36, 36, 36, 37, 37) to 22, intArrayOf(43, 43, 43, 43, 44) to 26,
    )

    /** Centres of the alignment patterns, by version. */
    private val alignment: Array<IntArray> = arrayOf(
        intArrayOf(), intArrayOf(6, 18), intArrayOf(6, 22), intArrayOf(6, 26), intArrayOf(6, 30),
        intArrayOf(6, 34), intArrayOf(6, 22, 38), intArrayOf(6, 24, 42), intArrayOf(6, 26, 46), intArrayOf(6, 28, 50),
    )

    /** Encodes [text]; throws [IllegalArgumentException] when it is longer than version 10 holds. */
    fun encode(text: String, forceMask: Int? = null): QrMatrix {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val version = (1..MAX_VERSION).firstOrNull { v -> 4 + countBits(v) + bytes.size * 8 <= dataCodewords(v) * 8 }
            ?: throw IllegalArgumentException("Too long for a QR code: ${bytes.size} bytes")
        val codewords = interleave(version, dataStream(version, bytes))
        val masks = forceMask?.let { listOf(it) } ?: (0..7).toList()
        return masks.map { draw(version, it, codewords) }.minBy(::penalty) // first of equals: the lowest mask
    }

    private fun countBits(version: Int) = if (version < 10) 8 else 16
    private fun dataCodewords(version: Int) = blocks[version - 1].first.sum()

    /** Mode, length, the bytes, the terminator, then padding to fill the version's data codewords. */
    private fun dataStream(version: Int, bytes: ByteArray): IntArray {
        val capacity = dataCodewords(version) * 8
        val bits = ArrayList<Boolean>(capacity)
        fun put(value: Int, count: Int) { for (i in count - 1 downTo 0) bits += (value shr i) and 1 == 1 }
        put(0b0100, 4)
        put(bytes.size, countBits(version))
        bytes.forEach { put(it.toInt() and 0xFF, 8) }
        put(0, minOf(4, capacity - bits.size))
        while (bits.size % 8 != 0) bits += false
        val out = IntArray(capacity / 8)
        for (i in 0 until bits.size / 8) out[i] = (0 until 8).fold(0) { acc, b -> (acc shl 1) or (if (bits[i * 8 + b]) 1 else 0) }
        for (i in bits.size / 8 until out.size) out[i] = if ((i - bits.size / 8) % 2 == 0) 0xEC else 0x11
        return out
    }

    /** Splits the data into blocks, adds each block's check bytes, and interleaves them as the standard lays out. */
    private fun interleave(version: Int, data: IntArray): IntArray {
        val (lengths, check) = blocks[version - 1]
        var at = 0
        val dataBlocks = lengths.map { len -> data.copyOfRange(at, at + len).also { at += len } }
        val checkBlocks = dataBlocks.map { checkBytes(it, check) }
        val out = ArrayList<Int>(data.size + check * lengths.size)
        for (i in 0 until lengths.max()) dataBlocks.forEach { if (i < it.size) out += it[i] }
        for (i in 0 until check) checkBlocks.forEach { out += it[i] }
        return out.toIntArray()
    }

    // ---- Reed–Solomon over GF(256), polynomial 0x11D -----------------------------------------------

    private val exp = IntArray(512)
    private val log = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            exp[i] = x; log[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) exp[i] = exp[i - 255]
    }

    private fun mul(a: Int, b: Int) = if (a == 0 || b == 0) 0 else exp[log[a] + log[b]]

    /** The [count] check codewords for [data]: the remainder after dividing by the generator polynomial. */
    internal fun checkBytes(data: IntArray, count: Int): IntArray {
        // Generator: (x − α⁰)(x − α¹)…(x − α^(count−1)), highest power first, leading 1 left out.
        var gen = intArrayOf(1)
        for (i in 0 until count) {
            val next = IntArray(gen.size + 1)
            for (j in gen.indices) {
                next[j] = next[j] xor gen[j]
                next[j + 1] = next[j + 1] xor mul(gen[j], exp[i])
            }
            gen = next
        }
        val rem = IntArray(count)
        for (d in data) {
            val factor = d xor rem[0]
            System.arraycopy(rem, 1, rem, 0, count - 1)
            rem[count - 1] = 0
            for (j in 0 until count) rem[j] = rem[j] xor mul(gen[j + 1], factor)
        }
        return rem
    }

    // ---- format and version information ------------------------------------------------------------

    /** The 15 format bits for level M (00) and [mask]: a BCH(15, 5) code, then XOR 0x5412. */
    internal fun formatBits(mask: Int): Int {
        val data = (0b00 shl 3) or mask
        var rem = data shl 10
        for (i in 14 downTo 10) if ((rem shr i) and 1 == 1) rem = rem xor (0x537 shl (i - 10))
        return ((data shl 10) or rem) xor 0x5412
    }

    /** The 18 version bits for versions 7 and up: a BCH(18, 6) code. */
    internal fun versionBits(version: Int): Int {
        var rem = version shl 12
        for (i in 17 downTo 12) if ((rem shr i) and 1 == 1) rem = rem xor (0x1F25 shl (i - 12))
        return (version shl 12) or rem
    }

    // ---- drawing --------------------------------------------------------------------------------------

    private fun draw(version: Int, mask: Int, codewords: IntArray): QrMatrix {
        val n = 17 + 4 * version
        val dark = Array(n) { BooleanArray(n) }
        val fixed = Array(n) { BooleanArray(n) }
        fun set(x: Int, y: Int, on: Boolean) { dark[y][x] = on; fixed[y][x] = true }

        for (i in 0 until n) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
        for ((cx, cy) in listOf(3 to 3, n - 4 to 3, 3 to n - 4)) {
            for (dy in -4..4) for (dx in -4..4) {
                val x = cx + dx; val y = cy + dy
                if (x !in 0 until n || y !in 0 until n) continue
                val ring = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                set(x, y, ring != 2 && ring != 4)
            }
        }
        val centres = alignment[version - 1]
        for (cy in centres) for (cx in centres) {
            val last = centres.last()
            if ((cx == 6 && cy == 6) || (cx == 6 && cy == last) || (cx == last && cy == 6)) continue // under a finder
            for (dy in -2..2) for (dx in -2..2) set(cx + dx, cy + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
        }
        // Reserve the format areas (filled once the mask is known) and draw the dark module.
        val format = formatBits(mask)
        drawFormat(format, n, ::set)
        set(8, n - 8, true)
        if (version >= 7) {
            val bits = versionBits(version)
            for (i in 0 until 18) {
                val on = (bits shr i) and 1 == 1
                val a = n - 11 + i % 3; val b = i / 3
                set(a, b, on); set(b, a, on)
            }
        }

        // The codewords, most significant bit first, in two-column strips from the right, up then down.
        var bit = 0
        val total = codewords.size * 8
        var right = n - 1
        var upward = true
        while (right > 0) {
            if (right == 6) right = 5
            for (k in 0 until n) {
                val y = if (upward) n - 1 - k else k
                for (x in intArrayOf(right, right - 1)) {
                    if (fixed[y][x]) continue
                    val on = bit < total && (codewords[bit / 8] shr (7 - bit % 8)) and 1 == 1
                    bit++
                    dark[y][x] = on xor masked(mask, x, y)
                }
            }
            upward = !upward
            right -= 2
        }
        return QrMatrix(version, mask, dark)
    }

    private fun drawFormat(bits: Int, n: Int, set: (Int, Int, Boolean) -> Unit) {
        fun bit(i: Int) = (bits shr i) and 1 == 1
        for (i in 0..5) set(8, i, bit(i))
        set(8, 7, bit(6)); set(8, 8, bit(7)); set(7, 8, bit(8))
        for (i in 9..14) set(14 - i, 8, bit(i))
        for (i in 0..7) set(n - 1 - i, 8, bit(i))
        for (i in 8..14) set(8, n - 15 + i, bit(i))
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

    // ---- penalty, to pick the mask ------------------------------------------------------------------

    internal fun penalty(qr: QrMatrix): Int {
        val n = qr.size
        var score = 0
        var darkCount = 0
        for (i in 0 until n) {
            val row = BooleanArray(n) { qr[it, i] }
            val column = BooleanArray(n) { qr[i, it] }
            score += runPenalty(row) + runPenalty(column) + finderLikePenalty(row) + finderLikePenalty(column)
            darkCount += row.count { it }
        }
        for (y in 0 until n - 1) for (x in 0 until n - 1) {
            val c = qr[x, y]
            if (qr[x + 1, y] == c && qr[x, y + 1] == c && qr[x + 1, y + 1] == c) score += 3
        }
        return score + balancePenalty(darkCount, n * n)
    }

    /** Rule 1: each run of five or more modules of one colour scores 3, plus 1 for each module past five. */
    internal fun runPenalty(line: BooleanArray): Int {
        var score = 0
        var run = 1
        for (i in 1..line.size) {
            if (i < line.size && line[i] == line[i - 1]) { run++; continue }
            if (run >= 5) score += run - 2
            run = 1
        }
        return score
    }

    /** Rule 3: dark-light-dark-dark-dark-light-dark with four light modules on either side scores 40. */
    internal fun finderLikePenalty(line: BooleanArray): Int {
        val core = booleanArrayOf(true, false, true, true, true, false, true)
        var score = 0
        for (i in 0..line.size - 11) {
            val before = (0 until 4).all { !line[i + it] } && (0 until 7).all { line[i + 4 + it] == core[it] }
            val after = (0 until 7).all { line[i + it] == core[it] } && (7 until 11).all { !line[i + it] }
            if (before) score += 40
            if (after) score += 40
        }
        return score
    }

    /** Rule 4: 10 for each full 5 % that the share of dark modules is away from half. */
    internal fun balancePenalty(dark: Int, total: Int): Int = (kotlin.math.abs(dark * 20 - total * 10) / total) * 10
}
