// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.home

import tv.halko.app.data.smart.SmartList
import kotlinx.coroutines.flow.collectIndexed
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.Programme
import tv.halko.app.data.HomeAggregator
import tv.halko.app.data.HomeContent
import tv.halko.app.data.HomeRow
import tv.halko.app.data.SourceRegistry
import tv.halko.app.data.settings.HomeLayout
import tv.halko.app.data.settings.HomeRowType
import tv.halko.app.data.sync.SyncManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A live channel and what's on it now, for the home screen's "On now" row. */
data class OnNowCard(val channel: Channel, val programme: Programme?)

/** One row on the home screen, in the order chosen in Settings › Appearance. */
sealed interface HomeSection {
    val key: String

    data class Media(val row: HomeRow) : HomeSection {
        override val key: String get() = row.id
    }

    data class OnNow(val cards: List<OnNowCard>) : HomeSection {
        override val key: String get() = "on-now"
    }
}

sealed interface HomeUiState {
    data object Loading : HomeUiState
    /** No sources configured yet: show onboarding. */
    data object NoSources : HomeUiState
    data class Content(
        val sections: List<HomeSection>,
        val failedSourceCount: Int,
        /** Titles that take turns in the featured spot; empty when it's switched off. */
        val featured: List<MediaItem> = emptyList(),
        /**
         * The rows came first and the featured titles are still being chosen. The featured title is where Home starts,
         * so the TV waits for it before putting focus anywhere.
         */
        val featuredPending: Boolean = false,
    ) : HomeUiState {
        val isEmpty: Boolean get() = sections.isEmpty() && featured.isEmpty()
    }
}

/**
 * Libraries ("server/library") outside Movies and TV Shows (in a section, or hidden) in [outside]: their titles stay off
 * Home (no recently added row, never the featured title, nothing in smart or online-list rows); null while still unknown,
 * when those rows wait. While the places come from a saved copy, [known] holds the libraries it has: one new since then
 * has no recently-added row (so it can't be featured) until its place is known. Null when every library's place is known.
 * Both in one value, so Home never sees one updated without the other.
 */
data class LibraryPlacesForHome(val outside: Set<String>?, val known: Set<String>? = null)

@OptIn(kotlinx.coroutines.FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val registry: SourceRegistry,
    private val aggregator: HomeAggregator,
    private val syncManager: SyncManager? = null,
    /** Receives Continue watching after each load (published to the TV launcher's Watch Next row). */
    private val onDeckLoaded: (List<MediaItem>) -> Unit = {},
    private val layout: Flow<HomeLayout> = flowOf(HomeLayout()),
    private val smartLists: Flow<List<SmartList>> = flowOf(emptyList()),
    /** Bumps as the local catalogue changes, so smart lists catch up. */
    private val catalogRevision: Flow<Int> = flowOf(0),
    /** The rows the given smart lists make from the catalogue, leaving out the libraries given. */
    private val smartRows: suspend (List<SmartList>, Set<String>) -> List<HomeRow> = { _, _ -> emptyList() },
    /** The online lists switched on, and the rows they make from the catalogue, leaving out the libraries given. */
    private val onlineLists: Flow<List<tv.halko.app.data.lists.OnlineList>> = flowOf(emptyList()),
    private val onlineRows: suspend (List<tv.halko.app.data.lists.OnlineList>, Set<String>) -> List<HomeRow> = { _, _ -> emptyList() },
    /** Where the libraries are, as far as Home needs to know: see [LibraryPlacesForHome]. */
    private val libraryPlaces: Flow<LibraryPlacesForHome> = flowOf(LibraryPlacesForHome(emptySet())),
    /** Whether Discover is set up, so Trending now can lead to it. */
    private val discoverReady: suspend () -> Boolean = { false },
    /** Titles on the servers that are trending worldwide, most widely first, leaving out copies in the given set. */
    private val trending: suspend (Set<MediaRef>) -> List<MediaItem> = { emptyList() },
    /**
     * Every catalogued title in a library outside Movies and TV Shows, and in the given libraries ("server/library"), whose
     * place isn't known yet: never featured.
     */
    private val excludedTitles: suspend (Set<String>) -> Set<MediaRef> = { emptySet() },
    /** Every library the catalogue has read ("server/library"); null when it can't be read. */
    private val catalogLibraries: suspend () -> Set<String>? = { emptySet() },
    /** Favourite and recent live channels with what's on now; empty without IPTV. */
    private val onNow: suspend () -> List<OnNowCard> = { emptyList() },
    /** Loads the first pictures into the cache, so Home is drawn finished when the launch screen goes. */
    private val warmImages: suspend (List<String>) -> Unit = {},
    /** Light mode skips the rows built from the catalogue; an out-of-memory error in one is noted for the next start. */
    private val safety: tv.halko.app.data.catalog.HeapSafety = tv.halko.app.data.catalog.HeapSafety.NONE,
    /**
     * Returns once the saved servers have been read at start-up (or the wait has given up). Until then the server list is
     * empty, which is not the same as having none.
     */
    private val serversRead: suspend () -> Unit = {},
    /** The catalogue's external ids for the given shows, so one episode on several servers is one Continue watching card. */
    private val showIds: suspend (Set<MediaRef>) -> Map<MediaRef, tv.halko.app.core.model.ExternalIds> = { emptyMap() },
    /** The servers' calendars between two days, for Coming soon. */
    private val calendar: suspend (java.time.LocalDate, java.time.LocalDate) -> List<tv.halko.app.core.model.CalendarEntry> = { _, _ -> emptyList() },
    private val clock: () -> Long = System::currentTimeMillis,
    /** The launch screen waits for the featured title: on a TV, where Home starts. A phone holds its place instead. */
    private val launchWaitsForFeatured: Boolean = true,
) : ViewModel() {

    private val _state = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private val refreshes = MutableStateFlow(0)

    /** Puts the rows together again from what the servers last sent, without asking them (Coming soon arrived). */
    private val redraws = MutableStateFlow(0)

    /** The answers a new fetch was last asked for after a skipped library came back: asked once for each. */
    @Volatile private var refetchedFor: tv.halko.app.data.HomeAggregator.Fetched? = null

    /** The libraries outside Movies and TV Shows, once known: the next fetch doesn't ask them for Recently added. */
    @Volatile private var knownHidden: Set<String>? = null

    /** What the servers sent for one set of servers and rows chosen. */
    private class Fetch(
        val sources: List<tv.halko.app.provider.MediaSource>,
        val layout: HomeLayout,
        val live: List<OnNowCard>,
        val fetched: tv.halko.app.data.HomeAggregator.Fetched,
    )

    /** What the last full load produced, so a change to the rows' order or visibility can show at once. */
    private class Pass(
        val content: HomeContent,
        val onNow: List<OnNowCard>,
        val smart: List<HomeRow>,
        val online: List<HomeRow>,
        val featured: List<MediaItem>,
        val trending: HomeRow?,
        /** What the servers had sent, so a redraw from the same answers keeps the featured titles. */
        val fetched: tv.halko.app.data.HomeAggregator.Fetched?,
        /** The calendar entries behind Coming soon, so each redraw filters them against the clock as it is then. */
        val comingSoon: List<tv.halko.app.core.model.CalendarEntry>?,
        /** What [content] was put together with, so a new day limit can put it together again from [fetched]. */
        val hidden: Set<String>? = null,
        val known: Set<String>? = null,
        val continueWithinDays: Int = 0,
    )

    @Volatile private var lastPass: Pass? = null

    /**
     * The watchlist from a sync service, matched against the servers. On a large library the first match reads the
     * whole library and can take minutes, so Home waits a few seconds, shows the rest, and loads again when it arrives.
     */
    private val externalWatchlist = SlowStep<List<MediaItem>>(
        viewModelScope, WATCHLIST_WAIT_MS, emptyList(),
    ) { refreshes.update { it + 1 } }

    /** Reload rows, e.g. when returning from the player with new progress. */
    fun refresh() {
        refreshes.value++
    }

    /** Changes when a title is added to or taken off Halko's watchlist, so the Watchlist row is matched again. */
    @Volatile private var watchlistRevision = 0L

    init {
        // An add or removal anywhere (a title page, Discover, a sync) redraws Home's Watchlist row.
        syncManager?.local?.let { list ->
            viewModelScope.launch {
                list.data.map { d -> d.entries.size.toLong() * 31 + (d.entries.maxOfOrNull { it.addedAt } ?: 0) }
                    .distinctUntilChanged()
                    .collectIndexed { i, rev ->
                        watchlistRevision = rev
                        if (i > 0) refresh()
                    }
            }
        }
        // Once Home has something to show, give it a moment to draw, then let the launch screen go.
        viewModelScope.launch {
            val first = _state.first { s -> s !is HomeUiState.Loading }
            tv.halko.app.ui.common.SplashGate.mark("home has content")
            if (first is HomeUiState.Content) {
                awaitFirstScreen(_state, first, FIRST_SCREEN_MS, launchWaitsForFeatured) { warmImages(firstScreenImages(it)) }
            }
            kotlinx.coroutines.delay(150)
            tv.halko.app.ui.common.SplashGate.release()
        }
        // Hiding, showing or moving a row: draw it again from what is already loaded, without waiting for the servers.
        // The full load that follows fills in anything the change needs that wasn't loaded.
        viewModelScope.launch {
            layout.collect { changed ->
                val pass = lastPass ?: return@collect
                if (_state.value !is HomeUiState.Content) return@collect
                val pending = (_state.value as? HomeUiState.Content)?.featuredPending == true
                // A new day limit for Continue watching: put the rows together again from what the servers sent.
                val content = pass.fetched?.takeIf { changed.continueWithinDays != pass.continueWithinDays }?.let { fetched ->
                    aggregator.assemble(fetched, pass.hidden, pass.known, continueWithinDays = changed.continueWithinDays)
                        .withWatchlistEnd(saved = pass.content.rows.any { it.end == HomeRow.End.WATCHLIST })
                } ?: pass.content
                arrange(content, changed, pass.onNow, pass.smart, pass.online, pass.featured, pass.trending, soonRow(pass.comingSoon))
                    .takeUnless { it.isEmpty }?.let { _state.value = it.copy(featuredPending = pending && changed.featured) }
            }
        }
        viewModelScope.launch {
            // Home stays loading (under the launch screen) until it can tell an empty server list from no servers.
            tv.halko.app.data.diagnostics.StartTiming.timed({ "home: wait for start-up" }) { serversRead() }
            val catalogue = catalogRevision.debounce { if (it == 0) 0L else CATALOGUE_SETTLE_MS }
            val allLists = combine(smartLists, onlineLists, libraryPlaces) { smart, online, places -> Triple(smart, online, places) }
            // Two stages: the servers are asked only when the servers, the rows chosen or a refresh change. The libraries
            // outside Movies and TV Shows, the lists and the catalogue only change how the rows are put together, so
            // they redraw from what the servers already sent.
            // The catalogue stays with the servers: a title marked watched changes it, and Continue watching must be asked
            // again; a finished sync brings the show ids that match one episode across servers.
            val fetches = combine(registry.sources, refreshes, layout, catalogue) { sources, _, layout, _ -> sources to layout }
                .flatMapLatest { (sources, layout) -> channelFlow<Fetch?> {
                    val live = if (HomeRowType.ON_NOW in layout.shownRows) tv.halko.app.provider.runCatchingCancellable { tv.halko.app.data.diagnostics.StartTiming.timed({ "home: on now" }) { onNow() } }.getOrDefault(emptyList()) else emptyList()
                    if (sources.isEmpty() && live.isEmpty()) {
                        send(null)
                        return@channelFlow
                    }
                    if (_state.value !is HomeUiState.Content) _state.value = HomeUiState.Loading
                    send(Fetch(sources, layout, live, tv.halko.app.data.diagnostics.StartTiming.timed({ "home: server requests" }) { aggregator.fetch(
                        sources,
                        // Keyed by the servers and the profile's sync settings, so a switch never picks up the last profile's match.
                        extraWatchlist = {
                            externalWatchlist.get(Triple(sources.map { it.id }, syncManager?.settings?.value, watchlistRevision)) {
                                syncManager?.watchlistItems(sources).orEmpty()
                            }
                        },
                        // Recently added rows are off by default; new titles feed the featured title and, if chosen, those
                        // rows, from Movies and TV Shows libraries only (left out when the rows are put together).
                        recentlyAdded = layout.featured || HomeRowType.RECENTLY_ADDED in layout.shownRows,
                        favouritesRow = HomeRowType.FAVOURITES in layout.shownRows,
                        serverRows = HomeRowType.SERVER_ROWS in layout.shownRows,
                        showIds = showIds,
                        nextUpSinceEpochMs = tv.halko.app.data.ContinueAge.since(layout.continueWithinDays, System.currentTimeMillis()),
                        early = { send(Fetch(sources, layout, live, it)) },
                        skipLibraries = { knownHidden.orEmpty() },
                    ) }))
                } }
            combine(fetches, allLists, redraws) { fetch, lists, _ -> fetch to lists }.collectLatest { (fetch, both) ->
                if (fetch == null) {
                    _state.value = HomeUiState.NoSources
                    return@collectLatest
                }
                val (sources, layout, live) = Triple(fetch.sources, fetch.layout, fetch.live)
                val (lists, online, placesNow) = both
                val known = placesNow.known
                // While the places come from the saved copy, a catalogued library it doesn't have is new since then: its
                // titles are kept off Home like those outside Movies and TV Shows until its place is known.
                // Can't tell which are new (the catalogue can't be read): wait, as when the places aren't known.
                val catalogued = if (placesNow.outside != null && known != null) guarded { catalogLibraries() } else emptySet()
                val unplaced = catalogued?.minus(known.orEmpty()).orEmpty()
                val hidden = if (catalogued == null) null else placesNow.outside?.plus(unplaced)
                knownHidden = hidden
                // A library left out of the last fetch is back in Movies or TV Shows: ask the servers for its titles.
                if (hidden != null && fetch.fetched !== refetchedFor && fetch.fetched.skipped.any { it !in hidden }) {
                    refetchedFor = fetch.fetched
                    refresh()
                }
                val content = aggregator.assemble(fetch.fetched, hidden, known, continueWithinDays = layout.continueWithinDays)
                    .withWatchlistEnd(saved = syncManager?.local?.run { read(profileId) }?.entries?.isNotEmpty() == true)
                val light = safety.light()
                // The server rows are enough to show: the rows built from the catalogue fill in as each is ready. (An
                // empty Home waits, so it isn't taken for having nothing.)
                if (_state.value !is HomeUiState.Content) {
                    arrange(content, layout, live, emptyList(), emptyList()).takeUnless { it.isEmpty }
                        ?.let { _state.value = it.copy(featuredPending = layout.featured) }
                }
                val wanted = lists.filter { list -> layout.rows.any { it.list == list.id && it.shown } }
                // Like the featured titles below: nothing until the libraries outside Movies and TV Shows are known.
                val smart = if (light || wanted.isEmpty() || hidden == null) emptyList() else guarded { smartRows(wanted, hidden) }.orEmpty()
                val onlineWanted = online.filter { list -> layout.rows.any { it.type == HomeRowType.ONLINE_LIST && it.list == list.id && it.shown } }
                val onlineShown = if (light || onlineWanted.isEmpty() || hidden == null) emptyList() else guarded { onlineRows(onlineWanted, hidden) }.orEmpty()
                // The featured titles and Trending now draw on the same charts, read from the device. Nothing until the
                // libraries outside Movies and TV Shows are known, so none of their titles slips through meanwhile.
                val wantsTrending = HomeRowType.TRENDING in layout.shownRows
                val excluded = if (light || hidden == null || !(layout.featured || wantsTrending)) null else guarded { excludedTitles(unplaced) }
                val hot = excluded?.let { guarded { trending(it) } }.orEmpty()
                // New titles feed the featured title: it waits for Recently added, so it isn't chosen twice.
                val featuredReady = hidden != null && !fetch.fetched.recentPending
                // A redraw from the same answers (the places or lists changed) keeps the featured titles while none of them
                // has been moved out of Movies and TV Shows, so the one on screen doesn't change under the viewer.
                val kept = lastPass?.takeIf { it.fetched === fetch.fetched }?.featured?.takeIf { titles ->
                    titles.isNotEmpty() && excluded != null && titles.none { it.ref in excluded }
                }
                val featuredTitles = kept ?: excluded?.takeIf { layout.featured && featuredReady }?.let { guarded { featured(content, layout, hot, it) } }.orEmpty()
                val trendingShown = if (wantsTrending) trendingRow(hot, discover = guarded { discoverReady() } == true) else null
                val soon = if (light || HomeRowType.COMING_SOON !in layout.shownRows) null else guarded { comingSoon(sources) }
                _state.value = arrange(content, layout, live, smart, onlineShown, featuredTitles, trendingShown, soonRow(soon))
                    .copy(featuredPending = featuredStillPending(layout.featured, light, placementsKnown = featuredReady))
                lastPass = Pass(content, live, smart, onlineShown, featuredTitles, trendingShown, fetched = fetch.fetched, comingSoon = soon,
                    hidden = hidden, known = known, continueWithinDays = layout.continueWithinDays)
                // Home got through the reads that closed the app before: this start counts as good (not until Recently added is in).
                if (!fetch.fetched.recentPending) safety.loaded()
                val continueWatching = content.rows.firstOrNull { it.kind == HomeRow.Kind.CONTINUE_WATCHING }?.items.orEmpty()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { onDeckLoaded(continueWatching) }
            }
        }
    }

    /**
     * Coming soon from the servers' calendars. Each server asks its own calendar (and Plex shows go to TMDB), which can
     * take a while, so Home waits a few seconds, shows the rest, and loads again when the entries arrive. The entries
     * are kept for [COMING_SOON_KEEP_MS] while the servers and the day stay the same; the row is made from them at each
     * redraw ([soonRow]), so an episode that has aired since drops out. The servers are part of the key as objects, not
     * by id: a profile switch builds new ones (another user on the same server), and that reads again.
     */
    private val comingSoonStep = SlowStep<List<tv.halko.app.core.model.CalendarEntry>?>(viewModelScope, WATCHLIST_WAIT_MS, null) {
        redraws.update { it + 1 }
    }

    private suspend fun comingSoon(sources: List<Any>): List<tv.halko.app.core.model.CalendarEntry>? {
        val now = clock()
        val today = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        return comingSoonStep.get(Triple(sources, today, now / COMING_SOON_KEEP_MS)) {
            calendar(today, today.plusDays(ComingSoon.DAYS))
        }
    }

    /** Coming soon as of now, from the entries read. */
    private fun soonRow(entries: List<tv.halko.app.core.model.CalendarEntry>?): HomeRow? {
        entries ?: return null
        val now = clock()
        val zone = java.time.ZoneId.systemDefault()
        return ComingSoon.row(entries, java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate(), now, zone)
    }

    /** Runs a step that reads the catalogue; a failure leaves it out, and running out of memory is noted for the next start. */
    private suspend fun <T> guarded(block: suspend () -> T): T? = try {
        block()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: OutOfMemoryError) {
        safety.memoryError()
        null
    } catch (e: Exception) {
        null
    }

    /** The pictures visible on the first screen: the featured title, then the first rows. */
    private fun firstScreenImages(content: HomeUiState.Content): List<String> = buildList {
        content.featured.take(2).forEach { add(it.artwork.backdrop); add(it.artwork.logo) }
        content.sections.filterIsInstance<HomeSection.Media>().take(3).forEach { section ->
            section.row.items.take(6).forEach { add(it.artwork.thumb ?: it.artwork.poster ?: it.artwork.backdrop) }
        }
    }.filterNotNull().distinct()

    /** The featured titles: [hot] (trending titles the servers have), then new and recommended ones, none of [excluded]. */
    private fun featured(content: HomeContent, layout: HomeLayout, hot: List<MediaItem>, excluded: Set<MediaRef>): List<MediaItem> {
        val fresh = content.rows.filter { it.kind == HomeRow.Kind.RECENTLY_ADDED }.map { it.items } +
            content.rows.filter { it.kind == HomeRow.Kind.RECOMMENDED }.map { it.items }
        return tv.halko.app.data.FeaturedPicks.pick(hot, fresh, excluded, layout.featuredCount)
    }

    companion object {
        private const val CATALOGUE_SETTLE_MS = 3_000L
        /** The longest Home waits for the watchlist to be matched against the servers before it shows the rest. */
        private const val WATCHLIST_WAIT_MS = 3_000L
        /** The longest the launch screen waits for the rest of the first screen once the first rows are there. */
        private const val FIRST_SCREEN_MS = 2_000L

        /** Fewer matches than this and there is no Trending now row. */
        private const val TRENDING_MINIMUM = 6

        private const val COMING_SOON_KEEP_MS = 30 * 60_000L

        /** The Trending now row from the trending titles the servers have, or null when there are too few. */
        fun trendingRow(items: List<MediaItem>, discover: Boolean): HomeRow? =
            if (items.size < TRENDING_MINIMUM) null
            else HomeRow(HomeRow.Kind.TRENDING, items.take(tv.halko.app.data.lists.ListMatcher.ROW_LIMIT), end = if (discover) HomeRow.End.DISCOVER else null)

        /**
         * Whether the featured titles are still to come after a full pass: they are chosen only once it is known which
         * libraries sit outside Movies and TV Shows ([placementsKnown]), and not at all while Home is kept light.
         */
        fun featuredStillPending(featuredOn: Boolean, light: Boolean, placementsKnown: Boolean): Boolean =
            featuredOn && !light && !placementsKnown

        /**
         * Waits for the rest of the first screen once Home has its first rows ([first]), so nothing drops in or moves as
         * the launch screen goes: the featured title ([featured]), which comes after the rows and pushes them down, and
         * the pictures.
         * [limitMs] at most for all of it, so a slow server doesn't hold the launch screen.
         */
        internal suspend fun awaitFirstScreen(
            state: Flow<HomeUiState>,
            first: HomeUiState.Content,
            limitMs: Long,
            featured: Boolean = true,
            warm: suspend (HomeUiState.Content) -> Unit,
        ) {
            kotlinx.coroutines.withTimeoutOrNull(limitMs) {
                launch { warm(first) }
                if (!featured) return@withTimeoutOrNull
                val whole = state.first { it !is HomeUiState.Content || !it.featuredPending }
                if (whole is HomeUiState.Content && whole != first) warm(whole)
            }
        }

        /** Puts the loaded rows in the user's order, leaving out hidden and empty ones. */
        fun arrange(
            content: HomeContent,
            layout: HomeLayout,
            onNow: List<OnNowCard>,
            smart: List<HomeRow> = emptyList(),
            online: List<HomeRow> = emptyList(),
            featured: List<MediaItem> = emptyList(),
            trending: HomeRow? = null,
            comingSoon: HomeRow? = null,
        ): HomeUiState.Content {
            // A server's own row of the same name would say the same thing twice.
            val ours = trending?.takeIf { HomeRowType.TRENDING in layout.shownRows }
            val sections = layout.rows.filter { it.shown }.flatMap { pref ->
                when (pref.type) {
                    HomeRowType.SMART_LIST -> smart.filter { it.id == pref.key && !it.isEmpty }.map { HomeSection.Media(it) }
                    HomeRowType.ONLINE_LIST -> online.filter { it.id == pref.key && !it.isEmpty }.map { HomeSection.Media(it) }
                    HomeRowType.ON_NOW -> listOfNotNull(onNow.takeIf { it.isNotEmpty() }?.let { HomeSection.OnNow(it) })
                    HomeRowType.CONTINUE_WATCHING -> media(content, HomeRow.Kind.CONTINUE_WATCHING)
                    HomeRowType.RECENTLY_ADDED -> media(content, HomeRow.Kind.RECENTLY_ADDED)
                    HomeRowType.WATCHLIST -> media(content, HomeRow.Kind.WATCHLIST)
                    HomeRowType.RECOMMENDED -> media(content, HomeRow.Kind.RECOMMENDED)
                    HomeRowType.FAVOURITES -> media(content, HomeRow.Kind.FAVOURITES)
                    HomeRowType.SERVER_ROWS -> media(content, HomeRow.Kind.SERVER)
                        .filterNot { ours != null && (it as HomeSection.Media).row.title.trim().equals(ours.title, ignoreCase = true) }
                    HomeRowType.TRENDING -> listOfNotNull(ours?.let { HomeSection.Media(it) })
                    HomeRowType.COMING_SOON -> listOfNotNull(comingSoon?.takeUnless { it.isEmpty }?.let { HomeSection.Media(it) })
                }
            }
            return HomeUiState.Content(
                sections = sections,
                failedSourceCount = content.failedSources.size,
                featured = if (layout.featured) featured else emptyList(),
            )
        }

        private fun media(content: HomeContent, kind: HomeRow.Kind): List<HomeSection> =
            content.rows.filter { it.kind == kind && !it.isEmpty }.map { HomeSection.Media(it) }
    }
}
