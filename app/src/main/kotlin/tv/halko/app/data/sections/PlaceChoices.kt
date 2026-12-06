// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sections

import tv.halko.app.core.model.MediaType

/** How a library's place is shown and changed in settings, on the TV, the phone and the web configuration. */
object PlaceChoices {
    /** Every place, in the order OK steps through them. */
    val all: List<Placement> = listOf(Placement.Auto, Placement.Main) + RailSection.entries.map { Placement.In(it) } + Placement.Hidden + Placement.Off

    fun next(current: Placement): Placement = all[(all.indexOf(current) + 1) % all.size]

    /** Where the library shows: "Kids", "Movies", "Hidden"… */
    fun label(library: PlacedLibrary): String = name(library.resolved, library.library.type)

    /** Why it's there: Halko's reason when automatic, else the viewer's choice. */
    fun detail(library: PlacedLibrary): String {
        if (library.resolved == Placement.Off) return "Not loaded: saves memory and loading time"
        val why = if (library.chosen == Placement.Auto) "Automatic: ${library.reason.text}" else "Your choice"
        return library.titles?.let { "$why · ${titles(it)}" } ?: why
    }

    /** "1 title", "41,200 titles". */
    fun titles(count: Int): String = if (count == 1) "1 title" else "%,d titles".format(java.util.Locale.US, count)

    /** What each place means, for the note under a list of libraries. */
    const val NOTE = "OK changes a library's place. Automatic lets Halko choose from the library's name, its server " +
        "and what its titles are tagged with. A library in Kids, Anime, Sports, Foreign or Adults shows only in that " +
        "section of the side menu, not in Movies or TV Shows. Hidden keeps it out of browsing and Home. Off doesn't load it at all, which saves memory and loading time. " +
        "Search still finds titles in both."

    /** One place's name for a library of [type]. */
    fun name(place: Placement, type: MediaType): String = when (place) {
        Placement.Auto -> "Automatic"
        Placement.Main -> if (type == MediaType.SHOW) "TV Shows" else "Movies"
        Placement.Hidden -> "Hidden"
        Placement.Off -> "Off"
        is Placement.In -> place.section.label
    }

    /** [place] as an entry in a list of choices for [library]: Automatic says where it would put the library. */
    fun choiceName(place: Placement, library: PlacedLibrary): String =
        if (place == Placement.Auto) "Automatic · ${name(resolve(Placement.Auto, library.suggested), library.library.type)}"
        else name(place, library.library.type)

    /** Libraries the viewer hasn't reviewed yet (new since the last "Your libraries"). */
    fun unseen(libraries: List<PlacedLibrary>, seen: Set<String>): List<PlacedLibrary> = libraries.filter { it.key !in seen }

    fun nextMode(mode: SectionMode): SectionMode = SectionMode.entries[(mode.ordinal + 1) % SectionMode.entries.size]

    /** Whether [section] is in the side menu, and why. */
    fun sectionDetail(section: RailSection, mode: SectionMode, libraries: List<PlacedLibrary>): String = when (mode) {
        SectionMode.ALWAYS -> "Always in the side menu"
        SectionMode.OFF -> "Never in the side menu; its libraries stay out of Movies and TV Shows"
        SectionMode.AUTO -> libraries.filter { it.resolved == Placement.In(section) }.let { here ->
            when (here.size) {
                0 -> "Hidden until a library is placed here"
                1 -> "Showing: 1 library (${here[0].library.title})"
                else -> "Showing: ${here.size} libraries (${here.joinToString(", ") { it.library.title }})"
            }
        }
    }

    /** "Your libraries" opens from Home when libraries have arrived that the viewer hasn't reviewed; null = still loading. */
    fun reviewDue(libraries: List<PlacedLibrary>?, seen: Set<String>?, onHome: Boolean): Boolean =
        onHome && libraries != null && seen != null && unseen(libraries, seen).isNotEmpty()
}
