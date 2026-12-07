// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import java.io.InputStream

/** Whole numbers written as text and joined with commas ("12,-7,3"), as SQLite's group_concat gives them. */
object NumberList {
    fun read(input: InputStream): LongArray {
        var out = LongArray(1024)
        var n = 0
        var value = 0L
        var negative = false
        var digits = false
        fun end() {
            if (!digits) return
            if (n == out.size) out = out.copyOf(n * 2)
            out[n++] = if (negative) -value else value
            value = 0L
            negative = false
            digits = false
        }
        while (true) {
            val b = input.read()
            when {
                b < 0 -> break
                b in '0'.code..'9'.code -> { value = value * 10 + (b - '0'.code); digits = true }
                b == '-'.code -> negative = true
                else -> end()
            }
        }
        end()
        return out.copyOf(n)
    }
}
