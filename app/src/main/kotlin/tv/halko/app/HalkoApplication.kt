// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app

import kotlinx.coroutines.flow.stateIn
import android.app.Application
import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import tv.halko.app.data.HomeAggregator
import tv.halko.app.data.ProfileManager
import tv.halko.app.data.discover.DiscoverRepository
import tv.halko.app.data.SourceManager
import tv.halko.app.data.SourceRegistry
import tv.halko.app.data.SourceStore
import tv.halko.app.data.iptv.IptvDatabase
import tv.halko.app.data.iptv.IptvManager
import tv.halko.app.data.settings.SettingsRepository
import tv.halko.app.data.sync.SyncManager
import tv.halko.app.data.MediaActions
import tv.halko.app.provider.iptv.M3uSourceFactory
import tv.halko.app.provider.iptv.XtreamSourceFactory
import tv.halko.app.provider.jellyfin.JellyfinSourceFactory
import tv.halko.app.provider.jellyfin.JfFlavour
import tv.halko.app.provider.plex.PlexSourceFactory
import tv.halko.app.provider.silo.SiloHistoryStore
import tv.halko.app.provider.silo.SiloSourceFactory
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

private val Context.settingsStore by preferencesDataStore(
    name = "halko",
    // A settings file that can't be read starts again empty, rather than closing Halko at every start.
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
    produceMigrations = { listOf(tv.halko.app.data.settings.HomeOrderUpgrade) },
)

private val Context.siloHistoryStore by preferencesDataStore(
    name = "silo_history",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * For [AppContainer.appScope]: a failure in background work goes to [record] instead of closing Halko. Without it a
 * failure in start-up's first steps would close Halko at every start.
 */
internal fun backgroundFailures(record: (Throwable) -> Unit) = CoroutineExceptionHandler { _, e -> record(e) }

class HalkoApplication : Application(), coil3.SingletonImageLoader.Factory {
    val container: AppContainer by lazy { AppContainer(this) }

    /** Notices starts that keep closing, so the next one is light (see [tv.halko.app.data.diagnostics.StartGuard]). */
    val startGuard by lazy { tv.halko.app.data.diagnostics.StartGuard.of(this) }

    override fun newImageLoader(context: coil3.PlatformContext): coil3.ImageLoader =
        tv.halko.app.data.images.halkoImageLoader(this, container.httpClient)

    override fun onCreate() {
        super.onCreate()
        // A crash is written to one small file (addresses and keys removed) that Settings > About can show and copy.
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "unknown"
        tv.halko.app.data.diagnostics.CrashReporter.install(
            this,
            startGuard,
            "Halko $version · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})",
        )
        // The catalogue looks for new titles while Halko is on screen (CatalogFreshness).
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            @Volatile private var started = 0
            override fun onActivityStarted(activity: android.app.Activity) {
                // Set here on the main thread, as the stop below is, so the two can't cross.
                if (started == 0) container.onScreen.value = true
                if (started++ == 0) container.appScope.launch {
                    container.started.await()
                    if (started > 0) container.catalog.onScreen() // still on screen once start-up finished
                }
            }
            override fun onActivityStopped(activity: android.app.Activity) {
                if (--started == 0) {
                    container.catalog.offScreen()
                    container.onScreen.value = false
                }
            }
            override fun onActivityCreated(activity: android.app.Activity, state: android.os.Bundle?) = startGuard.begin()
            override fun onActivityResumed(activity: android.app.Activity) = container.updater.onForeground()
            override fun onActivityPaused(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, state: android.os.Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        })
        // The image cache reads its whole index the first time a picture is asked for, and every picture waits for it:
        // more than a second at start-up on a busy device. Read it now, alongside the servers, so Home's first pictures
        // (which the launch screen waits for) don't.
        container.appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            tv.halko.app.data.diagnostics.StartTiming.timed({ "start: image cache" }) {
                runCatching { coil3.SingletonImageLoader.get(this@HalkoApplication).diskCache?.size }
            }
        }
        container.appScope.launch {
            // Profiles first: which servers and sync account load depends on the active profile.
            val timing = tv.halko.app.data.diagnostics.StartTiming
            timing.timed({ "start: profiles" }) { container.profileManager.load() }
            timing.timed({ "start: servers" }) { container.sourceManager.switchStore(container.sourceStoreFor(container.profileManager.active.value)) }
            timing.timed({ "start: playlists" }) { container.iptvManager.start() }
            timing.timed({ "start: sync" }) { container.syncManager.start() }
            timing.timed({ "start: catalogue" }) { container.catalog.start() }
            timing.timed({ "start: updater" }) { container.updater.start() }
            timing.timed({ "start: web set-up" }) { container.webUi.start() }
            container.started.complete(Unit)
            container.watchlistNotesStart()
            container.noticesStart()
            // A profile removed while a clear-up step failed is finished now.
            container.profileRemoval.finishUnfinished()
            // Running a while without closing counts as a good start, whatever Home was doing.
            kotlinx.coroutines.delay(GOOD_START_MS)
            startGuard.finish()
        }
        container.appScope.launch {
            container.settings.live.collect {
                container.iptvManager.refreshIntervalMs = it.playlistUpdateHours * 3_600_000L
                container.iptvUserAgent = it.userAgent
            }
        }
        container.appScope.launch {
            container.settings.live.map { it.backgroundUpdates to it.playlistUpdateHours }.distinctUntilChanged().collect { (on, hours) ->
                tv.halko.app.data.background.BackgroundUpdates.schedule(this@HalkoApplication, on, hours)
            }
        }
        container.appScope.launch {
            container.onScreen.collectLatest { on ->
                if (on) container.iptvManager.keepUpToDate {
                    // However recent the last update was, so not where data may cost money.
                    container.settings.live.first().updateOnStart && (isTelevision() || !onMeteredNetwork())
                }
            }
        }
    }
}

/** Whether the network in use may charge for data: mobile data, or a Wi-Fi network marked as metered. */
private fun Context.onMeteredNetwork(): Boolean =
    getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered != false

/** Manual dependency container. Swap for Hilt once the graph grows. */
class AppContainer(val app: Application) {
    val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + backgroundFailures { e ->
            // Addresses and keys are taken out, as in a crash report.
            runCatching { android.util.Log.w("Halko", tv.halko.app.data.diagnostics.CrashScrubber.scrub(android.util.Log.getStackTraceString(e))) }
        },
    )

    /** Completes once profiles, servers, playlists and sync have started (see [HalkoApplication.onCreate]). */
    val started = kotlinx.coroutines.CompletableDeferred<Unit>()

    // A server that doesn't take the connection within 5 s isn't there (a live one answers in well under a second, even
    // over a slow link); one that is there but slow to answer keeps 30 s.
    private val plainClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Sends a server's requests to its second address while the first can't be reached. */
    val secondAddresses: tv.halko.app.data.SecondAddresses = tv.halko.app.data.SecondAddresses(
        configs = { sourceManager.configs.value },
        isAt = { config, address -> sourceManager.isAt(config, address.toString()) },
        background = { work -> appScope.launch(Dispatchers.IO) { work() }; Unit },
    )

    val httpClient: OkHttpClient = plainClient.newBuilder().addInterceptor(secondAddresses).build()

    /** Where an address of a server's is asked for now. */
    fun addressInUse(url: String): String = url.toHttpUrlOrNull()?.let { secondAddresses.inUse(it).toString() } ?: url

    /** Silo's episode snapshots, in their own file: they can run to a few hundred kilobytes, rewritten at each sync. */
    private val siloHistory = object : SiloHistoryStore {
        private fun key(name: String) = stringPreferencesKey(name)

        override suspend fun read(key: String): String? = app.siloHistoryStore.data.first()[key(key)]

        override suspend fun write(key: String, value: String) {
            app.siloHistoryStore.edit { it[key(key)] = value }
        }
    }

    private fun serverFactories(client: OkHttpClient) = listOf(
        PlexSourceFactory(client),
        SiloSourceFactory(client, siloHistory),
        JellyfinSourceFactory(client, JfFlavour.JELLYFIN),
        JellyfinSourceFactory(client, JfFlavour.EMBY),
    )

    val settings = SettingsRepository(app.settingsStore)

    /** The phone's bottom bar as arranged; null until it is read. Kept here so turning the phone doesn't read it again. */
    val phoneBar: kotlinx.coroutines.flow.StateFlow<tv.halko.app.data.settings.PhoneBar?> =
        settings.phoneBar.stateIn(appScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, null)
    val profileManager = ProfileManager(app.settingsStore)
    /** Side menu sections: where each library goes, per profile. */
    val libraryPlaces by lazy { tv.halko.app.data.sections.LibraryPlaces(app.settingsStore, profileManager.active) }
    /** Where each show is being watched, per profile. */
    val seriesNotes by lazy { tv.halko.app.data.series.SeriesNotes(app.settingsStore, profileManager.active) }

    fun sourceStoreFor(profileId: String) = SourceStore(app.settingsStore, keyName = "sources" + ProfileManager.scope(profileId))

    private val profileSwitch by lazy {
        tv.halko.app.data.ProfileSwitch(
            profileManager,
            withdraw = { sourceManager.withdraw() },
            useServersOf = { sourceManager.switchStore(sourceStoreFor(it)) },
            changed = { iptvManager.profileChanged() },
        )
    }

    /** Switches the whole app to another Halko profile; false when it was removed meanwhile, and nothing changes. */
    suspend fun switchProfile(profileId: String): Boolean = profileSwitch.to(profileId)

    /**
     * Removes a profile not in use, with its servers (signed out), sync sign-ins, favourites, watch history, side menu
     * choices and series notes.
     */
    val profileRemoval by lazy {
        tv.halko.app.data.ProfileRemoval(
            profileManager,
            servers = { sourceStoreFor(it).load() },
            signOut = { sourceManager.signOut(it) },
            forget = listOf<suspend (String) -> Unit>(
                { id -> sourceStoreFor(id).clear() },
                { id -> syncManager.forget(id) },
                { id -> iptvManager.removeProfile(id) },
                { id -> kotlinx.coroutines.withContext(Dispatchers.IO) { history.forget(id) } },
                { id -> libraryPlaces.forget(id) },
                { id -> seriesNotes.forget(id) },
                { id -> discover.endSeerrSessionsOf(id); seerrAccounts.forget(id) },
                { id -> notices.forget(id) },
            ),
            keepOnly = listOf<suspend (() -> Set<String>) -> Unit>(
                { ids -> kotlinx.coroutines.withContext(Dispatchers.IO) { history.keepOnly(ids()) } },
                { ids -> libraryPlaces.keepOnly(ids) },
                { ids -> seriesNotes.keepOnly(ids) },
                { ids -> notices.keepOnly(ids) },
                { ids -> seerrAccounts.keepOnly(ids) },
            ),
            log = { what, e ->
                runCatching { android.util.Log.w("Halko", "Failed $what: " + tv.halko.app.data.diagnostics.CrashScrubber.scrub(android.util.Log.getStackTraceString(e))) }
            },
        )
    }

    /** The User-Agent from Live TV settings, for IPTV requests; kept current by [HalkoApplication]. */
    @Volatile var iptvUserAgent: String = tv.halko.app.provider.iptv.IptvUserAgents.DEFAULT

    val sourceRegistry = SourceRegistry()
    /** Which servers can't be reached just now, for the side menu's status line and the player's notices. */
    val serverReach = tv.halko.app.data.ServerReach()
    val homeAggregator = HomeAggregator(serverReach, kotlinx.coroutines.Dispatchers.Default)

    val sourceManager: SourceManager = SourceManager(
        context = app,
        store = sourceStoreFor(ProfileManager.DEFAULT_ID),
        registry = sourceRegistry,
        factories = serverFactories(httpClient),
        plainFactories = serverFactories(plainClient),
        addressInUse = ::addressInUse,
        scope = appScope,
        // Called later, once the catalogue below exists.
        catalogLookup = { source, type, ids -> catalog.find(source, type, ids) },
    )

    val syncManager = SyncManager(
        dataStore = app.settingsStore,
        profile = profileManager.active,
        registry = sourceRegistry,
        configs = sourceManager.configs,
        client = httpClient,
        scope = appScope,
    )

    val watchNext = tv.halko.app.tv.WatchNextPublisher(app)

    /** Watched, watchlist and Continue Watching actions shared by every screen that shows titles. */
    // Called later, once the catalogue below exists.
    val mediaActions = MediaActions(
        sourceRegistry,
        syncManager,
        onWatched = { ref, watched, show -> catalog.noteWatched(ref, watched, show) },
        continueCopies = homeAggregator::continueCopies,
        copies = { catalog.copiesOf(it) },
    )
    val themeMusic = tv.halko.app.data.ThemeMusic(app, ::addressInUse)

    /** The viewer's country: age ratings, Discover's services and release dates follow it. */
    val country = tv.halko.app.data.settings.CountrySetting(app.settingsStore, appScope)

    /** Each profile's own Seerr sign-in. */
    val seerrAccounts by lazy { tv.halko.app.data.discover.SeerrAccounts(app.settingsStore, profileManager.active) }

    val discover = DiscoverRepository(
        app.settingsStore,
        httpClient,
        sourceRegistry,
        appScope,
        seerrAccounts = seerrAccounts,
        profileId = { profileManager.active.value },
        profileServers = { sourceStoreFor(profileManager.active.value).load() },
        householdServers = { profileManager.profiles.value.flatMap { p -> runCatching { sourceStoreFor(p.id).load() }.getOrDefault(emptyList()) } },
    ) { type, ids -> catalog.owned(type, ids) }

    /** Watchlist titles that came out or reached a server: a note in Halko, Watch Next cards on a TV, a notification on a phone if wanted. */
    val watchlistNotes by lazy {
        val dates = tv.halko.app.data.watchlist.WatchlistDates(discover)
        val notifications = tv.halko.app.data.watchlist.OutNotifications(app)
        tv.halko.app.data.watchlist.WatchlistNotes(
            syncManager.local,
            refreshDates = { profileId, now, today -> dates.refresh(syncManager.local, profileId, now, today, WATCHLIST_NOTE_LOOKUPS) },
            television = app.isTelevision(),
            publishCards = watchNext::publishWatchlist,
            publishedCards = watchNext::watchlistSignature,
            rememberCards = watchNext::rememberWatchlistSignature,
            notify = notifications::post,
            copies = { entries -> catalog.copiesWith(entries.map { it.type to it.ids }) },
        )
    }

    /** Each profile's notifications, from its servers' own inboxes. */
    val notices by lazy {
        tv.halko.app.data.notices.NoticeCentre(
            app.settingsStore,
            profileManager.active,
            sources = { sourceRegistry.sources.value },
            savedServers = { id -> runCatching { sourceStoreFor(id).load().map { it.id.value }.toSet() }.getOrNull() },
            scope = appScope,
            seerr = { id -> discover.seerrReaders(id) },
            seerrRefused = { id, seerrId, signIn -> discover.seerrSignInRefused(id, seerrId, signIn) },
        )
    }

    /** Whether one of Halko's screens is showing; set on the main thread. Checks wait for start-up ([started]) as well. */
    val onScreen = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** The start-up guard as the catalogue and Home see it. */
    val heapSafety = (app as HalkoApplication).startGuard.let { guard ->
        tv.halko.app.data.catalog.HeapSafety(
            light = { guard.light },
            memoryError = { guard.crashed(OutOfMemoryError()) },
            loaded = guard::finish,
            tryAgain = guard::tryAgain,
            paused = { guard.paused },
        )
    }

    /** Clears Halko's copy of the libraries and reads them again (offered after starts keep closing). */
    fun rebuildLibraryCopy() {
        appScope.launch { catalog.rebuild() }
    }

    /** Leaves light mode: Home builds its catalogue rows again and the next start is an ordinary one. */
    fun tryAgainAfterLightMode() {
        val wasPaused = heapSafety.paused()
        heapSafety.tryAgain()
        catalog.lightModeEnded()
        // Reading had stopped while paused: start it now rather than at the next hourly check.
        if (wasPaused) catalog.refreshNow()
    }

    val catalog = tv.halko.app.data.catalog.CatalogManager(
        tv.halko.app.data.catalog.CatalogDatabase(app),
        sourceRegistry,
        appScope,
        loading = libraryPlaces.loading(profileManager.profiles),
        safety = heapSafety,
    )

    init {
        sourceManager.onReplaced = { old, new ->
            libraryPlaces.renameServer(old.value, new.value)
            seriesNotes.renameServer(old.value, new.value)
            settings.updateSmartLists { tv.halko.app.data.smart.SmartList.renameServer(it, old.value, new.value) }
        }
    }

    /** Each library's side menu place, for the rail and the library screens. */
    val librarySections by lazy { tv.halko.app.data.sections.LibrarySections(sourceRegistry, catalog, libraryPlaces, appScope, tv.halko.app.data.sections.SavedSuggestions(libraryPlaces)) }

    val history = tv.halko.app.data.history.WatchHistory(app)

    val onlineLists = tv.halko.app.data.lists.OnlineLists(
        lists = settings.onlineLists,
        update = settings::updateOnlineLists,
        // Not the cache folder: uploads live here and Android may clear that.
        cacheDir = app.filesDir,
        catalogue = { listed, byTitle, leaveOut -> catalog.mergedFor(listed, byTitle, "online lists", leaveOut) },
        hydrate = { catalog.hydrate(it) },
        mdbKey = { syncManager.settings.value.apiKey },
        traktClientId = { syncManager.settings.value.trackers[tv.halko.app.data.sync.Tracker.TRAKT]?.clientId },
        traktToken = { syncManager.trackers.tokenSource(tv.halko.app.data.sync.Tracker.TRAKT, profileManager.active.value) },
        tmdb = discover::tmdbClient,
        http = httpClient,
        scope = appScope,
    )

    val calendar = tv.halko.app.data.CalendarRepository(sourceRegistry, catalog, discover)

    val updater = tv.halko.app.data.update.Updater(app, app.settingsStore, httpClient, appScope)

    val webUi by lazy { tv.halko.app.data.webui.WebUiManager(app, app.settingsStore, this, appScope) }

    val iptvManager = IptvManager(
        context = app,
        store = SourceStore(app.settingsStore, keyName = "iptv_sources"),
        db = IptvDatabase(app),
        factories = listOf(XtreamSourceFactory(httpClient) { iptvUserAgent }, M3uSourceFactory(httpClient) { iptvUserAgent }),
        scope = appScope,
        profile = profileManager.active,
    )

    /** Set-up: whether it was finished, what exists, and the pass in progress. */
    val setup = tv.halko.app.data.setup.SetupSession(
        app.settingsStore,
        appScope,
        kotlinx.coroutines.flow.combine(
            sourceManager.configs,
            iptvManager.playlists,
            kotlinx.coroutines.flow.combine(profileManager.profiles, profileManager.active) { list, id ->
                list.firstOrNull { it.id == id }?.name ?: "Me"
            },
            kotlinx.coroutines.flow.combine(discover.myServices, discover.settings) { mine, d -> mine?.size to d.configured },
            syncManager.settings,
        ) { servers, playlists, name, (services, tmdb), sync ->
            val sources = (servers + playlists)
                .mapNotNull { c -> tv.halko.app.data.setup.SetupKind.of(c.factoryKind)?.let { it to c.displayName } }
                .groupBy({ it.first }, { it.second })
            tv.halko.app.data.setup.SetupFacts(
                sources = sources,
                profileName = name,
                servicesChosen = services,
                tmdbKey = tmdb,
                syncOn = !sync.apiKey.isNullOrBlank() || sync.trackers.values.any { it.signedIn },
            )
        },
    )

    /** One search for the Search screen, voice requests and launcher search. */
    val search by lazy { tv.halko.app.data.search.HalkoSearch(sourceRegistry, iptvManager, discover) }

    /** A query from "Search for … on Halko", waiting for the Search screen to take it. */
    val pendingSearch = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /**
     * Checks for watchlist titles that came out or reached a server a little after start-up and after each profile
     * switch, then every few hours while Halko runs, and once the titles settle after a library read or a sync (not more
     * than every few minutes). The background job checks too ([tv.halko.app.data.background.BackgroundUpdateJob]).
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, kotlinx.coroutines.FlowPreview::class)
    fun watchlistNotesStart() {
        appScope.launch {
            kotlinx.coroutines.flow.merge(
                catalog.revision.drop(1).map { },
                syncManager.syncing.drop(1).filter { !it }.map { },
            ).debounce(WATCHLIST_NOTE_SETTLE_MS).collect {
                runCatching { watchlistNotes.check() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            }
        }
        appScope.launch {
            profileManager.active.collectLatest {
                watchlistNotes.profileChanged()
                kotlinx.coroutines.delay(WATCHLIST_NOTE_DELAY_MS)
                while (true) {
                    runCatching { watchlistNotes.check() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                    kotlinx.coroutines.delay(WATCHLIST_NOTE_EVERY_MS)
                }
            }
        }
    }

    /**
     * Checks the servers' inboxes while Halko is on screen: a little after it comes to the front or the profile changes
     * (once the profile's servers are back), then every [NOTICE_EVERY_MS].
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun noticesStart() {
        appScope.launch {
            kotlinx.coroutines.flow.combine(profileManager.active, onScreen) { _, on -> on }.collectLatest { on ->
                if (!on) return@collectLatest
                kotlinx.coroutines.delay(NOTICE_DELAY_MS)
                while (true) {
                    runCatching { notices.check() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                    kotlinx.coroutines.delay(NOTICE_EVERY_MS)
                }
            }
        }
    }
}

private const val NOTICE_DELAY_MS = 5_000L
private const val NOTICE_EVERY_MS = 15 * 60_000L

/** TMDB lookups for watchlist dates in one check; the rest wait for the next. */
private const val WATCHLIST_NOTE_LOOKUPS = 20
private const val WATCHLIST_NOTE_DELAY_MS = 20_000L
private const val WATCHLIST_NOTE_EVERY_MS = 6 * 60 * 60_000L
/** Quiet time after a library read or sync before looking for watchlist titles that reached a server. */
private const val WATCHLIST_NOTE_SETTLE_MS = 2 * 60_000L

/**
 * Waits for [AppContainer.started], so a screen or a link doesn't take the empty server list of the first moments for
 * having none. Gives up after [timeoutMs], so a store that never answers can't hold start-up; false then.
 */
internal suspend fun awaitStartUp(started: kotlinx.coroutines.Deferred<Unit>, timeoutMs: Long = START_UP_WAIT_MS): Boolean =
    kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { started.await() } != null

private const val START_UP_WAIT_MS = 5_000L

/** How long Halko running without closing counts as a start that got through loading. */
private const val GOOD_START_MS = 90_000L
