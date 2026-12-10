// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.TitleDetails
import tv.halko.app.data.SourceRegistry
import tv.halko.app.data.catalog.CatalogManager
import tv.halko.app.data.attempt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

sealed interface DetailState {
    data object Loading : DetailState
    data class Failed(val message: String) : DetailState
    /** [children] are seasons of a show or episodes of a season. */
    data class Loaded(
        val item: MediaItem,
        val children: List<MediaItem>,
        val details: tv.halko.app.core.model.TitleDetails? = null,
        /** Other servers with this title, plus this one; empty when it's only on one server. */
        val servers: List<ServerCopy> = emptyList(),
        /** Box set / collection and similar titles, below the rest of the page. */
        val related: List<tv.halko.app.core.model.Shelf> = emptyList(),
        /** For a show or season: the episode its Play button starts. */
        val upNext: MediaItem? = null,
        /** For a show: the season tab that's open, and its episodes. */
        val selectedSeason: MediaRef? = null,
        val seasonEpisodes: List<MediaItem> = emptyList(),
        /** For an episode: the ones either side of it in the show. */
        val previousEpisode: MediaItem? = null,
        val nextEpisode: MediaItem? = null,
        /** Collections that hold this title ("Also in"). */
        val collections: List<tv.halko.app.core.model.MediaGroup> = emptyList(),
        /** This server's own entry, for "Available on" when services follow a title on one server. */
        val here: ServerCopy? = null,
        /** The viewer's streaming services that carry a film or show, in their order; empty unless they chose them. */
        val offers: List<tv.halko.app.discover.ServiceOffer> = emptyList(),
        /** Where a film or show can still be requested: places that serve a server without it. Empty hides the button. */
        val requestPlaces: List<tv.halko.app.data.discover.TargetState> = emptyList(),
        /** Progress on another server's copy when this one has none: Play resumes this copy there. */
        val resumeElsewhereMs: Long? = null,
    ) : DetailState
}

/** One server's copy of a title, for the "Available on" picker. */
/** [kind] is the server type, drawn as its logo before [serverName]. */
data class ServerCopy(val ref: MediaRef, val serverName: String, val current: Boolean, val kind: String? = null)

class DetailViewModel(
    private val registry: SourceRegistry,
    private val ref: MediaRef,
    private val catalog: CatalogManager? = null,
    private val serverName: (SourceId) -> String = { it.value },
    /** The server type, for its logo. */
    private val serverKind: (SourceId) -> String? = { null },
    /** A YouTube trailer id from TMDB, for titles whose server has no trailer. */
    private val trailerLookup: suspend (MediaType, Long) -> String? = { _, _ -> null },
    /** Scores from other sites (MDBList) to add to the server's own. */
    private val extraRatings: suspend (MediaItem) -> List<tv.halko.app.core.model.Rating> = { emptyList() },
    /** The server a show is being watched on (its series note), if any. */
    private val seriesServer: suspend (MediaItem) -> SourceId? = { null },
    /** Whether 4K copies may rank first (Settings › Playback › Quality › 4K). */
    allow4kFlow: kotlinx.coroutines.flow.Flow<Boolean> = kotlinx.coroutines.flow.flowOf(true),
    /** The viewer's streaming services that carry a title, by its TMDB id (one TMDB request, kept a while). */
    private val offersLookup: suspend (MediaType, Long) -> List<tv.halko.app.discover.ServiceOffer> = { _, _ -> emptyList() },
    /** Marks a title watched or not on every server that has it ([tv.halko.app.data.MediaActions.setWatched]). */
    private val setWatched: suspend (MediaItem, Boolean) -> Unit = { item, watched ->
        registry[item.ref.source]?.setWatched(item.ref, watched)
    },
    /** Where a title (by TMDB id) can be requested for a server that lacks it, given the servers that have it. */
    private val requestPlacesLookup: suspend (MediaType, Long, Set<SourceId>) -> List<tv.halko.app.data.discover.TargetState> = { _, _, _ -> emptyList() },
) : ViewModel() {

    /** The latest value of [allow4kFlow]; read when Play picks a copy. */
    @Volatile private var allow4k = true

    init {
        viewModelScope.launch { allow4kFlow.collect { allow4k = it } }
    }

    private val _redirect = MutableStateFlow<MediaRef?>(null)
    /**
     * Set when this show is being watched on another server that has it: the screen opens that copy instead.
     * Not for a show opened from a server's own library or picked under "Available on".
     */
    val redirect: StateFlow<MediaRef?> = _redirect.asStateFlow()

    private val _state = MutableStateFlow<DetailState>(DetailState.Loading)
    val state: StateFlow<DetailState> = _state.asStateFlow()

    private val _playOptions = MutableStateFlow(tv.halko.app.player.PlayOptionsStore[ref])
    /** Version, audio, subtitles and quality chosen before pressing Play. */
    val playOptions: StateFlow<tv.halko.app.player.PlayOptions> = _playOptions.asStateFlow()

    fun updatePlayOptions(change: (tv.halko.app.player.PlayOptions) -> tv.halko.app.player.PlayOptions) {
        val next = change(_playOptions.value)
        tv.halko.app.player.PlayOptionsStore[ref] = next
        _playOptions.value = next
    }

    /** The next Play starts at the beginning rather than resuming. */
    fun playFromStart() = tv.halko.app.player.PlayOptionsStore.playFromStart(ref)

    /** Other servers' copies of this title, with their own progress, from the last load. */
    @Volatile private var copies: List<MediaItem> = emptyList()

    /**
     * What Play on this page starts for [target]: for the page's own title, the copy this page shows (resuming where
     * it, or else another server's copy, was being watched), or with no progress anywhere the best version, then server
     * priority; the rest are kept as fallbacks.
     */
    fun playTarget(target: MediaRef): MediaRef {
        val item = (_state.value as? DetailState.Loaded)?.item ?: return target
        if (target != ref || copies.isEmpty()) return target
        val store = tv.halko.app.player.PlayOptionsStore
        val fromStart = store.isStartOver(ref)
        val priority = registry.sources.value.map { it.id }
        val order = tv.halko.app.data.catalog.CopyChoice.refsFor(
            opened = item,
            copies = copies,
            priority = priority,
            fromStart = fromStart,
            keepOpened = !store[ref].isDefault,
            allow4k = allow4k,
        )
        val chosen = order.first()
        tv.halko.app.player.PlayFallbacks[chosen] = order.drop(1)
        val elsewhere = elsewhereResume(item).takeIf { !fromStart && chosen == ref }
        if (elsewhere != null) {
            // This copy starts where another server's copy was being watched, and counts as a resume.
            tv.halko.app.player.PlayFallbacks.handOver(chosen, elsewhere, notice = null, resuming = true)
            return chosen
        }
        // A resume: the player asks before moving to another server, and starts that one here.
        val chosenCopy = if (chosen == ref) item else copies.firstOrNull { it.ref == chosen }
        tv.halko.app.player.PlayFallbacks.resumeAt(
            chosen,
            chosenCopy?.watchState?.takeIf { !fromStart && !it.watched && it.positionMs > 0 }?.positionMs,
        )
        if (fromStart && chosen != ref) {
            store.takeStartOver(ref)
            store.playFromStart(chosen)
        }
        return chosen
    }

    private var loadJob: kotlinx.coroutines.Job? = null

    /** Writes one load step's fields into the page as it is now, so a step never puts back anything changed meanwhile. */
    private inline fun step(change: (DetailState.Loaded) -> DetailState.Loaded) {
        _state.update { (it as? DetailState.Loaded)?.let(change) ?: it }
    }

    /**
     * Called on every resume so progress from the player shows straight away. A new load replaces one still running,
     * so an older answer never overwrites a newer one.
     */
    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val source = registry[ref.source]
            if (source == null) {
                _state.value = DetailState.Failed("This server is no longer available.")
                return@launch
            }
            val item = attempt { source.item(ref) }
            if (item == null) {
                _state.value = DetailState.Failed("Couldn't load this title. Check the server is online.")
                return@launch
            }
            val children = if (item.type == MediaType.SHOW || item.type == MediaType.SEASON) {
                attempt { source.children(ref) }.orEmpty()
            } else {
                emptyList()
            }
            val previous = _state.value as? DetailState.Loaded
            _state.value = DetailState.Loaded(
                item, children, previous?.details, previous?.servers.orEmpty(), previous?.related.orEmpty(),
                upNext = previous?.upNext,
                selectedSeason = previous?.selectedSeason,
                seasonEpisodes = previous?.seasonEpisodes.orEmpty(),
                previousEpisode = previous?.previousEpisode,
                nextEpisode = previous?.nextEpisode,
                collections = previous?.collections.orEmpty(),
                here = previous?.here,
                offers = previous?.offers.orEmpty(),
                requestPlaces = previous?.requestPlaces.orEmpty(),
                // From the copies the last load found, so the button doesn't flick to "Play" while they're read again.
                resumeElsewhereMs = elsewhereResume(item),
            )
            when (item.type) {
                MediaType.SHOW -> {
                    val upNext = attempt { source.upNext(ref) }
                    // Open the season the next episode is in; otherwise the first real season.
                    val season = previous?.selectedSeason?.takeIf { s -> children.any { it.ref == s } }
                        ?: children.firstOrNull { upNext != null && it.seasonNumber == upNext.seasonNumber }?.ref
                        ?: children.firstOrNull { it.seasonNumber != 0 }?.ref
                        ?: children.firstOrNull()?.ref
                    val episodes = season?.let { attempt { source.children(it) } }.orEmpty()
                    seasonCache.clear()
                    if (season != null) seasonCache[season] = episodes
                    step {
                        // A season picked while this loaded stays picked.
                        if (it.selectedSeason != previous?.selectedSeason) it.copy(upNext = upNext)
                        else it.copy(upNext = upNext, selectedSeason = season, seasonEpisodes = episodes)
                    }
                }
                MediaType.SEASON -> step { it.copy(upNext = tv.halko.app.core.model.upNextEpisode(children)) }
                MediaType.EPISODE -> {
                    val before = attempt { source.previousEpisode(ref) }
                    val after = attempt { source.nextEpisode(ref) }
                    step { it.copy(previousEpisode = before, nextEpisode = after) }
                }
                else -> Unit
            }
            val servers = serversFor(item)
            step { it.copy(servers = servers, here = ServerCopy(ref, serverName(ref.source), current = true, kind = serverKind(ref.source))) }
            // Where else the viewer's own services carry it: after the servers, never instead of them.
            if (item.type == MediaType.MOVIE || item.type == MediaType.SHOW) {
                item.externalIds.tmdb?.let { tmdb ->
                    val offers = attempt { offersLookup(item.type, tmdb) }.orEmpty()
                    step { it.copy(offers = offers) }
                    // A server that lacks it can be asked for it (Seerr, or a server that takes requests).
                    val have = servers.map { it.ref.source }.toSet() + ref.source
                    // Its own step, so a slow Seerr never holds back the details below; a failed lookup keeps the last answer.
                    launch { attempt { requestPlacesLookup(item.type, tmdb, have) }?.let { places -> step { it.copy(requestPlaces = places) } } }
                }
            }
            var details = withTrailer(item, attempt { source.details(ref) } ?: previous?.details, previous?.details?.trailer)
            step { it.copy(details = details) }
            // Fill in the scores the server doesn't have (Metacritic, Letterboxd, Trakt…), keeping its own first.
            if (item.type == MediaType.MOVIE || item.type == MediaType.SHOW) {
                val more = attempt { extraRatings(item) }.orEmpty()
                val own = details?.ratings.orEmpty()
                val added = more.filter { r -> own.none { it.source == r.source } }
                if (added.isNotEmpty()) {
                    details = (details ?: TitleDetails()).copy(ratings = (own + added).sortedBy { it.source.ordinal })
                    step { it.copy(details = details) }
                }
            }
            // Related rows don't change while the page is open; fetch them once.
            if (previous?.related.isNullOrEmpty() && (item.type == MediaType.MOVIE || item.type == MediaType.SHOW)) {
                val related = attempt { source.related(ref) }.orEmpty()
                step { it.copy(related = related) }
                val collections = attempt { source.itemCollections(ref) }.orEmpty()
                step { it.copy(collections = collections) }
            }
        }
    }

    /** Fills in a TMDB (YouTube) trailer for films and shows when the server has none. */
    private suspend fun withTrailer(item: MediaItem, details: TitleDetails?, known: tv.halko.app.core.model.Trailer?): TitleDetails? {
        if (details?.trailer != null) return details
        // Page reloads on every return from the player; don't ask TMDB again.
        if (known != null) return (details ?: TitleDetails()).copy(trailer = known)
        if (item.type != MediaType.MOVIE && item.type != MediaType.SHOW) return details
        val tmdb = item.externalIds.tmdb ?: return details
        val youtube = attempt { trailerLookup(item.type, tmdb) } ?: return details
        return (details ?: TitleDetails()).copy(trailer = tv.halko.app.core.model.Trailer(youtubeId = youtube))
    }

    private val seasonCache = HashMap<MediaRef, List<MediaItem>>()
    private var seasonJob: kotlinx.coroutines.Job? = null

    /** Opens another season tab on a show page. */
    fun selectSeason(season: MediaRef) {
        val loaded = _state.value as? DetailState.Loaded ?: return
        if (loaded.selectedSeason == season) return
        val cached = seasonCache[season]
        _state.value = loaded.copy(selectedSeason = season, seasonEpisodes = cached.orEmpty())
        if (cached != null) return
        val source = registry[ref.source] ?: return
        seasonJob?.cancel()
        seasonJob = viewModelScope.launch {
            val episodes = attempt { source.children(season) }.orEmpty()
            seasonCache[season] = episodes
            val now = _state.value as? DetailState.Loaded ?: return@launch
            if (now.selectedSeason == season) _state.value = now.copy(seasonEpisodes = episodes)
        }
    }

    /** Another server's progress that Play on this page resumes [item] at; null when it has its own or there is none. */
    private fun elsewhereResume(item: MediaItem): Long? {
        if (item.type != MediaType.MOVIE || (item.watchState.positionMs > 0 && !item.watchState.watched)) return null
        return tv.halko.app.data.catalog.CopyChoice.resumePosition(item, copies, registry.sources.value.map { it.id })
    }

    private fun showElsewhereResume() = step { it.copy(resumeElsewhereMs = elsewhereResume(it.item)) }

    private suspend fun serversFor(item: MediaItem): List<ServerCopy> {
        if (item.type != MediaType.MOVIE && item.type != MediaType.SHOW) return emptyList()
        val found = catalog?.let { attempt { it.copiesOf(item) } }.orEmpty()
        copies = found
        showElsewhereResume()
        if (item.type == MediaType.SHOW && !tv.halko.app.data.series.ChosenServer.isChosen(ref)) {
            val home = attempt { seriesServer(item) }
            found.firstOrNull { it.ref.source == home && it.ref != ref }?.let { _redirect.value = it.ref }
        }
        // The catalogue's progress can be hours old and has no "last watched" time, which decides between two servers
        // with progress. Read each other copy from its server meanwhile, so Play picks the one really watched last
        // (when the opened copy has no progress of its own: one that has resumes there, as its button says).
        if (item.type == MediaType.MOVIE && found.size > 1) {
            viewModelScope.launch {
                val live = coroutineScope {
                    found.map { c ->
                        async {
                            if (c.ref == ref) c
                            else kotlinx.coroutines.withTimeoutOrNull(LIVE_COPY_MS) { attempt { registry[c.ref.source]?.item(c.ref) } } ?: c
                        }
                    }.awaitAll()
                }
                copies = live
                showElsewhereResume()
            }
        }
        return serverCopies(ref, found, serverName, serverKind)
    }

    fun toggleWatched() {
        val loaded = _state.value as? DetailState.Loaded ?: return
        viewModelScope.launch {
            attempt { setWatched(loaded.item, !loaded.item.watchState.watched) }
            load()
        }
    }
}

/**
 * One entry per server (the first copy found on each), current server first. Empty unless the title is on two or
 * more servers. When two servers share a display name, the library server's id disambiguates.
 */
fun serverCopies(
    current: MediaRef,
    copies: List<MediaItem>,
    serverName: (SourceId) -> String,
    serverKind: (SourceId) -> String? = { null },
): List<ServerCopy> {
    val perServer = copies.distinctBy { it.ref.source }.filter { it.ref.source != current.source }
    if (perServer.isEmpty()) return emptyList()
    val entries = listOf(ServerCopy(current, serverName(current.source), current = true, kind = serverKind(current.source))) +
        perServer.map { ServerCopy(it.ref, serverName(it.ref.source), current = false, kind = serverKind(it.ref.source)) }
    // Same name and same type (two "Home" Plex servers): the server's id tells them apart. A different type's logo does.
    val duplicated = entries.groupingBy { it.serverName to it.kind }.eachCount().filterValues { it > 1 }.keys
    return entries.map { if ((it.serverName to it.kind) in duplicated) it.copy(serverName = "${it.serverName} (${it.ref.source.value.take(6)})") else it }
}

/**
 * Every server that has a title found at [found], for a page that isn't one server's (Discover): none is "current",
 * so each opens its own title page. Names are told apart as [serverCopies] does.
 */
fun availableOn(
    found: MediaRef,
    copies: List<MediaRef>,
    serverName: (SourceId) -> String,
    serverKind: (SourceId) -> String? = { null },
): List<ServerCopy> {
    val refs = (listOf(found) + copies).distinctBy { it.source }
    val entries = refs.map { ServerCopy(it, serverName(it.source), current = false, kind = serverKind(it.source)) }
    val duplicated = entries.groupingBy { it.serverName to it.kind }.eachCount().filterValues { it > 1 }.keys
    return entries.map { if ((it.serverName to it.kind) in duplicated) it.copy(serverName = "${it.serverName} (${it.ref.source.value.take(6)})") else it }
}

/** The facts in the line under a title's name: the year (or the episode), the age rating and the runtime. */
fun MediaItem.metaFacts(country: String? = null): List<TitleFact> = listOfNotNull(
    plainFact(
        when {
            type == MediaType.EPISODE && seasonNumber != null && episodeNumber != null -> "S$seasonNumber · E$episodeNumber"
            else -> year?.toString()
        },
    ),
    ratedFact(contentRating, country),
    plainFact(runtimeMs?.takeIf { it > 0 && type != MediaType.SHOW && type != MediaType.SEASON }?.let(::formatRuntime)),
)

fun formatRuntime(ms: Long): String {
    val minutes = ms / 60_000
    return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"
}

/** Where Play resumes this copy: its own progress, else [elsewhereMs] (another server's copy); null to play from the start. */
fun MediaItem.resumesAt(elsewhereMs: Long? = null): Long? =
    watchState.positionMs.takeIf { it > 0 && !watchState.watched } ?: elsewhereMs?.takeIf { it > 0 }

/** Label for the primary action: resume where partially watched (here or, given [elsewhereMs], on another server), otherwise play. */
fun MediaItem.playLabel(elsewhereMs: Long? = null): String =
    resumesAt(elsewhereMs)?.let { "Resume from ${formatTimestamp(it)}" } ?: "Play"

fun formatTimestamp(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** How long the title page waits on each other server for its copy's current progress. */
private const val LIVE_COPY_MS = 3_000L
