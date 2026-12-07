// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import tv.halko.app.data.sections.PlaceChoices

/** When the libraries loaded are a lot, and what to tell the viewer. */
object LibraryLoad {
    const val TITLE = "Large libraries"

    /**
     * Past this many titles a first read takes a long time and the copy kept on the device grows large (about 1.6 KB a
     * title). Memory no longer depends on it: screens read the titles they show, a page at a time.
     */
    private const val LARGE = 250_000

    fun isLarge(titles: Int): Boolean = titles > LARGE

    /**
     * Clearly under the line, not just dipping below it while a sync rewrites the catalogue: only then is the
     * viewer told about large libraries again if they grow back.
     */
    fun isWellUnder(titles: Int): Boolean = titles < LARGE * 0.8

    /** What light mode says: Halko closed while loading, so some Home rows are off. */
    const val LIGHT_WARNING = "Halko closed while loading your libraries. Some Home rows are off. " +
        "Turn off libraries you don't browse on this device."

    /** What the paused state says: starts kept closing, so Halko stopped reading the libraries. */
    const val PAUSED_WARNING = "Halko closed several times in a row while loading your libraries, so it has stopped " +
        "reading them. Try reading them again, rebuild Halko's copy of them, or turn off the ones you don't browse on this device."

    fun warning(titles: Int, television: Boolean, light: Boolean = false, paused: Boolean = false): String =
        if (paused) PAUSED_WARNING else if (light) LIGHT_WARNING else
            "Your servers hold ${PlaceChoices.titles(titles)}. Reading them all takes a long time, and Halko's copy of them " +
                "uses a lot of storage on this ${if (television) "device" else "phone"}. Turn off the libraries you don't browse here."
}
