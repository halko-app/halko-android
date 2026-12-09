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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.mapLatest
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
    /** The household's Seerr; each profile signs in to it as itself ([SeerrAccounts]). */
    val seerrUrl: String? = null,
) {
    val configured: Boolean get() = !tmdbKey.isNullOrBlank()
    val canRequest: Boolean get() = !seerrUrl.isNullOrBlank()

    companion object {
        fun defaultRegion(): String = resolveCountry(null, null, Locale.getDefault().country)
    }
}

data class DiscoverRow(val title: String, val items: List<DiscoverTitle>)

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
    /** The catalogue's answer to "which of these TMDB ids do the servers have" ([CatalogManager.owned]); null when it can't say. */
    private val owned: suspend (MediaType, Collection<Long>) -> Map<Long, MediaRef>? = { _, _ -> null },
) {
    val settings: StateFlow<DiscoverSettings> = dataStore.data.map { p ->
        DiscoverSettings(
            tmdbKey = p[TMDB_KEY]?.let(::decrypt),
            region = resolveCountry(p[CountrySetting.COUNTRY], p[CountrySetting.DISCOVER_REGION], Locale.getDefault().country),
            seerrUrl = p[SEERR_URL],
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
    @Volatile private var fixedRows: Pair<Long, List<DiscoverRow>>? = null
    private val popularOn = ConcurrentHashMap<String, Pair<Long, DiscoverRow>>()
    @Volatile private var available: Pair<Long, List<StreamingService>>? = null
    private val pages = ConcurrentHashMap<Int, Pair<Long, List<DiscoverRow>>>()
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
        // Requests once went in with Seerr's admin key; each profile now signs in as itself, so the key goes.
        scope.launch { runCatching { dataStore.edit { it.remove(SEERR_KEY) } } }
        // The cached rows, services and pages belong to one country: a change in Settings › Country starts them afresh.
        scope.launch {
            settings.map { it.region }.distinctUntilChanged().collect {
                fixedRows = null
                popularOn.clear()
                available = null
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

    /** Validates the TMDB key (and Seerr, when given) before saving. */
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
        val seerrUrl = new.seerrUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (seerrUrl != null) SeerrClient(client, seerrUrl).logins()
        val seerrChanged = seerrUrl != settings.value.seerrUrl
        dataStore.edit { p ->
            p[TMDB_KEY] = CryptoBox.encrypt(key)
            if (seerrUrl != null) p[SEERR_URL] = seerrUrl else p.remove(SEERR_URL)
            p.remove(SEERR_KEY)
            // A sign-in belongs to the Seerr it was made on: cleared in the same write, so none reaches the new address.
            if (seerrChanged) SeerrAccounts.clearAll(p)
        }
        if (seerrChanged) seerrLogins = null
        fixedRows = null
        popularOn.clear()
        available = null
        pages.clear()
        serviceRows.clear()
    }

    /** Every service in the region, in the user's order, with whether each is shown. */
    suspend fun serviceChoices(): List<ServiceChoice> {
        val api = tmdb() ?: return emptyList()
        val list = available?.takeIf { System.currentTimeMillis() - it.first < CACHE_MS }?.second
            ?: api.services(AVAILABLE_SERVICES).also { available = System.currentTimeMillis() to it }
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
            fixedRows = null
            popularOn.clear()
        }
        fun fresh(at: Long) = System.currentTimeMillis() - at < CACHE_MS
        val services = if (!withServices) emptyList() else attempt { serviceChoices() }.orEmpty().filter { it.shown && serviceUses.value.inRows(it.service.id) }.map { it.service }
        // A part with a failed fetch isn't cached, so the next visit asks TMDB again.
        val fetches = java.util.concurrent.ConcurrentLinkedQueue<RowFetches>()
        val rows = coroutineScope {
            val fixed = async {
                fixedRows?.takeIf { fresh(it.first) }?.second ?: RowFetches().also(fetches::add).let { f ->
                    listOf(
                        async { DiscoverRow("Trending this week", f.titles { api.trending() }) },
                        async { DiscoverRow("Popular movies", f.titles { api.popular(MediaType.MOVIE) }) },
                        async { DiscoverRow("Popular TV", f.titles { api.popular(MediaType.SHOW) }) },
                        async { DiscoverRow("Coming soon", f.titles { api.upcomingMovies() }) },
                    ).awaitAll().also { if (f.complete) fixedRows = System.currentTimeMillis() to it }
                }
            }
            // Capped, so the page doesn't grow with every service; each logo opens the rest.
            val perService = services.take(SERVICE_ROWS).map { service ->
                val key = "${service.id}:${service.region.orEmpty()}"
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
        val key = "${service.id}:${service.region.orEmpty()}:${filter.fetchKey}"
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
        if (!force) pages[service.id]?.takeIf { System.currentTimeMillis() - it.first < CACHE_MS }?.let { return it.second }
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
        if (f.complete) pages[service.id] = System.currentTimeMillis() to rows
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
        val api = tmdb() ?: throw ProviderException("Add a TMDB key in Settings › Discover.")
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
        val ref = sources.firstNotNullOfOrNull { attempt { it.findLocal(identity) } }
        remember(registered) { if (ref != null) localCache[key] = ref else missing += key }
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
                (fromCatalog[t.tmdbId] ?: localCache[key])?.let { ref -> found[key] = ref; remember(registered) { localCache[key] = ref } }
            }
        }
        unanswered.map { t -> async { findLocal(t)?.let { "${t.type}:${t.tmdbId}" to it } } }
            .awaitAll().filterNotNull().toMap(found)
    }

    /** A server that takes requests itself (Silo with requests set up), found again whenever the servers change. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val requestServer: StateFlow<tv.halko.app.provider.MediaSource?> = registry.sources
        .mapLatest { list -> list.firstOrNull { tv.halko.app.data.attempt { it.canRequest() } == true } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** Requests go to a server that takes them (Silo), otherwise to Seerr when it's set up. */
    val canRequest: Boolean get() = requestServer.value != null || settings.value.canRequest

    suspend fun request(type: MediaType, tmdbId: Long, title: String, year: Int?) {
        requestServer.value?.let { return it.request(type, tmdbId, title, year) }
        if (!settings.value.canRequest) throw ProviderException("Add your Seerr address in Settings › Discover.")
        withSeerr(prompt = true) { it.request(type, tmdbId) }
    }

    /** The title's request status from the server or Seerr; null without either, or when it can't be reached. */
    suspend fun requestStatus(type: MediaType, tmdbId: Long): tv.halko.app.discover.RequestStatus? {
        requestServer.value?.let { server ->
            return tv.halko.app.data.attempt { server.requestState(type, tmdbId) }?.let(::statusOf)
        }
        if (!settings.value.canRequest) return null
        return try {
            withSeerr(prompt = false) { it.status(type, tmdbId) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** The active profile's Seerr sign-in, or null. */
    val seerrAccount: kotlinx.coroutines.flow.Flow<tv.halko.app.discover.SeerrSession?> =
        seerrAccounts?.active ?: kotlinx.coroutines.flow.flowOf(null)

    /** Signs the active profile in to Seerr with what the sign-in dialog asked for. */
    suspend fun signInToSeerr(user: String, password: String, email: Boolean) {
        // The profile and the address are read once, before the network: a switch meanwhile can't take the sign-in.
        val id = profileId()
        val url = settings.value.seerrUrl ?: throw ProviderException("Add your Seerr address in Settings › Discover.")
        val accounts = seerrAccounts ?: return
        if (user.isBlank() || password.isEmpty()) throw ProviderException(if (email) "Enter your email address and password." else "Enter your user name and password.")
        val seerr = SeerrClient(client, url)
        val session = if (email) seerr.signInWithEmail(user.trim(), password) else seerr.signInWithMediaServer(user.trim(), password)
        if (settings.value.seerrUrl != url) throw ProviderException("The Seerr address changed. Try again.")
        accounts.save(id, session)
    }

    /** Signs the active profile out of Seerr, on Seerr when it can be reached and on this device either way. */
    suspend fun signOutOfSeerr() {
        val accounts = seerrAccounts ?: return
        val id = profileId()
        val session = accounts.session(id)
        accounts.forget(id)
        val url = settings.value.seerrUrl ?: return
        if (session != null) runCatching { SeerrClient(client, url, session).signOut() }
    }

    /**
     * Ends profile [profileId]'s sign-in on Seerr itself, when it can be reached, before the profile is removed; the copy on
     * this device is deleted by the removal.
     */
    suspend fun endSeerrSessionsOf(profileId: String) {
        val session = seerrAccounts?.session(profileId) ?: return
        val url = settings.value.seerrUrl ?: return
        runCatching { SeerrClient(client, url, session).signOut() }
    }

    // How the Seerr at an address lets people sign in, asked once rather than on every title page.
    @Volatile private var seerrLogins: Pair<String, tv.halko.app.discover.SeerrLogins>? = null

    private suspend fun loginsAt(url: String): tv.halko.app.discover.SeerrLogins =
        seerrLogins?.takeIf { it.first == url }?.second
            ?: SeerrClient(client, url).logins().also { seerrLogins = url to it }

    /**
     * Runs [block] with the active profile signed in to Seerr. With no sign-in yet, and only when the viewer acted
     * ([prompt]: Request, or Sign in), a profile on a Plex Seerr signs in by itself and any other is asked with
     * [SeerrSignInNeeded]; otherwise it fails quietly, so a page opening never sends a Plex token anywhere.
     */
    private suspend fun <T> withSeerr(prompt: Boolean, block: suspend (SeerrClient) -> T): T {
        val url = settings.value.seerrUrl ?: throw ProviderException("Add your Seerr address in Settings › Discover.")
        val accounts = seerrAccounts ?: throw ProviderException("Seerr isn't available here.")
        val id = profileId()
        val saved = accounts.session(id)
        if (saved != null) {
            try {
                return block(SeerrClient(client, url, saved))
            } catch (e: tv.halko.app.discover.SeerrSignedOut) {
                // Remembered as ended, so the profile is told if signing in again below needs it. A sign-in made
                // meanwhile (in Settings) stands.
                if (!accounts.end(id, saved.cookie)) return block(SeerrClient(client, url, accounts.session(id) ?: throw e))
            }
        }
        val session = signInQuietly(url, accounts, id, prompt)
        return block(SeerrClient(client, url, session))
    }

    private suspend fun signInQuietly(url: String, accounts: SeerrAccounts, id: String, prompt: Boolean): tv.halko.app.discover.SeerrSession {
        // Nothing is sent to sign in unless the viewer asked: the address may have been set from the web page.
        if (!prompt) throw SeerrSignInNeeded(SeerrPrompt("", email = false))
        val logins = loginsAt(url)
        val how = SeerrAccounts.signInFor(logins, profileServers())
        if (how is SeerrSignIn.Plex) {
            try {
                return SeerrClient(client, url).signInWithPlex(how.token).also { accounts.save(id, it) }
            } catch (e: ProviderException) {
                // Seerr may still take an account made in Seerr itself.
                if (prompt && logins.localLogin) throw SeerrSignInNeeded(SeerrPrompt("", email = true, error = e.message))
                throw e
            }
        }
        return when (how) {
            is SeerrSignIn.Password -> throw SeerrSignInNeeded(SeerrPrompt(how.user.orEmpty(), how.email))
            is SeerrSignIn.Unavailable -> throw ProviderException(how.why)
            is SeerrSignIn.Plex -> throw ProviderException("Seerr didn't let this Plex account in.")
        }
    }

    /** Whether Seerr ended the active profile's sign-in and it hasn't signed in again. */
    val seerrSignInEnded: kotlinx.coroutines.flow.Flow<Boolean> = seerrAccounts?.ended ?: kotlinx.coroutines.flow.flowOf(false)

    /**
     * Signs the active profile in to Seerr from Settings or a notification: by itself where it can (Plex), otherwise
     * returns what the sign-in dialog should ask.
     */
    suspend fun startSeerrSignIn(): SeerrPrompt? {
        val url = settings.value.seerrUrl ?: throw ProviderException("Add your Seerr address in Settings › Discover.")
        val accounts = seerrAccounts ?: return null
        return try {
            signInQuietly(url, accounts, profileId(), prompt = true)
            null
        } catch (e: SeerrSignInNeeded) {
            e.prompt
        }
    }

    /** How the notifications read [profileId]'s Seerr requests; null without a Seerr or a sign-in to it. */
    suspend fun seerrReader(profileId: String): tv.halko.app.data.notices.SeerrReader? {
        val url = settings.value.seerrUrl ?: return null
        val session = seerrAccounts?.session(profileId) ?: return null
        val seerr = SeerrClient(client, url, session)
        return object : tv.halko.app.data.notices.SeerrReader {
            override val server = url
            override val userId = session.userId
            override val signIn = session.cookie
            override suspend fun page(take: Int) = seerr.myRequests(take)
            override suspend fun byId(id: Long) = seerr.requestById(id)
            override suspend fun title(type: MediaType, tmdbId: Long) = seerr.title(type, tmdbId)
        }
    }

    /**
     * Seerr refused profile [id]'s sign-in [signIn] while reading its requests: remembered as ended, so the profile is
     * told and signs in again when it chooses. A sign-in made since stands.
     */
    suspend fun seerrSignInRefused(id: String, signIn: String) {
        seerrAccounts?.end(id, signIn)
    }

    /** The profile's requests on the server that takes them; empty with Seerr. */
    suspend fun myRequests(): List<tv.halko.app.core.model.TitleRequest> =
        requestServer.value?.let { tv.halko.app.data.attempt { it.myRequests() } }.orEmpty()

    private fun statusOf(state: tv.halko.app.core.model.RequestState) = when (state) {
        tv.halko.app.core.model.RequestState.PENDING, tv.halko.app.core.model.RequestState.APPROVED ->
            tv.halko.app.discover.RequestStatus.REQUESTED
        tv.halko.app.core.model.RequestState.PROCESSING -> tv.halko.app.discover.RequestStatus.DOWNLOADING
        tv.halko.app.core.model.RequestState.PARTLY_AVAILABLE -> tv.halko.app.discover.RequestStatus.PARTLY_AVAILABLE
        tv.halko.app.core.model.RequestState.AVAILABLE -> tv.halko.app.discover.RequestStatus.AVAILABLE
        tv.halko.app.core.model.RequestState.LIMIT_REACHED -> tv.halko.app.discover.RequestStatus.LIMIT_REACHED
        else -> tv.halko.app.discover.RequestStatus.NONE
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

    private companion object {
        val TMDB_KEY = stringPreferencesKey("discover_tmdb_key")
        val SEERR_URL = stringPreferencesKey("discover_seerr_url")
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
