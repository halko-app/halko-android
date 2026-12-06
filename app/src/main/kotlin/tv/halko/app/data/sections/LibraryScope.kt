// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sections

import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaType

/** A library with the place the viewer chose, Halko's suggestion, and where it ends up. */
data class PlacedLibrary(
    val library: Library,
    val chosen: Placement,
    val suggested: RailSection?,
    /** Main, Hidden, Off or In(section); never Auto. */
    val resolved: Placement,
    /** Why Halko suggested [suggested]. */
    val reason: PlaceReason = PlaceReason.NONE,
    /** How many titles the catalogue holds for it; null when it holds none. */
    val titles: Int? = null,
) {
    val key: String get() = LibraryPlaces.keyOf(library)
}

/** Where a library ends up: an Automatic place follows the suggestion, or Movies / TV Shows without one. */
fun resolve(chosen: Placement, suggested: RailSection?): Placement =
    if (chosen == Placement.Auto) suggested?.let { Placement.In(it) } ?: Placement.Main else chosen

/** What a browsing screen shows: Movies or TV Shows, or one side menu section (films and shows together). */
sealed interface LibraryScope {
    val types: Set<MediaType>

    fun includes(placed: PlacedLibrary): Boolean

    /** [withSections]: for screens without side menu sections (the phone), libraries placed in one stay here too. */
    data class Type(val type: MediaType, val withSections: Boolean = false) : LibraryScope {
        override val types: Set<MediaType> get() = setOf(type)
        override fun includes(placed: PlacedLibrary) = placed.library.type == type &&
            (placed.resolved == Placement.Main || (withSections && placed.resolved is Placement.In))
    }

    data class Section(val section: RailSection) : LibraryScope {
        override val types: Set<MediaType> get() = setOf(MediaType.MOVIE, MediaType.SHOW)
        override fun includes(placed: PlacedLibrary) = placed.resolved == Placement.In(section)
    }
}

/** The sections the side menu shows, in order: those holding a library, plus Always show, minus Off. */
fun visibleSections(libraries: List<PlacedLibrary>, modes: Map<RailSection, SectionMode>): List<RailSection> =
    RailSection.entries.filter { s ->
        when (modes[s] ?: SectionMode.AUTO) {
            SectionMode.ALWAYS -> true
            SectionMode.OFF -> false
            SectionMode.AUTO -> libraries.any { it.resolved == Placement.In(s) }
        }
    }
