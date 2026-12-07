// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaGroup
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Shelf
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.CalendarRepository
import tv.halko.app.data.SourceRegistry
import tv.halko.app.data.attempt
import tv.halko.app.data.catalog.CatalogManager
import tv.halko.app.data.catalog.MergedTitle
import tv.halko.app.data.sections.LibraryScope
import tv.halko.app.data.sections.PlacedLibrary
import tv.halko.app.data.settings.LibrarySection
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import tv.halko.app.provider.BrowseQuery
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/** A tab: the merged view across servers ([library] null) or one server library; [kind] is its server's type, for the logo. */
data class LibraryTab(val library: Library?, val label: String, val kind: String? = null, val server: String? = null)

data class LibraryUiState(
    val hasSources: Boolean = true,
    val tabs: List<LibraryTab> = emptyList(),
    val selected: Int = 0,
    val items: List<MediaItem> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false,
    val sort: SortChoice = SortMemory.DEFAULT,
    val filters: LibraryFilters = LibraryFilters(),
    /** Genres, decades and whether scores exist in the current tab (before filtering). */
    val facets: LibraryFacets = LibraryFacets(),
    /** False while a server tab is browsed live (not yet in the catalogue); only Unwatched and the server's own sorts work then. */
    val canFilter: Boolean = true,
    /** Merged tab: how many servers each title is on, by "source/id" of its primary copy. */
    val copies: Map<String, Int> = emptyMap(),
    /** Which view is showing: Recommended, Browse (the grid above), Collections, Playlists or Categories. */
    val section: LibrarySection = LibrarySection.RECOMMENDED,
    /** Recommended: the server's rows for one library, or rows Halko builds from the catalogue. */
    val shelves: List<Shelf> = emptyList(),
    /** Favourites: this library type's favourite titles on the servers shown. */
    val favourites: List<MediaItem> = emptyList(),
    /** Calendar: upcoming days, then recently aired. */
    val calendar: List<CalendarDay> = emptyList(),
    /** Collections or Playlists, depending on [section]. */
    val groups: List<MediaGroup> = emptyList(),
    val categories: List<Category> = emptyList(),
    val sectionLoading: Boolean = false,
    /** A short note under the tabs, such as why "All servers" is showing one server; cleared when a tab is chosen. */
    val notice: String? = null,
) {
    val unwatchedOnly: Boolean get() = filters.unwatchedOnly

    /** The A–Z bar only makes sense when the grid is in title order and holds the whole list. */
    val showJumpBar: Boolean get() = sort == SortChoice(LibrarySort.TITLE) && canFilter && items.size > JUMP_BAR_MIN

    /**
     * The sorts offered: from the catalogue, every one this tab has values for (and the one in use); only the
     * server's own while a tab is browsed live.
     */
    val sorts: List<LibrarySort>
        get() = LibrarySort.entries.filter { if (canFilter) it.has == null || it in facets.sorts || it == sort.sort else it.live }

    companion object {
        const val JUMP_BAR_MIN = 40
    }
}

/**
 * Movies, TV Shows or a side menu section ([scope]): an "All servers" tab merged from the local catalogue (titles on
 * several servers appear once), plus one tab per server library. Server tabs read the
 * catalogue too once it has synced them, so sorting and filtering are instant and local;
 * before that they page live from the server.
 */
@OptIn(kotlinx.coroutines.FlowPreview::class)
class LibraryViewModel(
    private val registry: SourceRegistry,
    private val catalog: CatalogManager,
    private val scope: LibraryScope,
    /** The libraries in [scope], in server priority order; null until known. */
    private val libraries: Flow<List<PlacedLibrary>?>,
    private val sourceName: (SourceId) -> String,
    /** The server type, drawn as its logo on library tabs. */
    private val sourceKind: (SourceId) -> String? = { null },
    private val defaultSection: suspend () -> LibrarySection = { LibrarySection.BROWSE },
    private val sorts: SortMemory = InMemorySortMemory(),
    private val calendarRepo: CalendarRepository? = null,
) : ViewModel() {

    /** "MOVIE/all" for the merged tab, "MOVIE/<server>/<library>" for one server library. */
    private fun sortKey(tab: LibraryTab?): String =
        "$scopeKey/" + (tab?.library?.ref?.let { "${it.source.value}/${it.itemId}" } ?: "all")

    /** "MOVIE" or "SHOW" as before sections existed (keeps saved sorts), "section:kids" for a section. */
    private val scopeKey = when (scope) {
        is LibraryScope.Type -> scope.type.name
        is LibraryScope.Section -> "section:${scope.section.code}"
    }
    private val types = scope.types

    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    private var cursor: String? = null
    private var endReached = false
    private var loadJob: Job? = null
    private var pageJob: Job? = null
    private var sectionJob: Job? = null

    /** Random's order, kept while browsing and changed when Random is picked again. */
    private var seed = System.nanoTime()

    init {
        viewModelScope.launch {
            _state.update { it.copy(section = defaultSection()) }
            // A sync or a run of changes reloads once it settles, not at every step.
            val changes = catalog.revision.withIndex().debounce { if (it.index == 0) 0L else SETTLE_MS }
            combine(registry.sources, libraries.filterNotNull(), changes) { sources, placed, _ -> sources to placed }.collectLatest { (sources, placed) ->
                val libraries = placed.map { it.library }
                val tabs = listOf(LibraryTab(null, "All servers")) + libraries.map { lib ->
                    LibraryTab(lib, lib.title, kind = sourceKind(lib.ref.source), server = sourceName(lib.ref.source))
                }
                val current = _state.value
                val selected = current.selected.coerceIn(0, tabs.lastIndex)
                _state.value = current.copy(
                    hasSources = sources.isNotEmpty(),
                    tabs = tabs,
                    selected = selected,
                    sort = sorts[sortKey(tabs.getOrNull(selected))],
                    filters = sorts.filters(sortKey(tabs.getOrNull(selected))),
                )
                load()
            }
        }
    }

    fun select(index: Int) {
        // Each tab keeps its own sort and filters.
        _state.update {
            val key = sortKey(it.tabs.getOrNull(index))
            it.copy(selected = index, items = emptyList(), filters = sorts.filters(key), sort = sorts[key], notice = null)
        }
        load()
    }

    fun selectSection(section: LibrarySection) {
        if (section == _state.value.section) return
        _state.update { it.copy(section = section, groups = emptyList()) }
        loadSection()
    }

    /** Categories › a genre: Browse, filtered to it. */
    fun openCategory(genre: String) {
        _state.update { it.copy(section = LibrarySection.BROWSE) }
        setGenre(genre)
    }

    /** Picks [sort]; picking the current one again turns it round, or shuffles Random again. */
    fun setSort(sort: LibrarySort) {
        val choice = _state.value.sort.choose(sort)
        sorts[currentKey()] = choice
        if (sort == LibrarySort.RANDOM) seed = System.nanoTime()
        _state.update { it.copy(sort = choice, items = emptyList()) }
        load()
    }

    fun setGenre(genre: String?) = setFilters { it.copy(genre = genre) }

    /** Applies filters picked in the Filters panel ([LibraryFilterRows]). */
    fun applyFilters(filters: LibraryFilters) = setFilters { filters }

    fun clearFilters() = setFilters { LibraryFilters() }

    private fun setFilters(change: (LibraryFilters) -> LibraryFilters) {
        val filters = change(_state.value.filters)
        sorts.setFilters(currentKey(), filters)
        _state.update { it.copy(filters = filters, items = emptyList()) }
        load()
    }

    private fun currentKey() = sortKey(_state.value.tabs.getOrNull(_state.value.selected))


    /** Loads the current tab again, keeping its sort and filters. */
    fun retry() = load()

    /** Marks one title watched or unwatched in what's on screen, without reloading (keeps the scroll position). */
    fun applyWatched(ref: tv.halko.app.core.model.MediaRef, watched: Boolean) {
        fun MediaItem.patched() = if (this.ref == ref) copy(watchState = watchState.copy(watched = watched, positionMs = 0)) else this
        _state.value = _state.value.let { s ->
            s.copy(
                items = s.items.map { it.patched() }.filter { it.ref != ref || s.filters.matches(it) },
                shelves = s.shelves.map { shelf -> shelf.copy(items = shelf.items.map { it.patched() }) },
            )
        }
    }

    private fun load() {
        loadJob?.cancel()
        pageJob?.cancel()
        cursor = null
        endReached = false
        val tab = _state.value.tabs.getOrNull(_state.value.selected)
        val library = tab?.library
        _state.update { it.copy(loading = true, failed = false) }
        loadSection()
        loadJob = viewModelScope.launch {
            val local: List<MediaItem>? = if (library == null) {
                val all = _state.value.tabs.mapNotNull { it.library }
                if (!catalog.canReadAll(all) && all.isNotEmpty()) {
                    // Too many titles to merge on this device: show the first server's library, paged from the server.
                    select(1)
                    _state.update { it.copy(notice = tv.halko.app.data.catalog.LibraryLoad.ALL_SERVERS_TOO_BIG) }
                    return@launch
                }
                val merged = catalog.mergedIn(_state.value.tabs.mapNotNull { it.library })
                _state.update { s -> s.copy(copies = merged.filter { m -> m.copies.size > 1 }.associate { m -> key(m.primary) to m.copies.size }) }
                merged.map(::combined)
            } else {
                catalog.library(library.ref.source, library.ref.itemId, library.type)
            }
            if (local == null) {
                _state.update { it.copy(canFilter = false, facets = LibraryFacets(), categories = emptyList()) }
                loadMore()
                return@launch
            }
            val s = _state.value
            val now = System.currentTimeMillis()
            val items = sortItems(local.filter { s.filters.matches(it, now) }, s.sort, seed)
            _state.update {
                it.copy(items = items, facets = LibraryFacets.of(local), categories = LibraryShelves.categories(local), canFilter = true, loading = false)
            }
            endReached = true
        }
    }

    /** Loads what the current section needs beyond the grid: rows, collections or playlists. */
    private fun loadSection() {
        sectionJob?.cancel()
        val s = _state.value
        val library = s.tabs.getOrNull(s.selected)?.library
        val libraries = if (library != null) listOf(library) else s.tabs.mapNotNull { it.library }
        val section = s.section
        if (section == LibrarySection.BROWSE || section == LibrarySection.CATEGORIES) return
        _state.update { it.copy(sectionLoading = true) }
        sectionJob = viewModelScope.launch {
            when (section) {
                LibrarySection.RECOMMENDED -> {
                    val shelves = recommended(library)
                    _state.update { it.copy(shelves = shelves, sectionLoading = false) }
                }
                LibrarySection.COLLECTIONS -> {
                    val groups = parallel(libraries) { lib -> registry[lib.ref.source]?.collections(lib.ref) }
                    _state.update { it.copy(groups = groups.sortedBy { g -> g.title.lowercase() }, sectionLoading = false) }
                }
                LibrarySection.FAVOURITES -> {
                    val sources = libraries.map { it.ref.source }.distinct()
                    val favourites = parallel(sources) { id ->
                        registry[id]?.takeIf { tv.halko.app.provider.MediaSource.Capability.FAVOURITES in it.capabilities }?.favourites()
                    }.filter { it.type in types }
                    _state.update { it.copy(favourites = favourites, sectionLoading = false) }
                }
                LibrarySection.CALENDAR -> {
                    val sources = libraries.map { it.ref.source }.toSet()
                    val today = LocalDate.now()
                    val entries = attempt { calendarRepo?.entries(today.minusDays(CalendarDay.PAST_DAYS), today.plusDays(CalendarDay.AHEAD_DAYS), sources) }.orEmpty()
                        .filter { e -> if (e.item.type == MediaType.MOVIE) MediaType.MOVIE in types else MediaType.SHOW in types }
                        .let { all -> tv.halko.app.data.CalendarScope.within(all, libraries.flatMap { lib -> catalog.library(lib.ref.source, lib.ref.itemId, lib.type).orEmpty() }) }
                    _state.update { it.copy(calendar = CalendarDay.group(entries, today), sectionLoading = false) }
                }
                LibrarySection.PLAYLISTS -> {
                    val groups = parallel(libraries.map { it.ref.source }.distinct()) { id -> registry[id]?.playlists() }
                    _state.update { it.copy(groups = groups, sectionLoading = false) }
                }
            }
        }
    }

    /** One library: the server's own rows, else rows built from the catalogue. All servers: built rows plus server picks. */
    private suspend fun recommended(library: Library?): List<Shelf> {
        if (library != null) {
            val server = registry[library.ref.source]?.let { src -> attempt { src.shelves(library.ref) } }.orEmpty()
            if (server.isNotEmpty()) return server
            return hydrated(LibraryShelves.local(catalog.library(library.ref.source, library.ref.itemId, library.type).orEmpty()))
        }
        // The servers' picks are drawn from everything they hold, so a section (Kids, Sport…) leaves them out.
        val picks = if (scope is LibraryScope.Section) emptyList() else parallel(registry.sources.value) { src -> src.recommended() }
            .filter { it.type in types }
            .distinctBy { it.externalIds.imdb ?: it.externalIds.tmdb?.toString() ?: key(it) }
        val built = hydrated(LibraryShelves.local(catalog.mergedIn(_state.value.tabs.mapNotNull { it.library }).map(::combined)))
        val continueRow = built.filter { it.id == "continue" }
        val pickRow = listOfNotNull(picks.takeIf { it.isNotEmpty() }?.let { Shelf("picks", "Recommended for you", it.take(LibraryShelves.ROW_SIZE)) })
        return continueRow + pickRow + (built - continueRow.toSet())
    }

    private suspend fun hydrated(shelves: List<Shelf>): List<Shelf> = shelves.map { it.copy(items = catalog.hydrate(it.items)) }

    /** Runs [load] for each input at once; failures count as empty. */
    private suspend fun <T, R> parallel(inputs: List<T>, load: suspend (T) -> List<R>?): List<R> = coroutineScope {
        inputs.map { input -> async { attempt { load(input) }.orEmpty() } }.awaitAll().flatten()
    }

    /** Next page of a server library that isn't in the catalogue yet (server-side sort and unwatched filter). */
    fun loadMore() {
        if (endReached || pageJob?.isActive == true || _state.value.canFilter) return
        val s = _state.value
        val library = s.tabs.getOrNull(s.selected)?.library ?: return
        _state.update { it.copy(loading = true) }
        pageJob = viewModelScope.launch {
            // The server sorts a tab browsed live; the other sorts need the catalogue, so they fall back to the default.
            val choice = s.sort.takeIf { it.sort.live } ?: SortMemory.DEFAULT
            val query = BrowseQuery(
                sort = when (choice.sort) {
                    LibrarySort.TITLE -> BrowseQuery.Sort.TITLE
                    LibrarySort.ADDED -> BrowseQuery.Sort.ADDED
                    LibrarySort.RATING -> BrowseQuery.Sort.RATING
                    else -> BrowseQuery.Sort.RELEASED
                },
                descending = (choice.sort != LibrarySort.TITLE) != choice.reversed,
                unwatchedOnly = s.filters.unwatchedOnly,
            )
            val source = registry[library.ref.source]
            val page = source?.let { src -> attempt { src.browse(library.ref, query, cursor) } }
            if (page == null) {
                endReached = true
                _state.update { it.copy(loading = false, failed = true) }
                return@launch
            }
            cursor = page.nextCursor
            endReached = page.nextCursor == null
            _state.update { it.copy(items = it.items + page.items, loading = false) }
        }
    }

    companion object {
        private const val SETTLE_MS = 1_500L

        fun key(item: MediaItem) = "${item.ref.source.value}/${item.ref.itemId}"

        /** Worst to best, for picking a merged title's resolution badge. */
        private val RESOLUTION_ORDER = listOf("SD", "720p", "1080p", "4K")

        /** A merged title as one card: watched when any copy is, every copy's genres, the best score. */
        fun combined(m: MergedTitle): MediaItem = if (m.copies.size == 1 && m.copies.first() === m.primary) m.primary else m.primary.copy(
            watchState = m.primary.watchState.copy(watched = m.watched),
            genres = m.copies.flatMap { it.genres }.distinctBy { it.lowercase() },
            rating = m.copies.mapNotNull { it.rating }.maxOrNull(),
            ratings = m.copies.flatMap { it.ratings }.groupBy { it.source }.map { (_, rs) -> rs.maxBy { it.value } },
            resolution = m.copies.mapNotNull { it.resolution }.maxByOrNull { RESOLUTION_ORDER.indexOf(it) },
            addedAtEpochMs = m.addedAt.takeIf { it > 0 } ?: m.primary.addedAtEpochMs,
            bitrateKbps = m.copies.mapNotNull { it.bitrateKbps }.maxOrNull(),
        )

        /**
         * Items arrive in sort-title order from the catalogue; other orders are applied here, keeping title order
         * among equals. Titles without the value sorted on stay last whichever way round.
         */
        fun sortItems(items: List<MediaItem>, choice: SortChoice, seed: Long = 0): List<MediaItem> {
            fun <T : Comparable<T>> by(value: (MediaItem) -> T?): List<MediaItem> {
                val (known, unknown) = items.partition { value(it) != null }
                val sorted = if (choice.reversed) known.sortedBy { value(it) } else known.sortedByDescending { value(it) }
                return sorted + unknown
            }
            return when (choice.sort) {
                LibrarySort.TITLE -> if (choice.reversed) items.reversed() else items
                LibrarySort.YEAR -> by { it.year }
                LibrarySort.ADDED -> by { it.addedAtEpochMs }
                LibrarySort.RATING -> by { it.rating }
                LibrarySort.CRITIC -> by { it.criticScore }
                LibrarySort.RUNTIME -> by { it.watchState.durationMs }
                LibrarySort.BITRATE -> by { it.bitrateKbps }
                LibrarySort.UNWATCHED -> by { it.episodesLeft }
                LibrarySort.RANDOM -> items.shuffled(java.util.Random(seed))
            }
        }
    }
}
