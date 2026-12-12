// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.data.CryptoBox
import tv.halko.app.data.SourceRegistry
import tv.halko.app.data.settings.CountrySetting
import tv.halko.app.data.settings.resolveCountry
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.discover.ServiceGenre
import tv.halko.app.discover.ServiceSort
import tv.halko.app.discover.StreamingService
import tv.halko.app.discover.SeerrClient
import tv.halko.app.discover.TitleDetail
import tv.halko.app.discover.TmdbClient
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SyncIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Discover settings, shared by the household. Keys are stored encrypted. */
data class DiscoverSettings(
    val tmdbKey: String? = null,
    val region: String = defaultRegion(),
    /** The household's Seerr servers, each tied to the media server it serves; each profile signs in to them as itself ([SeerrAccounts]). */
    val seerrs: List<SeerrServer> = emptyList(),
) {
    val configured: Boolean get() = !tmdbKey.isNullOrBlank()
    val canRequest: Boolean get() = seerrs.isNotEmpty()

    companion object {
        fun defaultRegion(): String = resolveCountry(null, null, Locale.getDefault().country)
    }
}

data class DiscoverRow(val title: String, val items: List<DiscoverTitle>)

/** Somewhere the active profile can request a title, named by the server the title would arrive on. */
sealed interface RequestTarget {
    /** Stays the same across lookups, for telling targets apart. */
    val key: String
    val name: String
    /** The profile's servers a request here arrives on; empty when that isn't known (a Seerr tied to none). */
    val deliversTo: Set<tv.halko.app.core.model.SourceId>

    /** A server that takes requests itself (Silo). */
    data class Server(val source: MediaSource, override val name: String) : RequestTarget {
        override val key: String get() = "server:${source.id.value}"
        override val deliversTo: Set<tv.halko.app.core.model.SourceId> get() = setOf(source.id)
    }

    /** A Seerr, named by the server it is tied to (or its address when it is tied to none). */
    data class Seerr(
        val seerr: SeerrServer,
        override val name: String,
        override val deliversTo: Set<tv.halko.app.core.model.SourceId> = emptySet(),
    ) : RequestTarget {
        override val key: String get() = "seerr:${seerr.id}"
    }
}

/** Where a title stands at one request target; [status] is null when that target can't be reached. */
data class TargetState(val target: RequestTarget, val status: tv.halko.app.discover.RequestStatus?)

/** Discover's main page: the streaming services to browse, then the rows. */
data class DiscoverHome(val services: List<StreamingService>, val rows: List<DiscoverRow>)

/** A streaming service in Manage services, in the viewer's order; [shown] when it is one of "My services". */
data class ServiceChoice(val service: StreamingService, val shown: Boolean)

/**
 * Where the viewer's services show, chosen apart: offered on title pages ("Watch on"), and given a row on the
 * Services page. Each has a switch for all services and one per service; both are on by default.
 */
data class ServiceUses(
    val titles: Boolean = true,
    val rows: Boolean = true,
    val offTitles: Set<Int> = emptySet(),
    val offRows: Set<Int> = emptySet(),
) {
    fun onTitles(serviceId: Int): Boolean = titles && serviceId !in offTitles
    fun inRows(serviceId: Int): Boolean = rows && serviceId !in offRows

    fun withTitles(serviceId: Int, on: Boolean) = copy(offTitles = if (on) offTitles - serviceId else offTitles + serviceId)
    fun withRows(serviceId: Int, on: Boolean) = copy(offRows = if (on) offRows - serviceId else offRows + serviceId)
}

/**
 * The saved choice of services: "8,337,!9" keeps that order, "!" marks a hidden one. Services the choice doesn't
 * mention are added at the end, shown if they're featured; with nothing saved, the featured ones show (or the first
 * [defaultShown] when none is featured).
 */
internal fun applyServiceChoice(available: List<StreamingService>, saved: String?, defaultShown: Int): List<ServiceChoice> {
    if (saved.isNullOrBlank()) {
        val anyFeatured = available.any { it.featured }
        return available.mapIndexed { i, s -> ServiceChoice(s, if (anyFeatured) s.featured else i < defaultShown) }
    }
    val byId = available.associateBy { it.id }
    val listed = saved.split(',').mapNotNull { token ->
        val hidden = token.startsWith("!")
        token.removePrefix("!").trim().toIntOrNull()?.let { id -> byId[id]?.let { ServiceChoice(it, !hidden) } }
    }.distinctBy { it.service.id }
    return listed + available.filter { s -> listed.none { it.service.id == s.id } }.map { ServiceChoice(it, it.featured) }
}

/**
 * [choices] with one service added to or taken out of "My services". An added one goes after the last chosen service,
 * so it is last of the viewer's own; a removed one keeps its place. Unknown ids and no-change requests change nothing.
 */
internal fun withServiceChosen(choices: List<ServiceChoice>, serviceId: Int, chosen: Boolean): List<ServiceChoice> {
    val at = choices.indexOfFirst { it.service.id == serviceId }
    if (at < 0 || choices[at].shown == chosen) return choices
    if (!chosen) return choices.mapIndexed { i, c -> if (i == at) c.copy(shown = false) else c }
    val rest = choices.filterIndexed { i, _ -> i != at }
    val after = rest.indexOfLast { it.shown } + 1
    return rest.take(after) + choices[at].copy(shown = true) + rest.drop(after)
}

/** Discover's rows: the first general row, then a row for each service (none on the TV, where Services has them), then the rest. */
internal fun homeRows(general: List<DiscoverRow>, perService: List<DiscoverRow>): List<DiscoverRow> =
    general.take(1) + perService + general.drop(1)

internal fun encodeServiceChoice(choices: List<ServiceChoice>): String =
    choices.joinToString(",") { (if (it.shown) "" else "!") + it.service.id }

/**
 * The TMDB fetches behind one cached part of a page. A failed fetch gives an empty row, but marks the part
 * incomplete, so it isn't cached and the page can say why it is empty.
 */
internal class RowFetches {
    private val failures = java.util.concurrent.ConcurrentLinkedQueue<Exception>()

    /** True when every fetch worked (an empty answer counts as working). */
    val complete: Boolean get() = failures.isEmpty()

    /** The first failure, if any. */
    val failure: Exception? get() = failures.peek()

    suspend fun titles(block: suspend () -> List<DiscoverTitle>): List<DiscoverTitle> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        failures += e
        emptyList()
    }
}

/** [rows] without the empty ones; when none is left and a fetch failed, that failure is thrown instead. */
internal fun shownRows(rows: List<DiscoverRow>, fetches: List<RowFetches>): List<DiscoverRow> {
    val shown = rows.filter { it.items.isNotEmpty() }
    if (shown.isEmpty()) fetches.firstNotNullOfOrNull { it.failure }?.let { throw it }
    return shown
}

/**
 * Trending and streaming-service rows from TMDB, matched against the user's servers
 * by TMDB id so titles they already have can be played directly.
 */
class DiscoverRepository(
    private val dataStore: DataStore<Preferences>,
    private val client: OkHttpClient,
    private val registry: SourceRegistry,
    scope: CoroutineScope,
    /** Each profile's own Seerr sign-in; null leaves Seerr requests out. */
    private val seerrAccounts: SeerrAccounts? = null,
    /** The profile in use. */
    private val profileId: () -> String = { tv.halko.app.data.ProfileManager.DEFAULT_ID },
    /** The saved servers of the profile in use, for signing in to Seerr with their accounts. */
    private val profileServers: suspend () -> List<tv.halko.app.provider.SourceConfig> = { emptyList() },
    /** Every profile's saved servers, for the servers a Seerr can be tied to. */
    private val householdServers: suspend () -> List<tv.halko.app.provider.SourceConfig> = { profileServers() },
    /** The catalogue's answer to "which of these TMDB ids do the servers have" ([CatalogManager.owned]); null when it can't say. */
    private val owned: suspend (MediaType, Collection<Long>) -> Map<Long, MediaRef>? = { _, _ -> null },
) {
    val settings: StateFlow<DiscoverSettings> = dataStore.data.map { p ->
        DiscoverSettings(
            tmdbKey = p[TMDB_KEY]?.let(::decrypt),
            region = resolveCountry(p[CountrySetting.COUNTRY], p[CountrySetting.DISCOVER_REGION], Locale.getDefault().country),
            seerrs = SeerrTies.decode(p[SEERR_SERVERS]),
        )
    }.stateIn(scope, SharingStarted.Eagerly, DiscoverSettings())

    /** The saved choice and order of streaming services (see [applyServiceChoice]). */
    val savedServices: StateFlow<String?> =
        dataStore.data.map { it[SERVICES] }.stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * "My services" once the viewer has chosen or changed them themselves (Manage services, or adding or removing one
     * on its page), with each one's catalogue country; null before that. Until then nothing offers "Watch on".
     */
    val myServices: StateFlow<List<StreamingService>?> = dataStore.data.map { p ->
        if (p[SERVICES_CHOSEN] == true) decodeMyServices(p[MY_SERVICES].orEmpty()) else null
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** Where the viewer's services show: on title pages, and as rows on the Services page. */
    val serviceUses: StateFlow<ServiceUses> = dataStore.data.map { p ->
        ServiceUses(
            titles = p[SERVICES_ON_TITLES] != false,
            rows = p[SERVICES_IN_ROWS] != false,
            offTitles = p[SERVICES_OFF_TITLES].orEmpty().mapNotNull { it.toIntOrNull() }.toSet(),
            offRows = p[SERVICES_OFF_ROWS].orEmpty().mapNotNull { it.toIntOrNull() }.toSet(),
        )
    }.stateIn(scope, SharingStarted.Eagerly, ServiceUses())

    suspend fun setServiceUses(uses: ServiceUses) {
        dataStore.edit {
            it[SERVICES_ON_TITLES] = uses.titles
            it[SERVICES_IN_ROWS] = uses.rows
            it[SERVICES_OFF_TITLES] = uses.offTitles.map(Int::toString).toSet()
            it[SERVICES_OFF_ROWS] = uses.offRows.map(Int::toString).toSet()
        }
    }

    /** The viewer's services offered on title pages: chosen, and not switched off there. */
    private fun titleServices(): List<StreamingService>? =
        myServices.value?.let { mine -> serviceUses.value.let { uses -> mine.filter { uses.onTitles(it.id) } } }

    /** Settings: leave services whose app isn't installed off title pages. Off by default. */
    val hideMissingApps: StateFlow<Boolean> =
        dataStore.data.map { it[HIDE_MISSING_APPS] == true }.stateIn(scope, SharingStarted.Eagerly, false)

    suspend fun setHideMissingApps(hide: Boolean) {
        dataStore.edit { it[HIDE_MISSING_APPS] = hide }
    }

    /** The Services page's filter, for the whole device. */
    val servicesFilter: StateFlow<ServicesFilter> =
        dataStore.data.map { ServicesFilter.decode(it[SERVICES_FILTER]) }.stateIn(scope, SharingStarted.Eagerly, ServicesFilter())

    suspend fun saveServicesFilter(filter: ServicesFilter) {
        dataStore.edit { it[SERVICES_FILTER] = filter.encode() }
    }

    // Discover's main page is cached in parts, so showing or hiding a service only reassembles it.
    private val fixedRows = ConcurrentHashMap<String, Pair<Long, List<DiscoverRow>>>()
    private val popularOn = ConcurrentHashMap<String, Pair<Long, DiscoverRow>>()
    private val available = ConcurrentHashMap<String, Pair<Long, List<StreamingService>>>()
    private val pages = ConcurrentHashMap<String, Pair<Long, List<DiscoverRow>>>()
    private val serviceRows = ConcurrentHashMap<String, Pair<Long, List<DiscoverTitle>>>()
    // Which titles the servers have, for the servers registered now: a server added or removed, or another
    // profile's servers, start them afresh (see [localFor]).
    private val localCache = ConcurrentHashMap<String, MediaRef>()
    private val missing = ConcurrentHashMap.newKeySet<String>()
    private var localSources: List<MediaSource>? = null

    /** The servers registered now, with the caches cleared when they differ from those the caches were filled for. */
    private fun localFor(): List<MediaSource> = synchronized(localCache) {
        val now = registry.sources.value
        if (now !== localSources) {
            localCache.clear()
            missing.clear()
            localSources = now
        }
        now
    }

    /** Keeps an answer only while the servers it came from are still the registered ones. */
    private fun remember(sources: List<MediaSource>, write: () -> Unit) = synchronized(localCache) {
        if (localSources === sources) write()
    }

    init {
        // The cached rows, services and pages belong to one country: a change in Settings › Country starts them afresh.
        scope.launch {
            settings.map { it.region }.distinctUntilChanged().collect {
                fixedRows.clear()
                popularOn.clear()
                available.clear()
                pages.clear()
                serviceRows.clear()
            }
        }
    }

    private fun tmdb(s: DiscoverSettings = settings.value): TmdbClient? =
        s.tmdbKey?.let { TmdbClient(client, it, s.region) }

    /** TMDB with the viewer's key, or null without one. */
    fun tmdbClient(): TmdbClient? = tmdb()

    /** A show's last aired and next episode from TMDB; empty without a TMDB key. */
    suspend fun airings(tmdbId: Long): List<tv.halko.app.discover.TmdbAiring> = tmdb()?.airings(tmdbId).orEmpty()

    /** Validates the TMDB key before saving. Seerr servers are added and removed on their own ([addSeerr]). */
    suspend fun save(new: DiscoverSettings) {
        val key = new.tmdbKey?.trim().orEmpty()
        if (key.isEmpty()) throw ProviderException("Paste your TMDB API key or read access token.")
        // The country comes from Settings › Country, not from this form.
        val region = settings.value.region
        try {
            TmdbClient(client, key, region).check()
        } catch (e: ProviderException) {
            throw e
        } catch (e: Exception) {
            throw ProviderException("Couldn't reach TMDB. Check your connection.", e)
        }
        dataStore.edit { p ->
            if (p[TMDB_KEY]?.let(::decrypt) != key) {
                // Every profile's TMDB sign-in was made with the old key.
                p.asMap().keys.filter { it.name.startsWith("tmdb_tokens") || it.name.startsWith("tmdb_account") || it.name.startsWith("sync_last_tmdb") }
                    .forEach { p.remove(stringPreferencesKey(it.name)) }
            }
            p[TMDB_KEY] = CryptoBox.encrypt(key)
        }
        fixedRows.clear()
        popularOn.clear()
        available.clear()
        pages.clear()
        serviceRows.clear()
    }

    /** Every service in the region, in the user's order, with whether each is shown. */
    suspend fun serviceChoices(): List<ServiceChoice> {
        val api = tmdb() ?: return emptyList()
        return serviceChoices(api)
    }

    private suspend fun serviceChoices(api: TmdbClient): List<ServiceChoice> {
        val list = available[api.region]?.takeIf { System.currentTimeMillis() - it.first < CACHE_MS }?.second
            ?: api.services(AVAILABLE_SERVICES).also { available[api.region] = System.currentTimeMillis() to it }
        return applyServiceChoice(list, savedServices.value, DEFAULT_SERVICES)
    }

    /** Saves the viewer's own choice: from now on their services are also offered on titles ([myServices]). */
    suspend fun saveServiceChoices(choices: List<ServiceChoice>) {
        dataStore.edit {
            it[SERVICES] = encodeServiceChoice(choices)
            it[MY_SERVICES] = encodeMyServices(choices.filter { c -> c.shown }.map { c -> c.service })
            it[SERVICES_CHOSEN] = true
        }
    }

    /** Adds a service to "My services" or takes it out (see [withServiceChosen]). */
    suspend fun setServiceChosen(serviceId: Int, chosen: Boolean) {
        val choices = serviceChoices()
        val next = withServiceChosen(choices, serviceId, chosen)
        if (next !== choices) saveServiceChoices(next)
    }

    /**
     * Discover's main page: the chosen services, and rows (one "Popular on …" each for the first few). Without
     * [withServices] (the TV, which has a Services page) neither the services nor their rows are fetched.
     */
    suspend fun home(force: Boolean = false, withServices: Boolean = true): DiscoverHome {
        val api = tmdb() ?: return DiscoverHome(emptyList(), emptyList())
        if (force) {
            fixedRows.clear()
            popularOn.clear()
        }
        fun fresh(at: Long) = System.currentTimeMillis() - at < CACHE_MS
        val services = if (!withServices) emptyList() else attempt { serviceChoices(api) }.orEmpty().filter { it.shown && serviceUses.value.inRows(it.service.id) }.map { it.service }
        // A part with a failed fetch isn't cached, so the next visit asks TMDB again.
        val fetches = java.util.concurrent.ConcurrentLinkedQueue<RowFetches>()
        val rows = coroutineScope {
            val fixed = async {
                fixedRows[api.region]?.takeIf { fresh(it.first) }?.second ?: RowFetches().also(fetches::add).let { f ->
                    listOf(
                        async { DiscoverRow("Trending this week", f.titles { api.trending() }) },
                        async { DiscoverRow("Popular movies", f.titles { api.popular(MediaType.MOVIE) }) },
                        async { DiscoverRow("Popular TV", f.titles { api.popular(MediaType.SHOW) }) },
                        async { DiscoverRow("Coming soon", f.titles { api.upcomingMovies() }) },
                    ).awaitAll().also { if (f.complete) fixedRows[api.region] = System.currentTimeMillis() to it }
                }
            }
            // Capped, so the page doesn't grow with every service; each logo opens the rest.
            val perService = services.take(SERVICE_ROWS).map { service ->
                val key = serviceCacheKey(api.region, service)
                async {
                    popularOn[key]?.takeIf { fresh(it.first) }?.second ?: RowFetches().also(fetches::add).let { f ->
                        val shows = async { f.titles { api.onService(service, MediaType.SHOW) } }
                        val movies = async { f.titles { api.onService(service, MediaType.MOVIE) } }
                        DiscoverRow("Popular on ${service.label}", interleave(shows.await(), movies.await()))
                            .also { if (f.complete) popularOn[key] = System.currentTimeMillis() to it }
                    }
                }
            }
            homeRows(fixed.await(), perService.awaitAll())
        }
        return DiscoverHome(services, shownRows(rows, fetches.toList()))
    }

    /**
     * The titles for one service's row on the Services page, by [filter] (films and shows mixed for "All"): one
     * request per kind, kept for an hour. Throws when TMDB couldn't be asked and there is nothing to show.
     */
    suspend fun serviceRow(service: StreamingService, filter: ServicesFilter): List<DiscoverTitle> {
        val api = tmdb() ?: return emptyList()
        val key = "${serviceCacheKey(api.region, service)}:${filter.fetchKey}"
        serviceRows[key]?.takeIf { System.currentTimeMillis() - it.first < CACHE_MS }?.let { return it.second }
        val f = RowFetches()
        val lists = coroutineScope {
            filter.kind.types.map { type -> async { f.titles { api.onService(service, type, filter.sort.sort) } } }.awaitAll()
        }
        val titles = lists.reduce { a, b -> interleave(a, b) }
        if (titles.isEmpty()) f.failure?.let { throw it }
        if (f.complete) serviceRows[key] = System.currentTimeMillis() to titles
        return titles
    }

    /**
     * One service's page: trending, popular films and shows, new, top rated and a few genres, films and shows
     * mixed. Cached like the main page.
     */
    suspend fun servicePage(service: StreamingService, force: Boolean = false): List<DiscoverRow> {
        val api = tmdb() ?: return emptyList()
        val key = serviceCacheKey(api.region, service)
        if (!force) pages[key]?.takeIf { System.currentTimeMillis() - it.first < CACHE_MS }?.let { return it.second }
        val f = RowFetches()
        val rows = coroutineScope {
            fun both(title: String, sort: ServiceSort, genre: Int? = null) = async {
                val shows = async { f.titles { api.onService(service, MediaType.SHOW, sort, genre) } }
                val movies = async { f.titles { api.onService(service, MediaType.MOVIE, sort, genre) } }
                DiscoverRow(title, interleave(shows.await(), movies.await()))
            }
            fun one(title: String, type: MediaType) = async { DiscoverRow(title, f.titles { api.onService(service, type) }) }
            listOf(
                both("Trending on ${service.label}", ServiceSort.TRENDING),
                one("Popular shows", MediaType.SHOW),
                one("Popular movies", MediaType.MOVIE),
                both("New on ${service.label}", ServiceSort.NEWEST),
                both("Top rated", ServiceSort.TOP_RATED),
            ) + ServiceGenre.entries.map { both(it.label, ServiceSort.POPULAR, it.tmdbId) }
        }.awaitAll().let { shownRows(it, listOf(f)) }
        if (f.complete) pages[key] = System.currentTimeMillis() to rows
        return rows
    }

    private val listTitles = ConcurrentHashMap<String, Pair<Long, DiscoverTitle>>()

    /**
     * "From your lists": titles on the viewer's online lists that no server has, with TMDB's poster and details
     * (each kept for [CACHE_MS]). Null when there are none or Discover isn't set up.
     */
    suspend fun fromYourLists(missing: List<tv.halko.app.core.model.ListedTitle>): DiscoverRow? {
        val api = tmdb() ?: return null
        val ids = ListPicks.tmdbIds(missing) { imdb -> attempt { api.imdbToTmdb(imdb) } }
        val titles = coroutineScope {
            ids.map { (type, id) ->
                async {
                    val key = "${type.name}:$id"
                    listTitles[key]?.takeIf { System.currentTimeMillis() - it.first < CACHE_MS }?.second
                        ?: attempt { api.detail(type, id).title }?.also { listTitles[key] = System.currentTimeMillis() to it }
                }
            }.awaitAll().filterNotNull()
        }
        return titles.takeIf { it.isNotEmpty() }?.let { DiscoverRow("From your lists", it) }
    }

    /** TMDB search; empty when Discover isn't set up. */
    suspend fun search(query: String): List<DiscoverTitle> = tmdb()?.let { api -> attempt { api.search(query) } }.orEmpty()

    suspend fun detail(type: MediaType, tmdbId: Long): TitleDetail {
        val api = tmdb() ?: throw ProviderException("Add a TMDB key in Settings › Discover & requests.")
        return api.detail(type, tmdbId)
    }

    // Box office by film id: it rarely changes, so it is kept for the session.
    private val boxOffice = ConcurrentHashMap<Long, tv.halko.app.discover.BoxOffice>()

    /** A film's box office and budget, from TMDB once per session; null without a key or when TMDB can't be reached. */
    suspend fun boxOffice(movieId: Long): tv.halko.app.discover.BoxOffice? {
        boxOffice[movieId]?.let { return it }
        val api = tmdb() ?: return null
        val found = try {
            api.boxOffice(movieId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        boxOffice[movieId] = found
        return found
    }

    /** When a title is out ([tv.halko.app.discover.TmdbClient.releaseDate]); null without a key, a date or a reply. */
    suspend fun releaseDate(type: MediaType, tmdbId: Long): String? {
        val api = tmdb() ?: return null
        return try {
            api.releaseDate(type, tmdbId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** A person's page by TMDB id, or by name for cast from a server; null when Discover isn't set up. */
    suspend fun person(name: String, tmdbId: Long?): tv.halko.app.discover.PersonDetail? {
        val api = tmdb() ?: return null
        val id = tmdbId ?: api.findPerson(name) ?: throw ProviderException("Couldn't find $name on TMDB.")
        return api.person(id)
    }

    // Watch providers by "TYPE:tmdbId": the reply holds every country, so a change of country needs no new request.
    private val providers = ConcurrentHashMap<String, Pair<Long, tv.halko.app.discover.WatchProviders>>()

    private fun keepProviders(key: String, reply: tv.halko.app.discover.WatchProviders) {
        if (providers.size >= PROVIDERS_KEPT) providers.clear()
        providers[key] = System.currentTimeMillis() to reply
    }

    /**
     * The viewer's services that carry a library title, in their order. One request to TMDB per title (kept for
     * [OFFERS_MS]), and only with a key and once the viewer has chosen their services; empty otherwise.
     */
    suspend fun offers(type: MediaType, tmdbId: Long): List<tv.halko.app.discover.ServiceOffer> {
        val mine = titleServices()
        if (!WatchOn.applies(settings.value.configured, mine)) return emptyList()
        if (type != MediaType.MOVIE && type != MediaType.SHOW) return emptyList()
        val api = tmdb() ?: return emptyList()
        val key = "$type:$tmdbId"
        val reply = providers[key]?.takeIf { System.currentTimeMillis() - it.first < OFFERS_MS }?.second
            ?: attempt { api.watchProviders(type, tmdbId) }?.also { keepProviders(key, it) }
            ?: return emptyList()
        return tv.halko.app.discover.offersFor(reply, mine!!, settings.value.region)
    }

    /** The same for a Discover title page, from the details it already has: no request. */
    fun offersIn(detail: TitleDetail): List<tv.halko.app.discover.ServiceOffer> {
        val mine = titleServices()
        if (!WatchOn.applies(settings.value.configured, mine)) return emptyList()
        keepProviders("${detail.title.type}:${detail.title.tmdbId}", detail.providers)
        return tv.halko.app.discover.offersFor(detail.providers, mine!!, settings.value.region)
    }

    /** The YouTube trailer for a library title, by its TMDB id; null without Discover or a trailer. */
    suspend fun trailer(type: MediaType, tmdbId: Long): String? = tmdb()?.let { api -> attempt { api.detail(type, tmdbId).trailerYoutubeId } }

    /** The user's own copy of a title, if any connected server has it. */
    suspend fun findLocal(title: DiscoverTitle, extra: ExternalIds = ExternalIds()): MediaRef? {
        val key = "${title.type}:${title.tmdbId}"
        val registered = localFor()
        localCache[key]?.let { return it }
        if (key in missing && extra.isEmpty) return null
        val identity = SyncIdentity(title.type, ExternalIds(imdb = extra.imdb, tmdb = title.tmdbId, tvdb = extra.tvdb))
        val sources = registered.filter { MediaSource.Capability.WATCH_SYNC in it.capabilities }
        var complete = true
        val ref = sources.firstNotNullOfOrNull {
            try {
                it.findLocal(identity)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                complete = false
                null
            }
        }
        remember(registered) {
            if (ref != null) {
                missing.remove(key)
                localCache[key] = ref
            } else if (complete) missing += key
        }
        return ref
    }

    /**
     * Which of [titles] the user has, by "TYPE:tmdbId": one catalogue lookup per type, so a row of posters doesn't
     * send a request per title to every server. Only when the catalogue can't answer (light mode) are the servers asked.
     */
    suspend fun localMatches(titles: List<DiscoverTitle>): Map<String, MediaRef> = coroutineScope {
        val registered = localFor()
        val wanted = titles.distinctBy { "${it.type}:${it.tmdbId}" }
        val found = HashMap<String, MediaRef>()
        val unanswered = ArrayList<DiscoverTitle>()
        for ((type, group) in wanted.groupBy { it.type }) {
            val fromCatalog = owned(type, group.map { it.tmdbId })
            if (fromCatalog == null) {
                unanswered += group
                continue
            }
            for (t in group) {
                val key = "${t.type}:${t.tmdbId}"
                val ref = fromCatalog[t.tmdbId]
                if (ref != null) found[key] = ref
                remember(registered) {
                    missing.remove(key)
                    if (ref == null) localCache.remove(key) else localCache[key] = ref
                }
            }
        }
        unanswered.map { t -> async { findLocal(t)?.let { "${t.type}:${t.tmdbId}" to it } } }
            .awaitAll().filterNotNull().toMap(found)
    }

    /** The servers that take requests themselves (Silo with requests set up), found again whenever the servers change. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val requestServers: StateFlow<List<tv.halko.app.provider.MediaSource>> = registry.sources
        .transformLatest { list ->
            val answers = mutableMapOf<MediaSource, Boolean>()
            while (true) {
                for (source in list) {
                    if (source !in answers) attempt { source.canRequest() }?.let { answers[source] = it }
                }
                emit(list.filter { answers[it] == true })
                if (list.all { it in answers }) break
                delay(60_000)
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Whether there is anywhere to request through: a server that takes requests, or a Seerr. */
    val canRequest: Boolean get() = requestServers.value.isNotEmpty() || settings.value.canRequest

    /**
     * Where the active profile can request a title: each of its servers that takes requests, then each Seerr tied to one
     * of its servers (or to none), named by the server it serves.
     */
    suspend fun requestTargets(): List<RequestTarget> {
        val servers = profileServers()
        val seerrs = SeerrTies.forProfile(settings.value.seerrs, servers)
        return requestServers.value.map { source ->
            RequestTarget.Server(source, servers.firstOrNull { it.id == source.id }?.displayName ?: "your server")
        } + seerrs.map { seerr ->
            val mine = seerr.server?.let { key -> servers.filter { SeerrTies.keyOf(it) == key } }.orEmpty()
            RequestTarget.Seerr(
                seerr,
                mine.firstOrNull()?.displayName ?: SeerrClient.normalize(seerr.url)?.host ?: seerr.url,
                mine.map { it.id }.toSet(),
            )
        }
    }

    /** Requests being sent; a second press waits for the first and shares its outcome rather than sending again. */
    private val requesting = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    suspend fun request(type: MediaType, tmdbId: Long, title: String, year: Int?, target: RequestTarget) {
        val key = "$type:$tmdbId:${target.key}"
        val mine = CompletableDeferred<Unit>()
        requesting.putIfAbsent(key, mine)?.let { return it.await() }
        try {
            when (target) {
                is RequestTarget.Server -> target.source.request(type, tmdbId, title, year)
                is RequestTarget.Seerr -> withSeerr(current(target.seerr), prompt = true) { it.request(type, tmdbId) }
            }
            mine.complete(Unit)
        } catch (e: Throwable) {
            mine.completeExceptionally(e)
            throw e
        } finally {
            requesting.remove(key, mine)
        }
    }

    /** Where the title stands at each target; a target that can't be reached says null. */
    suspend fun requestStates(type: MediaType, tmdbId: Long, targets: List<RequestTarget>): List<TargetState> = coroutineScope {
        targets.map { target -> async { TargetState(target, requestStatus(type, tmdbId, target)) } }.awaitAll()
    }

    private suspend fun requestStatus(type: MediaType, tmdbId: Long, target: RequestTarget): tv.halko.app.discover.RequestStatus? =
        when (target) {
            is RequestTarget.Server -> tv.halko.app.data.attempt { target.source.requestState(type, tmdbId) }?.let(::statusOf)
            is RequestTarget.Seerr -> try {
                withSeerr(current(target.seerr), prompt = false) { it.status(type, tmdbId) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: SeerrSignInNeeded) {
                // Not signed in yet: nothing is known, and Request (which signs in first) is open.
                tv.halko.app.discover.RequestStatus.NONE
            } catch (e: Exception) {
                null
            }
        }

    /** The Seerr as saved now: a target found before a change (a new tie, removed) mustn't act on the old one. */
    private fun current(seerr: SeerrServer): SeerrServer =
        settings.value.seerrs.firstOrNull { it.id == seerr.id } ?: throw ProviderException("That Seerr was removed. Try again.")

    // ---- The household's Seerr servers ----

    /**
     * Adds a Seerr after checking its address. It is tied by itself to the one server of its kind it can serve, or the one
     * at the address its admin gave; otherwise it waits for the viewer to choose ([tieSeerr]).
     */
    suspend fun addSeerr(url: String): SeerrServer {
        val address = url.trim()
        val normal = SeerrClient.normalize(address) ?: throw ProviderException("Enter the Seerr address, e.g. http://192.168.1.20:5055.")
        if (settings.value.seerrs.any { SeerrClient.normalize(it.url) == normal }) throw ProviderException("That Seerr is already added.")
        val logins = SeerrClient(client, address).logins()
        val choices = SeerrTies.choices(logins.mediaServer, householdServers())
        var added: SeerrServer? = null
        dataStore.edit { p ->
            val list = SeerrTies.decode(p[SEERR_SERVERS])
            if (list.any { SeerrClient.normalize(it.url) == normal }) throw ProviderException("That Seerr is already added.")
            val tie = SeerrTies.autoTie(logins, choices, list.mapNotNull { it.server }.toSet())
            val entry = SeerrServer(SeerrTies.newId(list.map { it.id }), address, kindOf(logins), tie)
            p[SEERR_SERVERS] = SeerrTies.encode(list + entry)
            added = entry
        }
        seerrLogins[address] = logins
        return added!!
    }

    /** Ties a Seerr to the server [server] ([SeerrTies.keyOf]), or to none. */
    suspend fun tieSeerr(id: String, server: String?) {
        dataStore.edit { p ->
            p[SEERR_SERVERS] = SeerrTies.encode(SeerrTies.decode(p[SEERR_SERVERS]).map { if (it.id == id) it.copy(server = server) else it })
        }
    }

    /** Takes a Seerr away, with every profile's sign-in to it on this device; the active profile's is ended on Seerr too. */
    suspend fun removeSeerr(id: String) {
        val seerr = settings.value.seerrs.firstOrNull { it.id == id } ?: return
        val session = seerrAccounts?.session(id, profileId())
        dataStore.edit { p ->
            p[SEERR_SERVERS] = SeerrTies.encode(SeerrTies.decode(p[SEERR_SERVERS]).filter { it.id != id })
            SeerrAccounts.clearAll(p, id)
        }
        // Its admin may change its kind of server before it is added again at the same address.
        seerrLogins.remove(seerr.url)
        if (session != null) runCatching { SeerrClient(client, seerr.url, session).signOut() }
    }

    /** The household's servers [seerr] can be tied to: those of the kind it serves (any, until Seerr has said). */
    suspend fun tieChoices(seerr: SeerrServer): List<TieChoice> = SeerrTies.choices(seerr.kind, householdServers())

    /**
     * Asks each Seerr whose kind of server isn't known yet (one kept from before, or Seerr was down), and ties it when
     * the household has one server it can serve. One that can't be reached is asked again next time.
     */
    suspend fun settleSeerrs() {
        val unsettled = settings.value.seerrs.filter { it.kind == null }
        if (unsettled.isEmpty()) return
        // Before the profiles' servers are read (early in start-up) there is nothing to tie to: wait for the next time.
        val servers = householdServers().ifEmpty { return }
        for (seerr in unsettled) {
            val logins = try {
                loginsAt(seerr.url)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                continue
            }
            val kind = kindOf(logins) ?: continue
            dataStore.edit { p ->
                val list = SeerrTies.decode(p[SEERR_SERVERS])
                val taken = list.mapNotNull { it.server }.toSet()
                p[SEERR_SERVERS] = SeerrTies.encode(list.map {
                    if (it.id != seerr.id || it.kind != null) it
                    else it.copy(kind = kind, server = it.server ?: SeerrTies.autoTie(logins, SeerrTies.choices(kind, servers), taken))
                })
            }
        }
    }

    private fun kindOf(logins: tv.halko.app.discover.SeerrLogins): Int? =
        logins.mediaServer.takeIf { it in tv.halko.app.discover.SeerrLogins.PLEX..tv.halko.app.discover.SeerrLogins.EMBY }

    // ---- Each profile's sign-in to each Seerr ----

    /** The active profile's Seerr sign-ins, by Seerr. */
    val seerrAccount: kotlinx.coroutines.flow.Flow<Map<String, tv.halko.app.discover.SeerrSession>> =
        seerrAccounts?.active ?: kotlinx.coroutines.flow.flowOf(emptyMap())

    /** Signs the active profile in to the Seerr [seerrId] with what the sign-in dialog asked for. */
    suspend fun signInToSeerr(seerrId: String, user: String, password: String, email: Boolean) {
        // The profile and the address are read once, before the network: a switch meanwhile can't take the sign-in.
        val id = profileId()
        val seerr = settings.value.seerrs.firstOrNull { it.id == seerrId } ?: throw ProviderException("That Seerr was removed.")
        val accounts = seerrAccounts ?: return
        if (user.isBlank() || password.isEmpty()) throw ProviderException(if (email) "Enter your email address and password." else "Enter your user name and password.")
        val client = SeerrClient(client, seerr.url)
        val session = if (email) client.signInWithEmail(user.trim(), password) else client.signInWithMediaServer(user.trim(), password)
        if (settings.value.seerrs.none { it.id == seerrId && it.url == seerr.url }) throw ProviderException("That Seerr changed. Try again.")
        accounts.save(seerrId, id, session)
    }

    /** Signs the active profile out of one Seerr, on Seerr when it can be reached and on this device either way. */
    suspend fun signOutOfSeerr(seerrId: String) {
        val accounts = seerrAccounts ?: return
        val id = profileId()
        val session = accounts.session(seerrId, id)
        accounts.forget(seerrId, id)
        val seerr = settings.value.seerrs.firstOrNull { it.id == seerrId } ?: return
        if (session != null) runCatching { SeerrClient(client, seerr.url, session).signOut() }
    }

    /**
     * Ends profile [profileId]'s sign-in on each Seerr itself, when it can be reached, before the profile is removed; the
     * copies on this device are deleted by the removal.
     */
    suspend fun endSeerrSessionsOf(profileId: String) {
        val accounts = seerrAccounts ?: return
        for (seerr in settings.value.seerrs) {
            val session = accounts.session(seerr.id, profileId) ?: continue
            // Best effort, and brief: removing a profile waits for this, and a Seerr that doesn't answer mustn't hold it up.
            kotlinx.coroutines.withTimeoutOrNull(5_000) { runCatching { SeerrClient(client, seerr.url, session).signOut() } }
        }
    }

    // How the Seerr at each address lets people sign in, asked once rather than on every title page.
    private val seerrLogins = ConcurrentHashMap<String, tv.halko.app.discover.SeerrLogins>()

    private suspend fun loginsAt(url: String): tv.halko.app.discover.SeerrLogins =
        seerrLogins[url] ?: SeerrClient(client, url).logins().also { seerrLogins[url] = it }

    /**
     * Runs [block] with the active profile signed in to [seerr]. With no sign-in yet, and only when the viewer acted
     * ([prompt]: Request, or Sign in), a profile on a Plex Seerr signs in by itself and any other is asked with
     * [SeerrSignInNeeded]; otherwise it fails quietly, so a page opening never sends a Plex token anywhere.
     */
    private suspend fun <T> withSeerr(seerr: SeerrServer, prompt: Boolean, block: suspend (SeerrClient) -> T): T {
        val accounts = seerrAccounts ?: throw ProviderException("Seerr isn't available here.")
        val id = profileId()
        val saved = accounts.session(seerr.id, id)
        if (saved != null) {
            try {
                return block(SeerrClient(client, seerr.url, saved))
            } catch (e: tv.halko.app.discover.SeerrSignedOut) {
                // Remembered as ended, so the profile is told if signing in again below needs it. A sign-in made
                // meanwhile (in Settings) stands.
                if (!accounts.end(seerr.id, id, saved.cookie)) return block(SeerrClient(client, seerr.url, accounts.session(seerr.id, id) ?: throw e))
            }
        }
        val session = signInQuietly(seerr, accounts, id, prompt)
        return block(SeerrClient(client, seerr.url, session))
    }

    private suspend fun signInQuietly(seerr: SeerrServer, accounts: SeerrAccounts, id: String, prompt: Boolean): tv.halko.app.discover.SeerrSession {
        // Nothing is sent to sign in unless the viewer asked: the address may have been set from the web page.
        if (!prompt) throw SeerrSignInNeeded(SeerrPrompt("", email = false, seerrId = seerr.id, address = SeerrClient.place(seerr.url)))
        val logins = loginsAt(seerr.url)
        val servers = profileServers()
        val how = SeerrAccounts.signInFor(logins, servers, seerr.server)
        val serves = seerr.server?.let { key -> servers.firstOrNull { SeerrTies.keyOf(it) == key }?.displayName }
        if (how is SeerrSignIn.Plex) {
            try {
                return SeerrClient(client, seerr.url).signInWithPlex(how.token).also { accounts.save(seerr.id, id, it) }
            } catch (e: ProviderException) {
                // Seerr may still take an account made in Seerr itself.
                if (logins.localLogin) throw SeerrSignInNeeded(SeerrPrompt("", email = true, error = e.message, seerrId = seerr.id, serves = serves, address = SeerrClient.place(seerr.url)))
                throw e
            }
        }
        return when (how) {
            is SeerrSignIn.Password -> throw SeerrSignInNeeded(
                SeerrPrompt(how.user.orEmpty(), how.email, seerrId = seerr.id, serves = serves, emailToo = logins.localLogin && !how.email, address = SeerrClient.place(seerr.url)),
            )
            is SeerrSignIn.Unavailable -> throw ProviderException(how.why)
            is SeerrSignIn.Plex -> throw ProviderException("Seerr didn't let this Plex account in.")
        }
    }

    /** The Seerr servers that ended the active profile's sign-in, which it hasn't signed in to again. */
    val seerrSignInsEnded: kotlinx.coroutines.flow.Flow<List<SeerrServer>> =
        (seerrAccounts?.ended ?: kotlinx.coroutines.flow.flowOf(emptySet()))
            .let { ended -> kotlinx.coroutines.flow.combine(ended, settings) { ids, s -> s.seerrs.filter { it.id in ids } } }

    /** Whether any Seerr ended the active profile's sign-in and it hasn't signed in again. */
    val seerrSignInEnded: kotlinx.coroutines.flow.Flow<Boolean> = seerrSignInsEnded.map { it.isNotEmpty() }

    /**
     * Signs the active profile in to a Seerr from Settings or a notification: [seerrId], or else the first whose sign-in
     * ended, or else the first it requests through. By itself where it can (Plex); otherwise returns what the sign-in
     * dialog should ask.
     */
    suspend fun startSeerrSignIn(seerrId: String? = null): SeerrPrompt? {
        val accounts = seerrAccounts ?: return null
        val all = settings.value.seerrs
        val seerr = seerrId?.let { want -> all.firstOrNull { it.id == want } }
            ?: seerrSignInsEnded.first().firstOrNull()
            ?: SeerrTies.forProfile(all, profileServers()).firstOrNull()
            ?: throw ProviderException("Add a Seerr server in Settings › Discover & requests.")
        return try {
            signInQuietly(seerr, accounts, profileId(), prompt = true)
            null
        } catch (e: SeerrSignInNeeded) {
            e.prompt
        }
    }

    /** How the notifications read [profileId]'s requests on each Seerr it is signed in to. */
    suspend fun seerrReaders(profileId: String): List<tv.halko.app.data.notices.SeerrReader> {
        val accounts = seerrAccounts ?: return emptyList()
        return settings.value.seerrs.mapNotNull { s ->
            val session = accounts.session(s.id, profileId) ?: return@mapNotNull null
            val seerr = SeerrClient(client, s.url, session)
            object : tv.halko.app.data.notices.SeerrReader {
                override val seerrId = s.id
                override val server = s.url
                override val userId = session.userId
                override val signIn = session.cookie
                override suspend fun page(take: Int) = seerr.myRequests(take)
                override suspend fun byId(id: Long) = seerr.requestById(id)
                override suspend fun title(type: MediaType, tmdbId: Long) = seerr.title(type, tmdbId)
            }
        }
    }

    /**
     * The Seerr [seerrId] refused profile [id]'s sign-in [signIn] while reading its requests: remembered as ended, so the
     * profile is told and signs in again when it chooses. A sign-in made since stands.
     */
    suspend fun seerrSignInRefused(id: String, seerrId: String, signIn: String) {
        seerrAccounts?.end(seerrId, id, signIn)
    }

    /** The profile's requests on the servers that take them; empty with Seerr. */
    suspend fun myRequests(): List<tv.halko.app.core.model.TitleRequest> =
        requestServers.value.flatMap { tv.halko.app.data.attempt { it.myRequests() }.orEmpty() }

    private fun statusOf(state: tv.halko.app.core.model.RequestState) = when (state) {
        tv.halko.app.core.model.RequestState.PENDING, tv.halko.app.core.model.RequestState.APPROVED ->
            tv.halko.app.discover.RequestStatus.REQUESTED
        tv.halko.app.core.model.RequestState.PROCESSING -> tv.halko.app.discover.RequestStatus.DOWNLOADING
        tv.halko.app.core.model.RequestState.PARTLY_AVAILABLE -> tv.halko.app.discover.RequestStatus.PARTLY_AVAILABLE
        tv.halko.app.core.model.RequestState.AVAILABLE -> tv.halko.app.discover.RequestStatus.AVAILABLE
        tv.halko.app.core.model.RequestState.LIMIT_REACHED -> tv.halko.app.discover.RequestStatus.LIMIT_REACHED
        else -> tv.halko.app.discover.RequestStatus.NONE
    }

    // Last in the class, so everything it reaches (the Seerr caches above) is set before it can run.
    init {
        scope.launch {
            // Requests once went in with Seerr's admin key; each profile now signs in as itself, so the key goes. The one
            // Seerr address of before becomes the first of the list, keeping every profile's sign-in to it.
            runCatching {
                dataStore.edit { p ->
                    p.remove(SEERR_KEY)
                    val old = p[SEERR_URL] ?: return@edit
                    val list = SeerrTies.decode(p[SEERR_SERVERS])
                    val entry = list.firstOrNull { it.url == old } ?: SeerrServer(SeerrTies.newId(list.map { it.id }), old).also {
                        p[SEERR_SERVERS] = SeerrTies.encode(list + it)
                    }
                    SeerrAccounts.adoptOld(p, entry.id)
                    p.remove(SEERR_URL)
                }
            }
            runCatching { settleSeerrs() }
        }
    }

    private fun decrypt(value: String): String? = runCatching { CryptoBox.decrypt(value) }.getOrNull()

    private fun <T> interleave(a: List<T>, b: List<T>): List<T> {
        val out = ArrayList<T>(a.size + b.size)
        for (i in 0 until maxOf(a.size, b.size)) {
            a.getOrNull(i)?.let(out::add)
            b.getOrNull(i)?.let(out::add)
        }
        return out
    }

    private suspend inline fun <T> attempt(crossinline block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    internal companion object {
        // A reply can arrive after a change of country has cleared the caches.
        internal fun serviceCacheKey(country: String, service: StreamingService) =
            "$country:${service.id}:${service.region.orEmpty()}"

        val TMDB_KEY = stringPreferencesKey("discover_tmdb_key")
        /** The one Seerr address of before there could be several; moved into [SEERR_SERVERS]. */
        val SEERR_URL = stringPreferencesKey("discover_seerr_url")
        val SEERR_SERVERS = stringPreferencesKey("discover_seerr_servers")
        val SEERR_KEY = stringPreferencesKey("discover_seerr_key")
        const val CACHE_MS = 60 * 60_000L
        val SERVICES = stringPreferencesKey("discover_services")
        val SERVICES_FILTER = stringPreferencesKey("services_filter")
        /** Set once the viewer has chosen their services themselves: the opt-in for "Watch on". */
        val SERVICES_CHOSEN = booleanPreferencesKey("services_chosen")
        val MY_SERVICES = stringPreferencesKey("services_mine")
        val HIDE_MISSING_APPS = booleanPreferencesKey("services_hide_missing_apps")
        val SERVICES_ON_TITLES = booleanPreferencesKey("services_on_titles")
        val SERVICES_IN_ROWS = booleanPreferencesKey("services_in_rows")
        val SERVICES_OFF_TITLES = androidx.datastore.preferences.core.stringSetPreferencesKey("services_off_titles")
        val SERVICES_OFF_ROWS = androidx.datastore.preferences.core.stringSetPreferencesKey("services_off_rows")
        /** Where a title streams changes daily: hours, never near TMDB's six-month limit. */
        const val OFFERS_MS = 12 * 60 * 60_000L
        const val PROVIDERS_KEPT = 300
        const val SERVICE_ROWS = 6
        /** How many of the region's services are offered in Settings, and how many show by default. */
        const val AVAILABLE_SERVICES = 24
        const val DEFAULT_SERVICES = 8
    }
}
