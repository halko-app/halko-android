// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import tv.halko.app.data.sections.PlaceChoices

/** When the libraries loaded are a lot for the device, and what to tell the viewer. */
object LibraryLoad {
    const val TITLE = "Large libraries"

    /** Titles for each megabyte a device lets an app use: about 77,000 at 192 MB. */
    private const val TITLES_PER_MB = 400

    fun isLarge(titles: Int, memoryClassMb: Int): Boolean = titles > memoryClassMb * TITLES_PER_MB

    /**
     * Clearly under the line, not just dipping below it while a sync rewrites the catalogue: only then is the
     * viewer told about large libraries again if they grow back.
     */
    fun isWellUnder(titles: Int, memoryClassMb: Int): Boolean = titles < memoryClassMb * TITLES_PER_MB * 0.8

    /** What one title costs while a whole-catalogue read holds it and the merge and sort work on it. */
    const val BYTES_PER_ROW = 1_500L

    /** Left free for everything else the app is doing while a read runs. */
    private const val RESERVE_BYTES = 32L * 1_048_576

    fun bytesFor(rows: Long): Long = rows * BYTES_PER_ROW

    /**
     * Whether a read costing [costBytes] fits in what is left of the heap ([maxBytes] less [usedBytes]) with a
     * reserve to spare. When it doesn't, the read is skipped rather than risk running out of memory.
     */
    fun fits(costBytes: Long, maxBytes: Long, usedBytes: Long): Boolean =
        costBytes == 0L || costBytes <= maxBytes - usedBytes - RESERVE_BYTES

    /** What light mode says: Halko closed while loading, so some Home rows are off. */
    const val LIGHT_WARNING = "Halko closed while loading your libraries. Some Home rows are off. " +
        "Turn off libraries you don't browse on this device."

    /** Shown when the "All servers" tab is too big to merge here and the first server's library is shown instead. */
    const val ALL_SERVERS_TOO_BIG = "All servers is too big to show together on this device, so this is one server's " +
        "library. Choose another tab for the others."

    /** What the paused state says: starts kept closing, so Halko stopped reading the libraries. */
    const val PAUSED_WARNING = "Halko closed several times in a row while loading your libraries, so it has stopped " +
        "reading them. Try reading them again, rebuild Halko's copy of them, or turn off the ones you don't browse on this device."

    fun warning(titles: Int, television: Boolean, light: Boolean = false, paused: Boolean = false): String =
        if (paused) PAUSED_WARNING else if (light) LIGHT_WARNING else
            "Your servers hold ${PlaceChoices.titles(titles)}. On this ${if (television) "device" else "phone"} that can make " +
                "Halko slow or close unexpectedly. Turn off the libraries you don't browse here."
}
