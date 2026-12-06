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

    fun warning(titles: Int, television: Boolean): String =
        "Your servers hold ${PlaceChoices.titles(titles)}. On this ${if (television) "device" else "phone"} that can make " +
            "Halko slow or close unexpectedly. Turn off the libraries you don't browse here."
}
