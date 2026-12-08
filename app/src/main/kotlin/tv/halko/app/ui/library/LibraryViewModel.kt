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
import kotlinx.coroutines.flow.first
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
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/** A tab: the merged view across servers ([library] null) or one server library; [kind] is its server's type, for the logo. */
data class LibraryTab(val library: Library?, val label: String, val kind: String? = null, val server: String? = null) {
    companion object {
        /**
         * Where the tab chosen at [selected] in [before] is in [after]: found by its library, so tabs arriving or going
         * before it don't move the choice to another library. A library that has gone goes back to All servers.
         */
        fun selectedAfter(before: List<LibraryTab>, selected: Int, after: List<LibraryTab>): Int {
            val ref = before.getOrNull(selected)?.library?.ref ?: return 0
            return after.indexOfFirst { it.library?.ref == ref }.coerceAtLeast(0)
        }
    }
}

data class LibraryUiState(
    val hasSources: Boolean = true,
    val tabs: List<LibraryTab> = emptyList(),
    val selected: Int = 0,
    /** The Browse grid's titles. */
    val grid: LibraryGrid = LibraryGrid(),
    /** Goes up when the tab, sort or filters change, so the grid goes back to its start (a reload keeps its place). */
    val generation: Int = 0,
    val loading: Boolean = true,
    val failed: Boolean = false,
    val sort: SortChoice = SortMemory.DEFAULT,
    val filters: LibraryFilters = LibraryFilters(),
    /** Genres, decades and whether scores exist in the current tab (before filtering). */
    val facets: LibraryFacets = LibraryFacets(),
    /** False while a server tab is browsed live (not yet in the catalogue); only Unwatched and the server's own sorts work then. */
    val canFilter: Boolean = true,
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
    val showJumpBar: Boolean get() = sort == SortChoice(LibrarySort.TITLE) && canFilter && grid.size > JUMP_BAR_MIN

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
    /** "Movies and TV Shows open on": followed until the viewer picks a section here. */
    private val defaultSection: Flow<LibrarySection> = kotlinx.coroutines.flow.flowOf(LibrarySection.BROWSE),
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

    /** True once the viewer has picked a section here; the default section setting no longer moves it. */
    private var sectionChosen = false

    /** Random's order, kept while browsing and changed when Random is picked again. */
    private var seed = System.nanoTime()

    init {
        viewModelScope.launch {
            _state.update { it.copy(section = defaultSection.first()) }
            // This screen stays alive behind the other tabs, so a change to the setting is applied here too.
            launch { defaultSection.collect(::defaultSectionChanged) }
            // A sync or a run of changes reloads once it settles, not at every step.
            val changes = catalog.revision.withIndex().debounce { if (it.index == 0) 0L else SETTLE_MS }
            combine(registry.sources, libraries.filterNotNull(), changes) { sources, placed, _ -> sources to placed }.collectLatest { (sources, placed) ->
                val libraries = placed.map { it.library }
                val tabs = listOf(LibraryTab(null, "All servers")) + libraries.map { lib ->
                    LibraryTab(lib, lib.title, kind = sourceKind(lib.ref.source), server = sourceName(lib.ref.source))
                }
                val current = _state.value
                val selected = LibraryTab.selectedAfter(current.tabs, current.selected, tabs)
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
        // Watching here leaves the titles as they are, so only what shows it is read again.
        viewModelScope.launch { catalog.watched.drop(1).debounce(SETTLE_MS).collect { watchedChanged() } }
    }

    /**
     * Something was watched or partly watched on this device. The spine's keys still stand, so the pages near the
     * screen are read again in place (keeping the scroll position), unless the order or the filters depend on watching.
     */
    private fun watchedChanged() {
        val s = _state.value
        val scope = titles
        if (scope == null || s.filters.watched != WatchedFilter.ANY || s.sort.sort == LibrarySort.UNWATCHED) return load()
        if (s.section == LibrarySection.RECOMMENDED) loadSection()
        // The titles changed as well: the reload that change starts reads everything again.
        if (catalog.revision.value != spineRevision) return
        reread(scope, spine, shown)
    }

    /** Reads [range]'s pages of [forSpine] again in place, then whatever the grid scrolled to meanwhile. */
    private fun reread(scope: tv.halko.app.data.catalog.TitleScope, forSpine: tv.halko.app.data.catalog.Spine, range: IntRange) {
        viewModelScope.launch {
            val read = attempt { readPages(scope, forSpine, range) } ?: return@launch
            // A new spine, or keys that may now stand for other titles: the reload reads everything.
            if (forSpine !== spine || catalog.revision.value != spineRevision) return@launch
            pages.putAll(read)
            val now = shown
            // Pages read before the change are dropped unless on screen, and read again when the grid comes to them.
            val it = pages.keys.iterator()
            while (it.hasNext()) it.next().let { page -> if (page !in read && page !in now) it.remove() }
            _state.update { s -> s.copy(grid = s.grid.copy(pages = pages.toMap())) }
            if (now != range) reread(scope, forSpine, now)
        }
    }

    fun select(index: Int) {
        // Each tab keeps its own sort and filters.
        _state.update {
            val key = sortKey(it.tabs.getOrNull(index))
            it.copy(selected = index, grid = LibraryGrid(), filters = sorts.filters(key), sort = sorts[key], notice = null, generation = it.generation + 1)
        }
        load()
    }

    private fun defaultSectionChanged(section: LibrarySection) {
        if (sectionChosen || section == _state.value.section) return
        _state.update { it.copy(section = section, groups = emptyList()) }
        loadSection()
    }

    fun selectSection(section: LibrarySection) {
        sectionChosen = true
        if (section == _state.value.section) return
        _state.update { it.copy(section = section, groups = emptyList()) }
        loadSection()
    }

    /** Categories › a genre: Browse, filtered to it. */
    fun openCategory(genre: String) {
        sectionChosen = true
        _state.update { it.copy(section = LibrarySection.BROWSE) }
        setGenre(genre)
    }

    /** Picks [sort]; picking the current one again turns it round, or shuffles Random again. */
    fun setSort(sort: LibrarySort) {
        val choice = _state.value.sort.choose(sort)
        sorts[currentKey()] = choice
        if (sort == LibrarySort.RANDOM) seed = System.nanoTime()
        _state.update { it.copy(sort = choice, grid = LibraryGrid(), generation = it.generation + 1) }
        load()
    }

    fun setGenre(genre: String?) = setFilters { it.copy(genre = genre) }

    /** Applies filters picked in the Filters panel ([LibraryFilterRows]). */
    fun applyFilters(filters: LibraryFilters) = setFilters { filters }

    fun clearFilters() = setFilters { LibraryFilters() }

    private fun setFilters(change: (LibraryFilters) -> LibraryFilters) {
        val filters = change(_state.value.filters)
        sorts.setFilters(currentKey(), filters)
        _state.update { it.copy(filters = filters, grid = LibraryGrid(), generation = it.generation + 1) }
        load()
    }

    private fun currentKey() = sortKey(_state.value.tabs.getOrNull(_state.value.selected))


    /** Loads the current tab again, keeping its sort and filters. */
    fun retry() = load()

    /** Marks one title watched or unwatched in what's on screen, without reloading (keeps the scroll position). */
    fun applyWatched(ref: tv.halko.app.core.model.MediaRef, watched: Boolean) {
        fun MediaItem.patched() = if (this.ref == ref) copy(watchState = watchState.copy(watched = watched, positionMs = 0)) else this
        // The pages kept here too, or the next page read would put the old mark back.
        for (page in pages.keys.toList()) pages[page] = pages.getValue(page).map { it?.patched() }
        _state.value = _state.value.let { s ->
            s.copy(
                // The reload the change starts drops it if it no longer matches the filters.
                grid = s.grid.withItem { it.patched() },
                shelves = s.shelves.map { shelf -> shelf.copy(items = shelf.items.map { it.patched() }) },
            )
        }
    }

    /** What the grid reads from: the tab's libraries, merged or one library's own; null while browsed live. */
    private var titles: tv.halko.app.data.catalog.TitleScope? = null
    private var spine: tv.halko.app.data.catalog.Spine = tv.halko.app.data.catalog.Spine.EMPTY
    /** Pages read for [spine], most recently wanted last. */
    private val pages = LinkedHashMap<Int, List<MediaItem?>>(16, 0.75f, true)
    private val reading = HashSet<Int>()
    /** The grid's visible pages, kept when others are dropped and read again after a reload. */
    private var shown: IntRange = 0..0
    /** The grid's visible positions, as last told. */
    private var visible = 0 to 0
    /** The catalogue revision [spine] was read at. */
    private var spineRevision = -1
    /** The last facets read, for which libraries and catalogue revision: Browse and Recommended share them. */
    private var facetsRead: Triple<tv.halko.app.data.catalog.TitleScope, Int, Pair<LibraryFacets, List<Category>>>? = null

    /** One read at a time, so Browse and Recommended starting together read the facets once. */
    private val facetsLock = kotlinx.coroutines.sync.Mutex()

    private suspend fun facetsOf(scope: tv.halko.app.data.catalog.TitleScope): Pair<LibraryFacets, List<Category>> = facetsLock.withLock {
        val revision = catalog.revision.value
        facetsRead?.let { (s, r, read) -> if (s == scope && r == revision) return@withLock read }
        catalog.facets(scope).also { facetsRead = Triple(scope, revision, it) }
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
            if (library != null && !catalog.synced(library)) {
                titles = null
                _state.update { it.copy(canFilter = false, facets = LibraryFacets(), categories = emptyList(), grid = LibraryGrid()) }
                loadMore()
                return@launch
            }
            val libraries = if (library != null) listOf(library) else _state.value.tabs.mapNotNull { it.library }
            // All servers leaves out libraries waiting to be read again as this user (a Plex Home user switched, or
            // just after an upgrade), so it says so until they are in; the read moves the revision on and reloads.
            if (library == null) {
                val note = stillReading(catalog.awaitingRead(libraries), sourceName)
                _state.update { it.copy(notice = note) }
            }
            val scope = catalog.scopeOf(libraries, merged = library == null)
            val s = _state.value
            val revision = catalog.revision.value
            // The pages on screen are read before the new spine is shown, so a reload doesn't flash empty posters.
            val wanted = if (s.grid.isEmpty()) 0..0 else shown
            val (next, read) = attempt {
                val next = ordered(catalog.spine(scope, s.filters, s.sort), s.sort, seed)
                next to readPages(scope, next, wanted)
            } ?: run {
                _state.update { it.copy(loading = false, failed = true, grid = LibraryGrid()) }
                return@launch
            }
            titles = scope
            spine = next
            spineRevision = revision
            pages.clear()
            reading.clear()
            pages.putAll(read)
            _state.update { it.copy(grid = LibraryGrid(next, read.toMap()), canFilter = true, loading = false) }
            endReached = true
            attempt { facetsOf(scope) }?.let { (facets, categories) -> _state.update { it.copy(facets = facets, categories = categories) } }
        }
    }

    /**
     * The grid shows [first] to [last]: reads their pages and the ones either side, and drops pages far from
     * them once more than [KEPT_PAGES] are held.
     */
    fun showing(first: Int, last: Int) {
        val scope = titles ?: return
        visible = first to last
        if (spine.size == 0) return
        val from = (first / LibraryGrid.PAGE - 1).coerceAtLeast(0)
        val to = (last / LibraryGrid.PAGE + 1).coerceAtMost((spine.size - 1) / LibraryGrid.PAGE)
        shown = from..to
        for (page in from..to) pages[page] // most recently wanted
        val missing = (from..to).filter { it !in pages && it !in reading }
        if (missing.isEmpty()) return
        // A spine read before the catalogue last changed may have keys that now stand for other titles (one library's
        // keys are row ids, which a re-read gives out again): the reload that change starts reads the pages instead.
        if (catalog.revision.value != spineRevision) return
        reading += missing
        val forSpine = spine
        viewModelScope.launch {
            val read = attempt { readPages(scope, forSpine, missing.first()..missing.last()) }
            if (forSpine !== spine) return@launch
            reading -= missing.toSet()
            if (read == null || catalog.revision.value != spineRevision) {
                // Failed (or out of date already): asked again in a moment, for whatever is on screen then.
                kotlinx.coroutines.delay(RETRY_MS)
                if (forSpine === spine) visible.let { (a, b) -> showing(a, b) }
                return@launch
            }
            pages.putAll(read)
            // Most recently wanted last: drop the oldest, never the ones on screen.
            val it = pages.keys.iterator()
            while (pages.size > KEPT_PAGES && it.hasNext()) if (it.next() !in shown) it.remove()
            _state.update { s -> s.copy(grid = s.grid.copy(pages = pages.toMap())) }
        }
    }

    /** The titles of [range]'s pages of [spine]; a title gone since the spine was read is null. */
    private suspend fun readPages(scope: tv.halko.app.data.catalog.TitleScope, spine: tv.halko.app.data.catalog.Spine, range: IntRange): Map<Int, List<MediaItem?>> {
        if (spine.size == 0) return emptyMap()
        val last = (spine.size - 1) / LibraryGrid.PAGE
        val wanted = range.first.coerceIn(0, last)..range.last.coerceIn(0, last)
        val keys = wanted.associateWith { page -> spine.keys.copyOfRange(page * LibraryGrid.PAGE, minOf(spine.size, (page + 1) * LibraryGrid.PAGE)) }
        val found = catalog.window(scope, keys.values.flatMap { it.asList() })
        return keys.mapValues { (_, theirs) -> theirs.map { k -> found[k]?.let(::combined) } }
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
                    _state.update { it.copy(groups = collectionGroups(groups), sectionLoading = false) }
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
                        .let { all ->
                            val (refs, names) = tv.halko.app.data.CalendarScope.asked(all)
                            val held = attempt { catalog.heldIn(libraries, refs, names) } ?: tv.halko.app.data.catalog.CatalogStore.Held(emptySet(), emptySet())
                            tv.halko.app.data.CalendarScope.within(all, held)
                        }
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
            return builtRows(listOf(library), merged = false)
        }
        // The servers' picks are drawn from everything they hold, so a section (Kids, Sport…) leaves them out.
        val picks = if (scope is LibraryScope.Section) emptyList() else parallel(registry.sources.value) { src -> src.recommended() }
            .filter { it.type in types }
            .distinctBy { it.externalIds.imdb ?: it.externalIds.tmdb?.toString() ?: key(it) }
        val built = builtRows(_state.value.tabs.mapNotNull { it.library }, merged = true)
        val continueRow = built.filter { it.id == "continue" }
        val pickRow = listOfNotNull(picks.takeIf { it.isNotEmpty() }?.let { Shelf("picks", "Recommended for you", it.take(LibraryShelves.ROW_SIZE)) })
        return continueRow + pickRow + (built - continueRow.toSet())
    }

    /** Rows built from [libraries]' titles in one pass, with a row for each of their biggest genres. */
    private suspend fun builtRows(libraries: List<Library>, merged: Boolean): List<Shelf> {
        val scope = catalog.scopeOf(libraries, merged)
        val genres = facetsOf(scope).second.take(LibraryShelves.GENRE_ROWS).map { it.genre }
        return catalog.builtRows(scope, genres)
    }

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
            _state.update { it.copy(grid = it.grid.withLivePage(page.items), loading = false) }
        }
    }

    companion object {
        private const val SETTLE_MS = 1_500L
        /** Pages held at once (about 600 titles, well under a megabyte). */
        private const val KEPT_PAGES = 10
        private const val RETRY_MS = 1_000L

        /** All servers' note while [waiting] libraries are read again: "Still reading Den and Loft…"; null when none are. */
        fun stillReading(waiting: List<Library>, name: (SourceId) -> String): String? {
            val servers = waiting.map { it.ref.source }.distinct().map(name)
            if (servers.isEmpty()) return null
            val list = if (servers.size == 1) servers[0] else servers.dropLast(1).joinToString(", ") + " and " + servers.last()
            return "Still reading $list…"
        }

        /** [spine] in [sort]'s order: Random orders by a mix of each key and [seed], so one title more or less moves no other. */
        fun ordered(spine: tv.halko.app.data.catalog.Spine, sort: SortChoice, seed: Long): tv.halko.app.data.catalog.Spine {
            if (sort.sort != LibrarySort.RANDOM || spine.size < 2) return spine
            // Each key's mix in the high bits and its place in the low ones, so one primitive sort orders them.
            val packed = LongArray(spine.size) { i -> (mix(spine.keys[i], seed) ushr 32 shl 32) or i.toLong() }
            packed.sort()
            return tv.halko.app.data.catalog.Spine(LongArray(spine.size) { spine.keys[(packed[it] and 0xFFFF_FFFFL).toInt()] })
        }

        private fun mix(key: Long, seed: Long): Long {
            var z = key * -0x61c8864680b583ebL + seed
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            return (z xor (z ushr 31)) ushr 1
        }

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

/**
 * The collections to show, by title. A server can return one collection from each of its libraries that holds it, so a
 * collection is kept once per server, kind and id (the grid's key), with the first library that returned it.
 */
internal fun collectionGroups(groups: List<tv.halko.app.core.model.MediaGroup>): List<tv.halko.app.core.model.MediaGroup> =
    groups.distinctBy { Triple(it.ref.source, it.kind, it.ref.itemId) }.sortedBy { it.title.lowercase() }
