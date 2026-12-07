// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sections

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import tv.halko.app.data.SourceRegistry
import tv.halko.app.data.attempt
import tv.halko.app.data.catalog.CatalogManager

/**
 * Every library of the active servers with its place, in server priority order: the viewer's choice, else
 * Halko's suggestion from the library's name, its server's hints and what the catalogue says it holds.
 */
@OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LibrarySections(
    registry: SourceRegistry,
    private val catalog: CatalogManager,
    places: LibraryPlaces,
    scope: CoroutineScope,
) {
    private val lastKnown = java.util.concurrent.ConcurrentHashMap<tv.halko.app.core.model.SourceId, List<tv.halko.app.core.model.Library>>()

    /** Suggestions only change with the libraries and the catalogue, so they're worked out apart from the choices. */
    private val suggested: Flow<List<Triple<tv.halko.app.core.model.Library, Suggestion, Int>>> =
        combine(registry.sources, catalog.revision.debounce { if (it == 0) 0L else SETTLE_MS }) { sources, _ -> sources }
            .mapLatest { sources ->
                coroutineScope {
                    // A server that doesn't answer keeps the libraries it last had, so its sections don't flicker away.
                    sources.map { s ->
                        async { attempt { s.libraries() }?.also { lastKnown[s.id] = it } ?: lastKnown[s.id].orEmpty() }
                    }.awaitAll().flatten()
                        .map { lib ->
                            async {
                                val suggestion = LibraryPlacer.explain(lib.title, lib.hint, catalog.libraryContents(lib.ref.source, lib.ref.itemId))
                                Triple(lib, suggestion, catalog.libraryCount(lib.ref.source, lib.ref.itemId))
                            }
                        }
                        .awaitAll()
                }
            }

    val libraries: StateFlow<List<PlacedLibrary>?> = combine(suggested, places.places) { libs, chosen ->
        // A library nothing else places goes where the viewer put a library of the same name on another server.
        // Only when every placed copy of that name agrees (and the name isn't empty), so the answer never depends on server order.
        val byName = libs.mapNotNull { (lib, _, _) ->
            (chosen[LibraryPlaces.keyOf(lib)] as? Placement.In)?.let { LibraryPlacer.sameNameKey(lib.title) to it.section }
        }.filter { it.first.isNotEmpty() }
            .groupBy({ it.first }, { it.second })
            .mapNotNull { (key, sections) -> sections.distinct().singleOrNull()?.let { key to it } }
            .toMap()
        libs.map { (lib, found, count) ->
            val place = chosen[LibraryPlaces.keyOf(lib)] ?: Placement.Auto
            val suggestion = if (found.section == null && place == Placement.Auto) {
                byName[LibraryPlacer.sameNameKey(lib.title)]?.let { Suggestion(it, PlaceReason.SAME_NAME) } ?: found
            } else found
            PlacedLibrary(lib, place, suggestion.section, resolve(place, suggestion.section), suggestion.reason, count.takeIf { it > 0 })
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(STOP_MS), null)

    /** The new side menu sections to show, in rail order. */
    val visible: Flow<List<RailSection>> = combine(libraries, places.sections) { libs, modes -> visibleSections(libs.orEmpty(), modes) }

    /** Libraries in [scope], in server priority order. */
    fun librariesIn(scope: LibraryScope): Flow<List<PlacedLibrary>?> = libraries.map { libs -> libs?.filter(scope::includes) }

    companion object {
        private const val SETTLE_MS = 3_000L
        private const val STOP_MS = 5_000L
    }
}
