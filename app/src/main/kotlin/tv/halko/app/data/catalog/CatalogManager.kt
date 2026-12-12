// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import tv.halko.app.data.cinema.CinemaPicks
import tv.halko.app.data.HomeRow
import tv.halko.app.data.settings.HomeRowPref
import tv.halko.app.data.smart.SmartList
import tv.halko.app.data.smart.SmartListEngine
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.data.SourceRegistry
import tv.halko.app.data.attempt
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.MediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.withIndex
import tv.halko.app.data.sections.LibraryLoading
import tv.halko.app.data.sections.LibraryPlaces
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** One title in the merged library, with every server copy of it. */
data class MergedTitle(val primary: MediaItem, val copies: List<MediaItem>) {
    /** Watched when any copy is. */
    val watched: Boolean get() = copies.any { it.watchState.watched }
    val addedAt: Long get() = copies.mapNotNull { it.addedAtEpochMs }.maxOrNull() ?: 0L
}

/**
 * Keeps the local catalogue in step with the servers: every library is fully paged
 * into SQLite at start-up (when older than [STALE_MS]) and whenever servers change.
 */
@OptIn(FlowPreview::class)
class CatalogManager(
    private val db: CatalogStore,
    private val registry: SourceRegistry,
    private val scope: CoroutineScope,
    /** Which libraries are Off ([LibraryLoading]). */
    private val loading: kotlinx.coroutines.flow.Flow<LibraryLoading> = kotlinx.coroutines.flow.flowOf(LibraryLoading()),
    /** Light mode and out-of-memory marks; see [HeapSafety]. */
    private val safety: HeapSafety = HeapSafety.NONE,
) {
    private val lock = Mutex()
    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()
    private val _revision = MutableStateFlow(0)
    /**
     * Moves on when the titles change (a library read, regrouped, turned Off), so screens built from them read them
     * again. Not for watching on this device: that is [watched].
     */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val _watched = MutableStateFlow(0)
    /**
     * Moves on when something is watched or partly watched on this device. The titles stay the same (their keys still
     * stand), so a screen can read again just what shows watching.
     */
    val watched: StateFlow<Int> = _watched.asStateFlow()

    /** Which servers have the titles on screen, for server badges; looked up a few cards at a time. */
    val badges = ServerBadges(scope, { items ->
        if (safety.light()) null else guarded("server badges", rows = null) { ServerHosts.of(db.hostRows(items, hidden()), registry.sources.value.map { it.id }) }
    })

    /** Done once titles kept from before an upgrade have their genres and merged-title numbers. */
    private val upToDate = kotlinx.coroutines.CompletableDeferred<Unit>()

    /**
     * Whether the post-upgrade fill is over, waiting a little for it. When it isn't, callers answer without the
     * catalogue for now; the fill moves [revision] on when it finishes, so screens ask again.
     */
    private suspend fun upToDate(): Boolean = withTimeoutOrNull(FILL_WAIT_MS) { upToDate.await() } != null

    @Volatile private var off = LibraryLoading()
    /** Done once the Off choices are known: nothing is read from a server before that. */
    private val offKnown = kotlinx.coroutines.CompletableDeferred<Unit>()
    private var unread: Set<String> = emptySet()

    fun start() {
        // After an upgrade, the titles already here get their new values before anything is read from a server.
        // Not in light mode or while reads are paused: if the fill is what closed Halko, light mode stops it trying
        // again on every start; "Rebuild" starts the catalogue afresh instead. Whatever happens, nobody waits forever.
        scope.launch {
            try {
                fillIfDue()
            } finally {
                upToDate.complete(Unit)
            }
            // Copies a round stopped last time left standing alone merge now, not at the end of this start's first round,
            // which may read servers for minutes first. Screens don't wait for it: they hear when it's done.
            lock.withLock { regroupIfDue(changed = false) }
        }
        // A library turned Off leaves this profile's lists at once; the catalogue follows when the choice settles,
        // so stepping through the places doesn't read it again and again.
        scope.launch {
            loading.collect { now ->
                val changed = now.hidden != off.hidden
                off = now
                offKnown.complete(Unit)
                if (changed) _revision.update { it + 1 }
            }
        }
        scope.launch {
            loading.map { it.unread }.distinctUntilChanged().withIndex()
                .debounce { if (it.index == 0) 0L else OFF_SETTLE_MS }
                .collect { apply(it.value) }
        }
        // A server now used as another of its users: what screens built from the catalogue showed was the last user's.
        scope.launch {
            registry.sources.map { sources -> sources.mapNotNull { s -> s.reader?.let { s.id to it } }.toMap() }.distinctUntilChanged().withIndex()
                .collect { (i, _) -> if (i > 0) _revision.update { it + 1 } }
        }
        // Badges known before a change may name a server that no longer has the title, or miss one that now does.
        scope.launch { _revision.collect { badges.clear() } }
        scope.launch {
            registry.sources.debounce(SETTLE_MS).collect { sources -> refresh(sources, force = false) }
        }
        // Servers that report their changes are listened to while they're registered.
        scope.launch {
            registry.sources.debounce(SETTLE_MS).collectLatest { sources ->
                coroutineScope { sources.forEach { source -> launch { listen(source) } } }
            }
        }
    }

    // region Keeping up between full reads (CatalogFreshness)

    /** Servers whose live connection is open: they tell Halko about changes, so they aren't checked. */
    private val live = java.util.concurrent.ConcurrentHashMap.newKeySet<tv.halko.app.core.model.SourceId>()
    private val pending = HashMap<tv.halko.app.core.model.SourceId, Pair<Job, CatalogFreshness.Action>>()
    @Volatile internal var lastCheck: Long? = null
        private set
    private var onScreen: Job? = null

    private suspend fun listen(source: MediaSource) {
        var drops = 0
        while (true) {
            val changes = source.libraryChanges() ?: return
            live += source.id
            val kind = source.id.value.substringBefore(':')
            android.util.Log.i("Halko", "Library changes: listening to $kind")
            // Anything missed while disconnected.
            settle(source, CatalogFreshness.Action.CHECK)
            try {
                changes.collect { change ->
                    drops = 0
                    settle(source, CatalogFreshness.action(change))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Dropped: checked like any other server until it reconnects.
                android.util.Log.i("Halko", "Library changes: $kind connection dropped (${e.javaClass.simpleName})")
            } finally {
                live -= source.id
            }
            delay(CatalogFreshness.reconnectDelay(drops++))
        }
    }

    /** Acts on a server's changes once they settle (a library scan reports many); a removal wins over additions. */
    private fun settle(source: MediaSource, action: CatalogFreshness.Action) = synchronized(pending) {
        val previous = pending[source.id]
        val next = if (previous?.second == CatalogFreshness.Action.REREAD) previous.second else action
        previous?.first?.cancel()
        val job = scope.launch {
            delay(CHANGES_SETTLE_MS)
            synchronized(pending) { pending.remove(source.id) }
            when (next) {
                CatalogFreshness.Action.CHECK -> checkNew(source)
                CatalogFreshness.Action.REREAD -> refresh(listOf(source), force = true)
            }
        }
        pending[source.id] = job to next
    }

    /** Halko is on screen: catch up with anything stale now, then look for new titles every so often. */
    fun onScreen() {
        onScreen?.cancel()
        onScreen = scope.launch {
            refresh(registry.sources.value, force = false)
            while (true) {
                if (CatalogFreshness.checkDue(lastCheck, System.currentTimeMillis())) checkNew()
                delay(CHECK_TICK_MS)
            }
        }
    }

    fun offScreen() {
        onScreen?.cancel()
        onScreen = null
    }

    /** The background job: full reads that are due, then new titles from servers that don't report them. */
    suspend fun refreshDue() {
        refresh(registry.sources.value, force = false)
        checkNew()
    }

    private fun checkedSources() = registry.sources.value.filter { it.id !in live }

    /** Adds each library's newest titles the catalogue hasn't got (see [CatalogFreshness.newTitles]). */
    internal suspend fun checkNew(changedSource: MediaSource? = null) {
        upToDate.await()
        checkNewLocked(changedSource)
    }

    private suspend fun checkNewLocked(changedSource: MediaSource?) = lock.withLock {
        if (safety.paused()) return@withLock
        offKnown.await()
        // A change reported by one server mustn't postpone checks of the others.
        val sources = if (changedSource == null) checkedSources() else listOf(changedSource)
        var changed = false
        for (source in sources) {
            val libraries = attempt { source.libraries() }?.filter { wanted(it) } ?: continue
            for (library in libraries) {
                val newest = attempt { source.browse(library.ref, BrowseQuery(sort = BrowseQuery.Sort.ADDED, descending = true)) } ?: continue
                val known = guarded("new titles check", rows = null) { db.knownIds(source.id, library.ref.itemId, newest.items.map { it.ref.itemId }) } ?: continue
                val wrote = when (val found = CatalogFreshness.newTitles(newest.items, known, pageFull = newest.nextCursor != null)) {
                    CatalogFreshness.NewTitles.None -> false
                    is CatalogFreshness.NewTitles.Add ->
                        writeAndTell("new titles") { db.addItems(source.id, library.ref.itemId, found.items); true }
                    CatalogFreshness.NewTitles.Reread -> reread(source, library, System.currentTimeMillis())
                }
                if (wrote) changed = true
            }
        }
        regroupIfDue(changed)
        if (changedSource == null) lastCheck = System.currentTimeMillis()
    }

    /**
     * After a round of reads that changed the catalogue: merged titles brought up to date, screens told. Not stopped
     * between the two, as in [writeAndTell].
     */
    private suspend fun regroupAndTell() = withContext(NonCancellable) {
        regroup()
        _revision.update { it + 1 }
    }

    /**
     * Runs [write] (true when it changed which titles exist) and, when it did, tells the screens, as one step that a
     * stopped round doesn't split: stopped between the two, screens would keep keys the write took away, with nothing
     * to make them read again. A write that fails is logged ([guarded]). Whether it changed anything.
     */
    private suspend fun writeAndTell(what: String, write: () -> Boolean): Boolean = withContext(NonCancellable) {
        (guarded(what, rows = null, job = write) == true).also { wrote -> if (wrote) _revision.update { it + 1 } }
    }

    // endregion

    fun refreshNow() {
        scope.launch { refresh(registry.sources.value, force = true) }
    }

    /** Waits for the post-upgrade fill first: a round of reads must not number titles the fill hasn't reached. */
    private suspend fun refresh(sources: List<MediaSource>, force: Boolean) {
        upToDate.await()
        refreshLocked(sources, force)
    }

    private suspend fun refreshLocked(sources: List<MediaSource>, force: Boolean) = lock.withLock {
        offKnown.await()
        if (safety.paused()) return@withLock
        _syncing.value = true
        try {
            val now = System.currentTimeMillis()
            var changed = false
            for (source in sources) {
                // 0 for a server never read; a database that can't say leaves the server for the next round.
                val last = guarded("last read", rows = null) { db.lastSync(source.id) ?: 0L } ?: continue
                // After a user switch, retry failed reads less often while the server is fresh.
                val readByOthers = source.reader?.let { reader ->
                    guarded("reader check", rows = null) { db.readByOthers(mapOf(source.id to reader)) }
                }.orEmpty()
                val whole = force || now - last >= STALE_MS
                val due = if (whole) readByOthers else readByOthers.filterTo(HashSet()) { retry.due(it, now) }
                val listed = attempt { source.libraries() } ?: continue
                // An empty list can be a server failing to answer: believed only the second time in a row.
                if (listed.isEmpty() && emptyOnce.add("libraries:${source.id.value}")) continue
                emptyOnce.remove("libraries:${source.id.value}")
                val libraries = listed.filter { wanted(it) }
                // A first read cut short leaves no record for the libraries it didn't reach.
                val readAt = if (force) emptyMap() else guarded("library read times", rows = null) { db.librarySyncs(source.id) } ?: continue
                if (!whole && due.isEmpty() && libraries.all { it.ref.itemId in readAt }) continue
                for (library in libraries) {
                    val key = LibraryPlaces.keyOf(library)
                    if (key in readByOthers && key !in due) continue
                    if (key !in readByOthers && readAt[library.ref.itemId]?.let { now - it < STALE_MS } == true) continue
                    if (safety.paused()) break
                    val read = reread(source, library, now)
                    if (read) changed = true
                    if (key in readByOthers) retry.after(key, read, now)
                }
                if (writeAndTell("dropped libraries") { db.keepLibraries(source.id, libraries.map { it.ref.itemId }.toSet()) }) changed = true
            }
            regroupIfDue(changed)
        } finally {
            _syncing.value = false
        }
    }

    /** When a library read as another user, whose read again failed, is tried again ([refreshLocked]). */
    private val retry = ReadRetry(first = RETRY_FIRST_MS, longest = STALE_MS)

    private fun wanted(library: tv.halko.app.core.model.Library) = LibraryPlaces.keyOf(library) !in off.unread

    /**
     * Libraries read as another of their server's users than the one it is used as now ([MediaSource.reader]): not
     * shown until they are read again, so one Plex Home user never sees another's titles, posters or watch marks.
     * Screens page those from the server meanwhile. On the IO dispatcher.
     */
    private fun readByOthers(): Set<String> {
        val readers = registry.sources.value.mapNotNull { source -> source.reader?.let { source.id to it } }.toMap()
        return db.readByOthers(readers)
    }

    /** What reads leave out: libraries that are Off, and those [readByOthers]. On the IO dispatcher. */
    private fun hidden(): Set<String> = off.hidden + readByOthers()

    /** Drops libraries now Off everywhere and reads any that have come back. */
    private suspend fun apply(now: Set<String>) {
        upToDate.await()
        applyLocked(now)
    }

    private suspend fun applyLocked(now: Set<String>) = lock.withLock {
        val back = unread - now
        unread = now
        var changed = false
        for (key in now) {
            if (guarded("library turned off", rows = null) { db.dropLibrary(key.substringBeforeLast('/'), key.substringAfterLast('/')) } == true) changed = true
        }
        for (source in registry.sources.value) {
            if (back.none { it.startsWith("${source.id.value}/") }) continue
            for (library in attempt { source.libraries() }.orEmpty().filter { LibraryPlaces.keyOf(it) in back }) {
                if (reread(source, library, System.currentTimeMillis())) changed = true
            }
        }
        regroupIfDue(changed)
    }

    /** Every library the catalogue has read: its server and its id there. Null when it can't be read. */
    suspend fun libraries(): List<Pair<tv.halko.app.core.model.SourceId, String>>? = read("libraries", null) { db.libraries() }

    /** How many titles one library holds here. */
    suspend fun libraryCount(source: tv.halko.app.core.model.SourceId, library: String): Int =
        read("library count", 0) { db.count(source, library) }

    /** How many titles the catalogue holds in all. */
    suspend fun titleCount(): Int = read("title count", 0) { db.count() }

    /**
     * One read for a screen ([what], for the log) through [guarded], or [otherwise] when it fails: the screen shows less
     * (nothing, or what it would show before the catalogue is read) rather than Halko closing.
     */
    private suspend fun <T> read(what: String, otherwise: T, job: () -> T): T = guarded(what, rows = null, job = job) ?: otherwise

    /**
     * Reads [library] again in full, and tells the screens when it is in. If the server or the database fails part-way
     * (a full disk), what was there before stays, and the library is read again in a later round.
     */
    private suspend fun reread(source: MediaSource, library: tv.halko.app.core.model.Library, now: Long): Boolean {
        if (safety.paused()) return false
        val query = BrowseQuery(withBitrate = library.type == MediaType.MOVIE)
        guarded("library read", rows = null) { db.clearStage() } ?: return false
        var staged = false
        attempt {
            CatalogPages.read({ source.browse(library.ref, query, it) }) { batch ->
                withContext(Dispatchers.IO) { db.stage(source.id, library.ref.itemId, batch) }
                staged = true
            }
        } ?: return false
        // An empty reply can mean the server failed to list its titles: a library that holds titles is emptied only when it
        // reads empty twice in a row.
        val emptyKey = "library:${source.id.value}/${library.ref.itemId}"
        if (!staged && guarded("library size", rows = null) { db.count(source.id, library.ref.itemId) } != 0 && emptyOnce.add(emptyKey)) return false
        emptyOnce.remove(emptyKey)
        // Every row is given a new row id, which one library's screen uses as its keys.
        return writeAndTell("library write") { db.replaceFromStage(source.id, library.ref.itemId, now, source.reader); true }
    }

    /**
     * Runs one catalogue job ([what], for the log) off the main thread, timed, and notes it with the rows [rows]
     * counts (the whole catalogue unless told otherwise; null for a job not worth noting). Null when it failed: a
     * database error is logged, an out-of-memory error marks the next start for light mode. Neither reaches the caller.
     */
    private suspend fun <T> guarded(
        what: String,
        rows: ((T) -> Int)? = { db.count() },
        always: Boolean = false,
        job: () -> T,
    ): T? = withContext(Dispatchers.IO) {
        val start = System.nanoTime()
        val result = try {
            job()
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            safety.memoryError()
            return@withContext null
        } catch (e: Exception) {
            android.util.Log.w("CatalogRead", "$what failed", e)
            return@withContext null
        }
        // Counting for the log can fail on its own; the job's result still stands.
        rows?.let { count ->
            runCatching { ReadLog.note(what, count(result), (System.nanoTime() - start) / 1_000_000, always) }
        }
        result
    }

    /** Set when a regroup fails: copies left standing alone then wait for a round that changes something, or the next start. */
    @Volatile private var regroupFailed = false

    /** Brings merged titles up to date once a round of reads has changed the catalogue. */
    private suspend fun regroup() {
        regroupFailed = guarded("regroup") { db.regroup() } == null
    }

    /**
     * The end of a round of reads: a regroup if it [changed] the catalogue, or if an earlier round was stopped before
     * its own and left copies standing alone. The second isn't tried again in a run where a regroup failed (it may be
     * what ran out of memory), nor in light mode.
     */
    private suspend fun regroupIfDue(changed: Boolean) {
        if (changed) return regroupAndTell()
        if (regroupFailed || safety.light() || safety.paused()) return
        if (guarded("regroup check", rows = null) { db.waitingForRegroup() } == true) regroupAndTell()
    }

    /**
     * Throws away Halko's copy of every library and reads them again from the servers. For when starts kept closing
     * (the copy may be what is wrong); leaves light mode first so the read isn't paused.
     */
    suspend fun rebuild() {
        // Not while a refresh is writing: it would be left holding half a library the clear just emptied. A clear that
        // fails (a full disk) changes nothing, so light mode and paused reads stay as they were.
        lock.withLock { guarded("rebuild", rows = null) { db.clearAll() } } ?: return
        safety.tryAgain()
        _revision.update { it + 1 }
        refresh(registry.sources.value, force = true)
    }

    /** Light mode was left: screens built from the catalogue read it again. */
    fun lightModeEnded() {
        _revision.update { it + 1 }
        // A fill skipped at the start, while light, runs now.
        scope.launch { fillIfDue() }
    }

    /**
     * Fills in titles kept from before an upgrade ([CatalogStore.fill]), unless light or paused. A fill that fails is
     * tried again at the next start or when light mode ends; titles waiting for it are left out of merged titles.
     */
    private suspend fun fillIfDue() {
        if (safety.light() || safety.paused()) return
        lock.withLock {
            if (guarded("fill check", rows = null) { db.needsFill() } != true) return@withLock
            // Noted with the titles it filled: its regroup also costs time on a catalogue with none to fill.
            if (guarded("fill after upgrade", rows = { it }, always = true) { db.fill() } != null) _revision.update { it + 1 }
        }
    }

    /**
     * The merged titles that [listed] could match, and nothing else: found through the id indexes (and by name for a
     * list matched by title), then widened to every copy of what was found. Memory follows the list, not the catalogue.
     * Libraries in [leaveOut] ("server/library") are left out, as Off ones are.
     */
    suspend fun mergedFor(
        listed: List<tv.halko.app.core.model.ListedTitle>,
        byTitle: Boolean,
        asker: String = "",
        leaveOut: Set<String> = emptySet(),
    ): List<MergedTitle> {
        if (safety.light()) return emptyList()
        val ids = registry.sources.value.map { it.id }
        return read("merged lookup", emptyList()) {
            val hidden = hidden() + leaveOut
            ReadLog.timed("merged lookup for $asker", { it.size }) {
                listed.groupBy { it.type }.flatMap { (type, titles) ->
                    if (type != MediaType.MOVIE && type != MediaType.SHOW) return@flatMap emptyList()
                    val first = db.byExternalIds(
                        type,
                        titles.mapNotNull { it.ids.imdb },
                        titles.mapNotNull { it.ids.tmdb },
                        titles.mapNotNull { it.ids.tvdb },
                        ids, hidden,
                    ) + if (byTitle) {
                        db.byNames(type, titles.mapNotNull { t -> t.title?.let(TitleKey::of) }.toSet(), ids, hidden)
                    } else emptyList()
                    // Every other copy of what was found, however it is linked, so a title keeps all its servers.
                    val all = IdClosure.widen(first) { imdb, tmdb, tvdb -> db.byExternalIds(type, imdb, tmdb, tvdb, ids, hidden) }
                    merge(all.sortedBy { it.title.lowercase() }, ids)
                }
            }
        }
    }

    /** [items] with the overviews and backdrops whole-catalogue reads leave out: for the few that reach a row. */
    suspend fun hydrate(items: List<MediaItem>): List<MediaItem> =
        if (items.isEmpty()) items else read("details", items) { Hydration.fill(items, db.details(items.map { it.ref })) }

    /** The external ids the catalogue holds for [refs] (shows, for matching their episodes across servers). */
    suspend fun externalIds(refs: Collection<tv.halko.app.core.model.MediaRef>): Map<tv.halko.app.core.model.MediaRef, tv.halko.app.core.model.ExternalIds> =
        if (refs.isEmpty()) emptyMap() else withContext(Dispatchers.IO) { tv.halko.app.data.diagnostics.StartTiming.timed({ "catalogue: show ids query" }) { db.externalIds(refs) } }

    /** Which titles one library holds. */
    suspend fun libraryRefs(source: tv.halko.app.core.model.SourceId, library: String): List<tv.halko.app.core.model.MediaRef> =
        read("library refs", emptyList()) { ReadLog.timed("library refs", { it.size }) { db.libraryRefs(source, library) } }

    /** Libraries and library lists that last read empty ([reread], [refreshLocked]). */
    private val emptyOnce = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Servers that had no trailer video for any film asked, so films from them don't wait on them again. */
    private val withoutTrailers = java.util.concurrent.ConcurrentHashMap.newKeySet<tv.halko.app.core.model.SourceId>()

    /**
     * Up to [count] trailers to run before [film]: trailer videos held by any server for other unwatched films.
     * Each server is asked about a few films at a time, and whatever has been found when the wait runs out is used.
     * Libraries in [leaveOut] ("server/library") are left out, as Off ones are.
     */
    suspend fun cinemaTrailers(film: MediaItem, count: Int, leaveOut: Set<String> = emptySet()): List<tv.halko.app.core.model.MediaRef> {
        val ids = registry.sources.value.map { it.id }.filter { it !in withoutTrailers }
        if (!upToDate()) return emptyList()
        val genres = CatalogDerived.genreKeys(film.genres).map { it.first }.toSet()
        val films = read("trailer films", emptyList()) { db.unwatchedFilms(ids, hidden() + leaveOut, genres, TRAILER_SAMPLE) }
        val candidates = withContext(Dispatchers.Default) { CinemaPicks.candidates(film, films) }
        val found = java.util.concurrent.ConcurrentLinkedQueue<Pair<String, tv.halko.app.core.model.MediaRef>>()
        withTimeoutOrNull(TRAILER_WAIT_MS) {
            coroutineScope {
                for ((id, theirs) in candidates.groupBy { it.ref.source }) {
                    val source = registry[id] ?: continue
                    launch {
                        val asked = theirs.take(TRAILER_TRIES)
                        var missing = 0
                        for (batch in asked.chunked(TRAILER_BATCH)) {
                            missing += batch.map { c ->
                                async {
                                    val details = attempt { source.details(c.ref) } ?: return@async false
                                    // Keep this answer even if another request times out.
                                    details.trailer?.ref?.let { found.add(c.title.lowercase() to it) }
                                    details.trailer?.ref == null
                                }
                            }.awaitAll().count { it }
                            if (found.size >= count) return@launch
                        }
                        if (missing == TRAILER_TRIES) withoutTrailers += id
                    }
                }
            }
        }
        // One film's trailer once, however many servers have it.
        return found.toList().distinctBy { it.first }.map { it.second }.shuffled().take(count)
    }

    /**
     * A Home row for each of [lists], answered from every server's catalogued films and shows. None in light mode, or
     * when the pass fails (running out of memory marks the next start for light mode). Libraries in [leaveOut]
     * ("server/library") are left out, as Off ones are.
     */
    suspend fun smartRows(lists: List<SmartList>, leaveOut: Set<String> = emptySet()): List<HomeRow> {
        if (lists.isEmpty() || safety.light() || !upToDate()) return emptyList()
        val ids = registry.sources.value.map { it.id }
        val now = System.currentTimeMillis()
        // One pass over the catalogue for every list, holding only each list's best titles so far.
        val pickers = lists.map { SmartListEngine.Picker(it, now) }
        read("smart rows", null) {
            val hidden = hidden() + leaveOut
            for (type in listOf(MediaType.MOVIE, MediaType.SHOW)) {
                val start = System.nanoTime()
                var titles = 0
                db.forEachTitle(type, ids, hidden) { title ->
                    titles++
                    pickers.forEach { it.offer(title) }
                }
                ReadLog.note("smart rows $type", titles, (System.nanoTime() - start) / 1_000_000)
            }
        } ?: return emptyList()
        return lists.zip(pickers).map { (list, picker) -> HomeRow(HomeRow.Kind.SMART, hydrate(picker.result()), list.name, HomeRowPref.LIST_PREFIX + list.id) }
    }

    /** The genres and age ratings in the catalogue, for choosing a smart list's rules. */
    suspend fun smartChoices(): Pair<List<String>, List<String>> {
        if (!upToDate()) return emptyList<String>() to emptyList()
        val ids = registry.sources.value.map { it.id }
        return read("smart list choices", emptyList<String>() to emptyList()) { db.choices(ids, hidden()) }
    }

    /**
     * Shows with a TMDB id watched after [since] on [sources], newest first, one copy each, at most [limit]; overviews
     * and backdrops are left out.
     */
    suspend fun recentShows(sources: Set<tv.halko.app.core.model.SourceId>, since: Long, limit: Int): List<MediaItem> {
        if (safety.light()) return emptyList()
        val ids = registry.sources.value.map { it.id }.filter { it in sources }
        return read("recent shows", emptyList()) { db.recentShows(ids, hidden(), since, limit) }
    }

    /**
     * Playback or a watched change on this device, so lists don't wait for the next refresh. A mark that can't be written
     * waits for the next read of its library.
     */
    suspend fun noteProgress(ref: MediaRef, positionMs: Long, durationMs: Long, show: MediaRef? = null) {
        if (durationMs <= 0) return
        // The player gives a play finished at the credits as the full runtime, so the runtime alone is enough here.
        val points = tv.halko.app.player.WatchPoints(durationMs, creditsStartMs = null)
        when {
            points.finished(positionMs) -> noteWatched(ref, true, show)
            points.started(positionMs) ->
                if (guarded("progress", rows = null) { db.setProgress(ref, positionMs, show = show) } != null) _watched.update { it + 1 }
        }
    }

    /** A watched mark made on this device, as [noteProgress]. */
    suspend fun noteWatched(ref: MediaRef, watched: Boolean, show: MediaRef? = null) {
        if (guarded("watched", rows = null) { db.setWatched(ref, watched, show = show) } != null) _watched.update { it + 1 }
    }

    /** What one library holds, for suggesting its side menu section; null when it holds nothing catalogued yet. */
    suspend fun libraryContents(source: tv.halko.app.core.model.SourceId, library: String): tv.halko.app.data.sections.LibraryContents? {
        if (!upToDate()) return null
        return read("library contents", null) { db.libraryContents(source, library) }
    }

    /**
     * A library screen's scope: [libraries] merged (All servers) or one library's own copies, copies in server
     * priority order.
     */
    suspend fun scopeOf(libraries: List<tv.halko.app.core.model.Library>, merged: Boolean): TitleScope {
        val others = read("reader check", emptySet()) { readByOthers() }
        return scopeOf(libraries.filter { LibraryPlaces.keyOf(it) !in others }, merged, registry.sources.value.map { it.id })
    }

    /**
     * Which of [libraries] are waiting to be read again as the server's current user ([readByOthers]): [scopeOf] leaves
     * them out until then, so All servers can say it is still reading them.
     */
    suspend fun awaitingRead(libraries: List<tv.halko.app.core.model.Library>): List<tv.halko.app.core.model.Library> {
        val others = read("reader check", emptySet()) { readByOthers() }
        return libraries.filter { LibraryPlaces.keyOf(it) in others }
    }

    private fun scopeOf(libraries: List<tv.halko.app.core.model.Library>, merged: Boolean, priority: List<tv.halko.app.core.model.SourceId>) = TitleScope(
        libraries = libraries.map { it.ref.source to it.ref.itemId },
        types = libraries.map { it.type }.toSet(),
        priority = priority,
        merged = merged,
    )

    /**
     * Whether one library has been read into the catalogue yet, as the viewer's user on that server (until then its
     * screen pages from the server, as it does when the catalogue can't be read).
     */
    suspend fun synced(library: tv.halko.app.core.model.Library): Boolean =
        read("library read check", false) {
            db.synced(library.ref.source, library.ref.itemId) && LibraryPlaces.keyOf(library) !in readByOthers()
        }

    /** [scope]'s titles in order, as keys: a few bytes a title, whatever the library's size. */
    suspend fun spine(scope: TitleScope, filters: tv.halko.app.ui.library.LibraryFilters, sort: tv.halko.app.ui.library.SortChoice, limit: Int? = null): Spine =
        read("spine", Spine.EMPTY) { ReadLog.timed("spine ${sort.sort} ${scope.libraries.size} libraries", { it.size }) { db.spine(scope, filters, sort, limit = limit) } }

    /** The titles behind some of a spine's keys. */
    suspend fun window(scope: TitleScope, keys: Collection<Long>): Map<Long, MergedTitle> = read("window", emptyMap()) { db.window(scope, keys) }

    /** [scope]'s filter values and genre tiles. */
    suspend fun facets(scope: TitleScope): Pair<tv.halko.app.ui.library.LibraryFacets, List<tv.halko.app.ui.library.Category>> =
        read("facets", tv.halko.app.ui.library.LibraryFacets() to emptyList()) {
            val start = System.nanoTime()
            db.facets(scope).also { ReadLog.note("facets ${scope.libraries.size} libraries", ReadLog.ALWAYS, (System.nanoTime() - start) / 1_000_000) }
        }

    /**
     * Rows built from [scope]'s titles (Recently added, Top rated, the biggest [genres] and so on) in one pass that
     * holds only each row's best. Empty in light mode, or when the pass fails.
     */
    suspend fun builtRows(scope: TitleScope, genres: List<String>): List<tv.halko.app.core.model.Shelf> {
        if (safety.light()) return emptyList()
        val picker = tv.halko.app.ui.library.LibraryShelves.Picker(genres)
        read("built rows", null) {
            val start = System.nanoTime()
            var titles = 0
            db.forEachTitle(scope) { titles++; picker.offer(tv.halko.app.ui.library.LibraryViewModel.combined(it)) }
            ReadLog.note("built rows", titles, (System.nanoTime() - start) / 1_000_000)
        } ?: return emptyList()
        return picker.rows().map { it.copy(items = hydrate(it.items)) }
    }

    /** Which of [refs] and [names] (each a [TitleKey]) are films or shows in [libraries]: a calendar's scope. Null on failure. */
    suspend fun heldIn(
        libraries: List<tv.halko.app.core.model.Library>,
        refs: Collection<tv.halko.app.core.model.MediaRef>,
        names: Collection<String>,
    ): CatalogStore.Held? = guarded("calendar scope", rows = null) {
        val others = readByOthers()
        db.heldIn(libraries.filter { LibraryPlaces.keyOf(it) !in others }.map { it.ref.source to it.ref.itemId }, refs, names)
    }

    /**
     * [source]'s catalogued title with any of [ids], for servers that can't look titles up by id themselves (watch
     * history matches incoming plays with it). Every library counts, Off or read as another of the server's users: the
     * title is the same item on the server whoever read it, and leaving it out would drop the play.
     */
    suspend fun find(source: tv.halko.app.core.model.SourceId, type: MediaType, ids: tv.halko.app.core.model.ExternalIds): tv.halko.app.core.model.MediaRef? =
        read("find", null) { db.copies(type, ids, listOf(source)).firstOrNull()?.ref }

    /**
     * Which of [tmdbIds] the servers have, each with the highest-priority server's copy, read from the catalogue's id
     * index in one query rather than by asking each server. Titles in libraries that are Off or not read yet aren't
     * found. Null in light mode, when the catalogue may not be filled, and when it can't be read.
     */
    suspend fun owned(type: MediaType, tmdbIds: Collection<Long>): Map<Long, tv.halko.app.core.model.MediaRef>? {
        if (safety.light()) return null
        if (tmdbIds.isEmpty() || (type != MediaType.MOVIE && type != MediaType.SHOW)) return emptyMap()
        val priority = registry.sources.value.map { it.id }
        return read("owned", null) {
            ownedCopies(db.byExternalIds(type, emptyList(), tmdbIds, emptyList(), priority, hidden()), tmdbIds, priority)
        }
    }

    /**
     * The server copies of films and shows with any of these external ids ([wanted]), in the servers' priority order,
     * through the id indexes: the work follows the list, not the libraries. Only libraries this profile can see count
     * (Off ones and those read as another of the server's users are left out). Null in light mode or when the catalogue
     * can't be read, so a caller can tell "none" from "can't say".
     */
    suspend fun copiesWith(wanted: List<Pair<MediaType, tv.halko.app.core.model.ExternalIds>>): List<MediaItem>? {
        if (safety.light()) return null
        val wantedHere = wanted.filter { (type, ids) -> (type == MediaType.MOVIE || type == MediaType.SHOW) && !ids.isEmpty }
        if (wantedHere.isEmpty()) return emptyList()
        val priority = registry.sources.value.map { it.id }
        val rank = priority.withIndex().associate { (i, id) -> id to i }
        return read("watchlist copies", null) {
            val hidden = hidden()
            wantedHere.groupBy({ it.first }, { it.second }).flatMap { (type, ids) ->
                db.byExternalIds(type, ids.mapNotNull { it.imdb }, ids.mapNotNull { it.tmdb }, ids.mapNotNull { it.tvdb }, priority, hidden)
            }.sortedBy { rank[it.ref.source] ?: Int.MAX_VALUE }
        }
    }

    /** Every server copy of [item] (including itself when catalogued), for the details page's server picker. */
    suspend fun copiesOf(item: MediaItem): List<MediaItem> = read("copies", emptyList()) {
        val ids = registry.sources.value.map { it.id }
        val rank = ids.withIndex().associate { (i, id) -> id to i }
        db.copies(item.type, item.externalIds, ids, hidden()).sortedBy { rank[it.ref.source] ?: Int.MAX_VALUE }
    }

    companion object {
        const val TRAILER_TRIES = 18
        const val TRAILER_BATCH = 6
        const val TRAILER_WAIT_MS = 5_000L
        /** Films drawn at random from each half (sharing a genre, and not) to choose trailers from. */
        const val TRAILER_SAMPLE = 200
        private const val FILL_WAIT_MS = 10_000L
        private const val STALE_MS = 6 * 60 * 60 * 1000L
        private const val SETTLE_MS = 2_000L
        /** The first wait before a library read as another user, whose read again failed, is tried again. */
        private const val RETRY_FIRST_MS = 5 * 60 * 1000L
        /** A server's reported changes are acted on once it has been quiet this long. */
        private const val CHANGES_SETTLE_MS = 30_000L
        private const val CHECK_TICK_MS = 60_000L

        /** For each of [wanted], the copy in [items] on the highest-priority server (servers [priority] doesn't name last). */
        fun ownedCopies(
            items: List<MediaItem>,
            wanted: Collection<Long>,
            priority: List<tv.halko.app.core.model.SourceId>,
        ): Map<Long, tv.halko.app.core.model.MediaRef> {
            val asked = wanted.toSet()
            val rank = priority.withIndex().associate { (i, id) -> id to i }
            return items.filter { it.externalIds.tmdb in asked }
                .groupBy { it.externalIds.tmdb!! }
                .mapValues { (_, copies) -> copies.minBy { rank[it.ref.source] ?: Int.MAX_VALUE }.ref }
        }
        private const val OFF_SETTLE_MS = 4_000L

        /**
         * Groups copies of the same title (same type and a shared IMDb/TMDB/TVDB id); items without ids stay separate.
         * Each title's copies follow server [priority] (servers it doesn't name last), so the primary copy is the
         * highest-priority server's.
         */
        fun merge(items: List<MediaItem>, priority: List<tv.halko.app.core.model.SourceId> = emptyList()): List<MergedTitle> {
            val links = CatalogGroups.Groups(items.size)
            val byKey = HashMap<String, Int>()
            for ((index, item) in items.withIndex()) {
                val keys = listOfNotNull(
                    item.externalIds.imdb?.let { "imdb:$it" },
                    item.externalIds.tmdb?.let { "tmdb:$it" },
                    item.externalIds.tvdb?.let { "tvdb:$it" },
                ).map { "${item.type}:$it" }
                for (key in keys) byKey.putIfAbsent(key, index)?.let { links.union(index, it) }
            }
            // A later copy may have joined two groups. Gather them in the original order.
            val groups = items.indices.groupBy({ links.find(it) }, { items[it] }).values
            if (priority.isEmpty()) return groups.map { MergedTitle(it.first(), it) }
            val rank = priority.withIndex().associate { (i, id) -> id to i }
            return groups.map { group ->
                val ordered = if (group.size > 1) group.sortedBy { rank[it.ref.source] ?: Int.MAX_VALUE } else group
                MergedTitle(ordered.first(), ordered)
            }
        }
    }
}
