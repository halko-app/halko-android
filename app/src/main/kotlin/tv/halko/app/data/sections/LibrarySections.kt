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
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.withPermit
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
    /** The suggestions as last worked out, used at start-up until they have been worked out again. */
    private val saved: SavedSuggestions? = null,
) {
    /** The profiles whose suggestions have been worked out this run: until then, a profile's saved copy is offered first. */
    private val worked = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** What was last saved for each profile, without the title counts: a change of counts alone isn't saved. */
    private val savedShape = java.util.concurrent.ConcurrentHashMap<String, String>()

    private val reads = kotlinx.coroutines.sync.Semaphore(PARALLEL_READS)
    private val lastKnown = java.util.concurrent.ConcurrentHashMap<tv.halko.app.core.model.SourceId, List<tv.halko.app.core.model.Library>>()

    /** Suggestions only change with the libraries and the catalogue, so they're worked out apart from the choices. */
    private val suggested: Flow<Pair<List<Triple<tv.halko.app.core.model.Library, Suggestion, Int>>, Boolean>> =
        combine(registry.sources, catalog.revision.debounce { if (it == 0) 0L else SETTLE_MS }) { sources, _ -> sources }
            .transformLatest { sources ->
                // The saved copy first (marked as such), for the servers in use, and the libraries a server that doesn't
                // answer had last time.
                val profile = places.activeProfile()
                if (saved != null && profile !in worked && sources.isNotEmpty()) {
                    val ids = sources.map { it.id }.toSet()
                    val copy = tv.halko.app.provider.runCatchingCancellable { saved.read(profile) }.getOrNull().orEmpty().filter { it.first.ref.source in ids }
                    copy.groupBy { it.first.ref.source }.forEach { (id, libs) -> lastKnown.putIfAbsent(id, libs.map { it.first }) }
                    if (copy.isNotEmpty()) emit(copy to true)
                }
                val fresh = tv.halko.app.data.diagnostics.StartTiming.timed({ "sections: suggestions" }) { coroutineScope {
                    // A server that doesn't answer keeps the libraries it last had, so its sections don't flicker away.
                    sources.map { s ->
                        async { attempt { s.libraries() }?.also { lastKnown[s.id] = it } ?: lastKnown[s.id].orEmpty() }
                    }.awaitAll().flatten()
                        .map { lib ->
                            async {
                                // A few libraries at a time: each reads its whole library, and all at once they held every
                                // database connection while Home waited for a small lookup of its own.
                                reads.withPermit {
                                    val suggestion = LibraryPlacer.explain(lib.title, lib.hint, catalog.libraryContents(lib.ref.source, lib.ref.itemId))
                                    Triple(lib, suggestion, catalog.libraryCount(lib.ref.source, lib.ref.itemId))
                                }
                            }
                        }
                        .awaitAll()
                } }
                worked += profile
                emit(fresh to false)
                val shape = SavedSuggestions.encode(fresh.map { (lib, s, _) -> Triple(lib, s, 0) })
                if (saved != null && savedShape.put(profile, shape) != shape) {
                    tv.halko.app.provider.runCatchingCancellable { saved.write(profile, fresh) }
                }
            }

    /** The libraries with their places, and whether they come from the saved copy. */
    private class Placed(val libraries: List<PlacedLibrary>, val fromSaved: Boolean)

    private val placed: StateFlow<Placed?> = combine(suggested, places.places) { (libs, fromSaved), chosen ->
        // A library nothing else places goes where the viewer put a library of the same name on another server.
        // Only when every placed copy of that name agrees, so the answer never depends on server order (see sameNamePlaces).
        val byName = LibraryPlacer.sameNamePlaces(
            libs.mapNotNull { (lib, _, _) -> (chosen[LibraryPlaces.keyOf(lib)] as? Placement.In)?.let { lib.title to it.section } },
        )
        libs.map { (lib, found, count) ->
            val place = chosen[LibraryPlaces.keyOf(lib)] ?: Placement.Auto
            val suggestion = if (found.section == null && place == Placement.Auto) {
                byName[LibraryPlacer.sameNameKey(lib.title)]?.let { Suggestion(it, PlaceReason.SAME_NAME) } ?: found
            } else found
            PlacedLibrary(lib, place, suggestion.section, resolve(place, suggestion.section), suggestion.reason, count.takeIf { it > 0 })
        }.let { Placed(it, fromSaved) }
    }.stateIn(scope, SharingStarted.WhileSubscribed(STOP_MS), null)

    /** The libraries with their places as they are now, read from what Home keeps up to date ([forHome]). */
    fun placedNow(): List<PlacedLibrary>? = placed.value?.libraries

    /**
     * The libraries with their places once worked out this run: null while only the saved copy is known, since a library
     * new since then would be missing from what is left out (smart lists, trailers, the web set-up).
     */
    val libraries: StateFlow<List<PlacedLibrary>?> = placed.map { p -> p?.takeUnless { it.fromSaved }?.libraries }
        .stateIn(scope, SharingStarted.WhileSubscribed(STOP_MS), null)

    /**
     * The libraries with their places, the saved copy included: for what a section holds, where a library new since the
     * copy is only missing for a moment, never shown in the wrong place.
     */
    private val placedSoFar: Flow<List<PlacedLibrary>?> = placed.map { it?.libraries }

    /**
     * For Home: the libraries outside Movies and TV Shows, and, while the places come from the saved copy, the libraries
     * it holds ("server/library"); a library outside those is new since then, and its place isn't known yet.
     */
    val forHome: Flow<tv.halko.app.ui.home.LibraryPlacesForHome> = placed.map { p ->
        tv.halko.app.ui.home.LibraryPlacesForHome(outsideMain(p?.libraries), p?.takeIf { it.fromSaved }?.libraries?.mapTo(HashSet()) { it.key })
    }

    /** The new side menu sections to show, in rail order. */
    val visible: Flow<List<RailSection>> = combine(placedSoFar, places.sections) { libs, modes -> visibleSections(libs.orEmpty(), modes) }

    /** Libraries in [scope], in server priority order. */
    fun librariesIn(scope: LibraryScope): Flow<List<PlacedLibrary>?> = placedSoFar.map { libs -> libs?.filter(scope::includes) }

    /** [outsideMain] as soon as the places are known, waiting a few seconds; null when they aren't known by then. */
    suspend fun outsideMainNow(): Set<String>? =
        kotlinx.coroutines.withTimeoutOrNull(KNOWN_WAIT_MS) { libraries.filterNotNull().first() }?.let { outsideMain(it) }

    companion object {
        private const val SETTLE_MS = 3_000L
        /** How many libraries' contents are read at once for the suggestions. */
        private const val PARALLEL_READS = 2
        private const val STOP_MS = 5_000L
        private const val KNOWN_WAIT_MS = 5_000L

        /**
         * The libraries ("server/library") outside Movies and TV Shows: Hidden, Off and every other section. Home's rows,
         * smart lists and cinema trailers leave them out. Null while the places aren't known.
         */
        fun outsideMain(libraries: List<PlacedLibrary>?): Set<String>? =
            libraries?.filter { it.resolved != Placement.Main }?.mapTo(HashSet()) { it.key }
    }
}
