// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sections

/** The library sections of the side menu below TV Shows, in rail order. */
enum class RailSection(val label: String) {
    KIDS("Kids"),
    ANIME("Anime"),
    SPORT("Sports"),
    FOREIGN("Foreign"),
    ADULT("Adults"),
    ;

    val code: String get() = name.lowercase()
}

/** Where a library goes: chosen automatically, Movies or TV Shows by its type, a section, nowhere, or not loaded. */
sealed interface Placement {
    val code: String

    data object Auto : Placement { override val code = "auto" }
    /** Movies or TV Shows, whichever the library's type is. */
    data object Main : Placement { override val code = "main" }
    data object Hidden : Placement { override val code = "hidden" }
    /** Not loaded at all: nothing of it is read into the catalogue. */
    data object Off : Placement { override val code = "off" }
    data class In(val section: RailSection) : Placement { override val code: String get() = section.code }

    companion object {
        fun decode(code: String?): Placement = when (code) {
            "main" -> Main
            "hidden" -> Hidden
            "off" -> Off
            else -> RailSection.entries.firstOrNull { it.code == code }?.let(::In) ?: Auto
        }
    }
}

/** A section's visibility: Automatic (when a library is in it), Always show, or Off. */
enum class SectionMode(val label: String) {
    AUTO("Automatic"),
    ALWAYS("Always show"),
    OFF("Off"),
}
