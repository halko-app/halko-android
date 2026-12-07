// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

/**
 * What the screens and the catalogue need from the start-up guard ([tv.halko.app.data.diagnostics.StartGuard]), kept
 * apart so they don't depend on it: whether this start is light, a way to say a read ran out of memory, and a way to
 * say the start got through loading.
 */
class HeapSafety(
    val light: () -> Boolean = { false },
    val memoryError: () -> Unit = {},
    val loaded: () -> Unit = {},
    /** The viewer chose to leave light mode. */
    val tryAgain: () -> Unit = {},
    /** Starts kept closing, so libraries are not read from the servers until the viewer rebuilds or tries again. */
    val paused: () -> Boolean = { false },
) {
    companion object {
        val NONE = HeapSafety()
    }
}
