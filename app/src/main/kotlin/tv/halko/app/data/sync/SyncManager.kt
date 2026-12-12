// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.SyncConflictPolicy
import tv.halko.app.data.CryptoBox
import tv.halko.app.data.ProfileManager
import tv.halko.app.data.SourceRegistry
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.ScrobbleEvent
import tv.halko.app.provider.SignInExpiredException
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.SyncEntry
import tv.halko.app.provider.SyncIdentity
import tv.halko.app.provider.SyncService
import tv.halko.app.provider.silo.SiloSourceFactory
import tv.halko.app.sync.mdblist.MdbListSyncService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap

data class SyncSettings(
    val apiKey: String? = null,
    val account: String? = null,
    val policy: SyncConflictPolicy = SyncConflictPolicy.MOST_RECENT_WINS,
    val scrobble: Boolean = true,
    /** Per-source choice for every service; absent means the default (on, except Silo with MDBList, which Silo syncs itself). */
    val sourceOverrides: Map<String, Boolean> = emptyMap(),
    val lastSyncEpochMs: Long? = null,
    val lastResult: String? = null,
    val trackers: Map<Tracker, TrackerState> = emptyMap(),
    /** Each service's own choices, by [SyncServiceIds.MDBLIST] or [Tracker.id]. */
    val services: Map<String, ServiceSync> = emptyMap(),
    val intervalHours: Int = 6,
    /** How far back a service's first sync reaches; 0 for everything. */
    val lookbackDays: Int = 30,
) {
    /** [service]'s choices, with what it hasn't chosen taken from the shared settings. */
    fun options(service: String): ServiceSync {
        val own = services[service] ?: ServiceSync()
        // A service that keeps no watched history syncs its watchlist alone.
        if (Tracker.of(service)?.tracksWatched == false) return own.copy(direction = SyncDirection.OFF, scrobble = false)
        return own.copy(direction = own.direction ?: SyncDirection.of(policy), scrobble = own.scrobble ?: scrobble)
    }

    val intervalMs: Long get() = intervalHours * 60 * 60_000L

    val mdblistConnected: Boolean get() = !apiKey.isNullOrBlank()

    /** Any tracking service at all. */
    val connected: Boolean get() = mdblistConnected || trackers.values.any { it.signedIn }

    /** Any connected service that keeps watched history. */
    val tracksWatched: Boolean get() = mdblistConnected || trackers.any { (t, s) -> s.signedIn && t.tracksWatched }

    /** Each connected service by name, with who is signed in. */
    val accounts: List<Pair<String, String?>>
        get() = listOfNotNull(("MDBList" to account).takeIf { mdblistConnected }) +
            trackers.filterValues { it.signedIn }.map { (t, s) -> t.label to s.account }

    /** When each connected service last synced; null for one that never has. */
    private val syncTimes: List<Long?>
        get() = (if (mdblistConnected) listOf(lastSyncEpochMs) else emptyList()) +
            trackers.filter { (t, s) -> s.signedIn && t.tracksWatched }.values.map { it.lastSyncEpochMs }

    val latestSyncEpochMs: Long? get() = syncTimes.filterNotNull().maxOrNull()

    /** Some connected service that syncs watched history hasn't for [intervalMs]. */
    fun due(now: Long): Boolean = (listOf(SyncServiceIds.MDBLIST) + Tracker.entries.map { it.id }).any { isDue(it, now) }

    /** [service] is connected, syncs watched history, and hasn't for [intervalMs]. */
    fun isDue(service: String, now: Long): Boolean {
        val tracker = Tracker.entries.firstOrNull { it.id == service }
        val connected = if (tracker == null) mdblistConnected else trackers[tracker]?.signedIn == true
        if (!connected || options(service).direction == SyncDirection.OFF) return false
        val last = if (tracker == null) lastSyncEpochMs else trackers[tracker]?.lastSyncEpochMs
        return last == null || now - last > intervalMs
    }

    /** Whether [config]'s plays go to [service] ([SyncServiceIds.MDBLIST] or a [Tracker.id]). */
    fun includes(config: SourceConfig, service: String): Boolean =
        sourceOverrides[config.id.value] ?: !(config.factoryKind == SiloSourceFactory.KIND && service == SyncServiceIds.MDBLIST)

    /** The server's one switch: on when a connected service syncs it (Trakt's default when none is connected). */
    fun includes(config: SourceConfig): Boolean {
        val services = (if (mdblistConnected) listOf(SyncServiceIds.MDBLIST) else emptyList()) +
            trackers.filter { (t, s) -> s.signedIn && t.tracksWatched }.keys.map { it.id }
        return services.ifEmpty { listOf(Tracker.TRAKT.id) }.any { includes(config, it) }
    }

    /**
     * The server's switch set to [on]. Where that matches what the server does by default, the saved choice is dropped,
     * so the per-service defaults come back (a Silo server stays out of MDBList); otherwise it covers every service.
     */
    fun withServerSwitch(config: SourceConfig, on: Boolean): SyncSettings {
        val byDefault = copy(sourceOverrides = sourceOverrides - config.id.value)
        return if (byDefault.includes(config) == on) byDefault
        else copy(sourceOverrides = sourceOverrides + (config.id.value to on))
    }
}

/**
 * Two-way watched sync with the connected tracking services (MDBList, Trakt, Simkl) plus live scrobbling.
 *
 * The conflict policy decides direction: two-way pushes local plays and pulls MDBList
 * plays; "media servers win" only pushes; "tracking services win" only pulls. Unwatching is
 * never synced, so a sync can only add watched state, never wipe it.
 */
class SyncManager(
    private val dataStore: DataStore<Preferences>,
    /** Active Halko profile: each profile has its own connections and settings. */
    private val profile: StateFlow<String>,
    private val registry: SourceRegistry,
    private val configs: StateFlow<List<SourceConfig>>,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
) {
    private class Keys(suffix: String) {
        val apiKey = stringPreferencesKey("mdblist_api_key$suffix")
        val account = stringPreferencesKey("mdblist_account$suffix")
        val policy = stringPreferencesKey("sync_policy$suffix")
        val scrobble = booleanPreferencesKey("sync_scrobble$suffix")
        val overrides = stringPreferencesKey("sync_source_overrides$suffix")
        val lastSync = longPreferencesKey("sync_last$suffix")
        val lastResult = stringPreferencesKey("sync_last_result$suffix")
        val echoes = stringPreferencesKey("sync_echoes$suffix")
        val services = stringPreferencesKey("sync_services$suffix")
        val interval = intPreferencesKey("sync_interval_hours$suffix")
        val lookback = intPreferencesKey("sync_lookback_days$suffix")
        val firstStarts = stringPreferencesKey("sync_first_starts$suffix")

        val all: List<Preferences.Key<*>>
            get() = listOf(apiKey, account, policy, scrobble, overrides, lastSync, lastResult, echoes, services, interval, lookback, firstStarts)
    }

    private fun keys(profileId: String) = Keys(ProfileManager.scope(profileId))

    /** The Trakt and Simkl sign-ins. */
    val trackers: TrackerAccounts = TrackerAccounts(dataStore, profile, client, scope) { tracker, profileId ->
        // A new sign-in may be to another account: what the last one held says nothing about this one.
        local.change(profileId) { tv.halko.app.data.watchlist.WatchlistMerge.forget(it, tracker.id) }
        sync()
    }

    /** Deletes a removed profile's MDBList key, Trakt and Simkl sign-ins and sync settings; other profiles' stay. */
    suspend fun forget(profileId: String) {
        val k = keys(profileId)
        dataStore.edit { p -> k.all.forEach { p.remove(it) } }
        trackers.forget(profileId)
        local.forget(profileId)
    }

    private fun read(p: Preferences, profileId: String): SyncSettings {
        val k = keys(profileId)
        return SyncSettings(
            apiKey = p[k.apiKey]?.let { runCatching { CryptoBox.decrypt(it) }.getOrNull() },
            account = p[k.account],
            policy = p[k.policy]?.let { runCatching { SyncConflictPolicy.valueOf(it) }.getOrNull() } ?: SyncConflictPolicy.MOST_RECENT_WINS,
            scrobble = p[k.scrobble] ?: true,
            sourceOverrides = p[k.overrides]?.let { runCatching { json.decodeFromString(overridesSerializer, it) }.getOrNull() }.orEmpty(),
            lastSyncEpochMs = p[k.lastSync],
            lastResult = p[k.lastResult],
            trackers = trackers.read(p, profileId),
            services = p[k.services]?.let { runCatching { json.decodeFromString(servicesSerializer, it) }.getOrNull() }.orEmpty(),
            intervalHours = p[k.interval] ?: 6,
            lookbackDays = p[k.lookback] ?: 30,
        )
    }

    val settings: StateFlow<SyncSettings> = combine(dataStore.data, profile, ::read).stateIn(scope, SharingStarted.Eagerly, SyncSettings())

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val syncLock = Mutex()
    private val identities = ConcurrentHashMap<MediaRef, SyncIdentity>()

    fun start() {
        scope.launch {
            delay(STARTUP_DELAY_MS) // let sources load and the UI settle first
            while (true) {
                val s = settings.value
                if (s.due(System.currentTimeMillis())) sync(onlyIfDue = true)
                delay(CHECK_INTERVAL_MS)
            }
        }
    }

    private fun service(key: String): SyncService = MdbListSyncService(client, key)

    private class Linked(val label: String, val service: SyncService, val tracker: Tracker?) {
        val id: String get() = tracker?.id ?: SyncServiceIds.MDBLIST
    }

    private suspend fun linked(s: SyncSettings = settings.value, profileId: String): List<Linked> =
        listOfNotNull(s.apiKey?.let { Linked("MDBList", service(it), null) }) +
            Tracker.entries.mapNotNull { t -> trackers.service(t, profileId)?.let { Linked(t.label, it, t) } }

    /** Validates the key with MDBList and saves it. Throws [ProviderException] with a readable message. */
    suspend fun connect(apiKey: String) {
        val profileId = profile.value
        val key = apiKey.trim()
        if (key.isEmpty()) throw ProviderException("Paste your MDBList API key.")
        val account = try {
            service(key).accountName()
        } catch (e: ProviderException) {
            throw e
        } catch (e: Exception) {
            throw ProviderException("Couldn't reach MDBList. Check your connection.", e)
        }
        val k = keys(profileId)
        val before = read(dataStore.data.first(), profileId).account?.takeIf { it != MDBLIST_UNNAMED }
        val sealed = CryptoBox.encrypt(key)
        // Held so a watchlist join can't read the new account's list against the old one's marks.
        watchlistLock.withLock {
            dataStore.edit {
                it[k.apiKey] = sealed
                it[k.account] = account
                it.remove(k.lastSync)
                it.remove(k.lastResult)
            }
            // Another account's key: what the last one's watchlist held says nothing about this one. The same account
            // keeps what it is still owed. An account with no name ([MDBLIST_UNNAMED]) can't be told apart from another.
            if (before == null || before != account) {
                local.change(profileId) { tv.halko.app.data.watchlist.WatchlistMerge.forget(it, SyncServiceIds.MDBLIST) }
            }
        }
        scope.launch { sync() }
    }

    suspend fun disconnect() {
        forgetWatchlists()
        val k = keys(profile.value)
        dataStore.edit { p ->
            p.remove(k.apiKey)
            p.remove(k.account)
            p.remove(k.lastSync)
            p.remove(k.lastResult)
        }
    }

    suspend fun update(change: (SyncSettings) -> SyncSettings) {
        val profileId = profile.value
        val k = keys(profileId)
        // Read inside the edit, so two quick changes each build on the other rather than on the same old settings.
        dataStore.edit {
            val next = change(read(it, profileId))
            it[k.policy] = next.policy.name
            it[k.scrobble] = next.scrobble
            it[k.overrides] = json.encodeToString(overridesSerializer, next.sourceOverrides)
            it[k.services] = json.encodeToString(servicesSerializer, next.services)
            it[k.interval] = next.intervalHours
            it[k.lookback] = next.lookbackDays
        }
        forgetWatchlists()
        // Return once [settings] shows the change, so a caller reading it straight after sees what was saved.
        val saved = read(dataStore.data.first(), profile.value)
        withTimeoutOrNull(SETTLE_MS) { settings.first { it == saved } }
    }

    fun syncNow() {
        scope.launch { sync() }
    }

    /** The servers that sync watched history with [service] ([SyncServiceIds.MDBLIST] or a [Tracker.id]). */
    private fun syncedSources(s: SyncSettings, service: String): List<MediaSource> {
        val included = configs.value.filter { s.includes(it, service) }.map { it.id }.toSet()
        return registry.sources.value.filter { it.id in included && MediaSource.Capability.WATCH_SYNC in it.capabilities }
    }

    /** Syncs when connected and the last sync is older than the chosen interval (background updates). */
    suspend fun syncIfDue() = sync(onlyIfDue = true)

    suspend fun sync(onlyIfDue: Boolean = false) = syncLock.withLock {
        val profileId = profile.value
        val k = keys(profileId)
        // Read afresh rather than from [settings]: a service may have been connected a moment ago.
        val s = read(dataStore.data.first(), profileId)
        // Checked under the lock, so a sync that just finished isn't repeated.
        val now = System.currentTimeMillis()
        if (onlyIfDue && !s.due(now)) return@withLock
        // When only what is due syncs, a service that keeps failing doesn't bring the others along every time.
        val links = linked(s, profileId)
        val syncing = links.filter { s.options(it.id).direction != SyncDirection.OFF }
        val services = syncing.filter { !onlyIfDue || s.isDue(it.id, now) }
        if (services.isEmpty()) {
            // With only watchlists connected there is no history to sync, but asking for a sync still joins them.
            if (!onlyIfDue && links.isNotEmpty()) attempt { syncWatchlist(force = true) }
            return@withLock
        }
        // Taken once: a profile switch mid-run swaps the registry for the other profile's servers and server users.
        val sources = services.associate { it.id to syncedSources(s, it.id) }
        _syncing.value = true
        try {
            val results = services.mapNotNull { link ->
                // The run belongs to the profile it started for; after a switch, the rest of it stops.
                if (profile.value != profileId) return@mapNotNull null
                val startedAt = System.currentTimeMillis()
                val last = link.tracker?.let { s.trackers.getValue(it).lastSyncEpochMs } ?: s.lastSyncEpochMs.takeIf { link.tracker == null }
                val result = try {
                    // A first sync looks back as far as chosen (a month unless changed) rather than a whole history, from the
                    // same point at each attempt until one succeeds.
                    val since = last?.minus(OVERLAP_MS) ?: firstStart(k, link.id, startedAt, s.lookbackDays)
                    syncWith(link.service, sources.getValue(link.id), k, since, s.options(link.id).direction ?: SyncDirection.TWO_WAY, "$profileId/${link.id}").also {
                        if (link.tracker == null) dataStore.edit { p -> p[k.lastSync] = startedAt }
                        else trackers.synced(link.tracker, profileId, startedAt)
                        // Only tidying: the sync itself already counts as done, so a failure here mustn't report it as failed.
                        if (last == null) {
                            try {
                                forgetFirstStart(k, link.id)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SignInExpiredException) {
                    link.tracker?.let { trackers.markStale(it, profileId) }
                    "Failed: ${e.message}"
                } catch (e: Exception) {
                    "Failed: ${e.message ?: "unknown error"}"
                }
                if (syncing.size == 1) result else "${link.label}: $result"
            }
            // The watchlists join in the same run, so the result line says what moved (most on a first connection).
            val moved = if (profile.value == profileId) attempt { syncWatchlist(force = true) }?.line else null
            dataStore.edit { it[k.lastResult] = (results + listOfNotNull(moved)).joinToString(" · ") }
        } finally {
            _syncing.value = false
        }
        Unit
    }

    private suspend fun syncWith(service: SyncService, sources: List<MediaSource>, k: Keys, since: Long, direction: SyncDirection, reader: String): String {
        var pushed = 0
        var pulled = 0
        val pushAllowed = direction.pushes
        val pullAllowed = direction.pulls

        // A server that can't be read fails the sync rather than being passed over: the sync time then stays put, so
        // its plays are read again next time instead of being skipped for good.
        val bySource = if (pushAllowed) sources.map { src -> src.id to src.watchedSince(since, reader) } else emptyList()
        val localPlays = bySource.flatMap { it.second }
        if (localPlays.isNotEmpty()) {
            val plays = SyncEchoes.restore(localPlays.map { SyncEntry(it.identity, it.watchedAtEpochMs) }, echoes(k))
            service.pushWatched(plays.distinctBy { it.identity })
            pushed = localPlays.size
        }
        if (pullAllowed) {
            // What was just sent comes back too: another server may still have it unwatched. The server that reported
            // it is passed over.
            val watchedOn = HashMap<SyncIdentity, MutableSet<tv.halko.app.core.model.SourceId>>()
            bySource.forEach { (id, plays) -> plays.forEach { watchedOn.getOrPut(it.identity) { HashSet() } += id } }
            val remote = service.pullWatched(since.takeIf { it > 0 }).distinctBy { it.identity }
            val outcome = SyncPull.markWatched(remote, sources, skip = watchedOn, save = { marked ->
                dataStore.edit { p ->
                    val old = p[k.echoes]?.let { runCatching { json.decodeFromString(echoSerializer, it) }.getOrNull() }.orEmpty()
                    p[k.echoes] = json.encodeToString(echoSerializer, SyncEchoes.remember(old, marked, System.currentTimeMillis()))
                }
            })
            pulled = outcome.marked
            // A server that didn't answer at all fails the sync, so the sync time stays put and its plays are read
            // again next time rather than missed for good (as when a server can't be read for the push).
            if (outcome.failed > 0) {
                throw ProviderException("Sent $pushed, marked $pulled watched; a server didn't answer, so this sync will be tried again.")
            }
        }
        return "Sent $pushed, marked $pulled watched"
    }

    private fun firstStarts(p: Preferences, k: Keys): Map<String, FirstStart> =
        p[k.firstStarts]?.let { runCatching { json.decodeFromString(firstStartsSerializer, it) }.getOrNull() }.orEmpty()

    /** Where [id]'s first sync looks back from: the point its first attempt chose, kept until one succeeds. */
    private suspend fun firstStart(k: Keys, id: String, now: Long, lookbackDays: Int): Long {
        var start = 0L
        dataStore.edit { p ->
            val saved = firstStarts(p, k)
            val chosen = FirstSyncStart.startFor(saved, id, now, lookbackDays)
            if (saved[id] != chosen) p[k.firstStarts] = json.encodeToString(firstStartsSerializer, saved + (id to chosen))
            start = chosen.from
        }
        return start
    }

    private suspend fun forgetFirstStart(k: Keys, id: String) {
        dataStore.edit { p ->
            val saved = firstStarts(p, k)
            if (id in saved) p[k.firstStarts] = json.encodeToString(firstStartsSerializer, saved - id)
        }
    }

    private suspend fun echoes(k: Keys): List<SyncEcho> =
        dataStore.data.first()[k.echoes]?.let { runCatching { json.decodeFromString(echoSerializer, it) }.getOrNull() }.orEmpty()

    @Volatile private var watchlistCache: Pair<String, List<MediaItem>>? = null
    @Volatile private var watchlistAt = 0L

    private fun cacheKey() = profile.value + "|" + settings.value.accounts.joinToString { it.first + it.second } + "|" +
        watchlistServices().joinToString()

    private fun watchlistServices(s: SyncSettings = settings.value): List<String> =
        (listOf(SyncServiceIds.MDBLIST) + Tracker.entries.map { it.id }).filter { s.options(it).watchlist }

    /**
     * [profileId]'s connected services whose watchlist is turned on, read from its saved settings rather than
     * [settings], which catches up with a profile switch a moment later.
     */
    private suspend fun watchlistLinks(profileId: String): List<Linked> {
        val s = read(dataStore.data.first(), profileId)
        val on = watchlistServices(s)
        return linked(s, profileId).filter { it.id in on }
    }

    /** Each profile's own watchlist, kept on the device; the services' watchlists mirror it ([syncWatchlist]). */
    val local = tv.halko.app.data.watchlist.Watchlist(dataStore, profile)

    /** Halko always has a watchlist: its own, whether or not a service is connected. */
    val hasWatchlist: Boolean get() = true

    /** Whether any connected service's watchlist is in use. */
    val hasServiceWatchlist: Boolean
        get() = settings.value.let { s -> connectedIds(s).any { s.options(it).watchlist } }

    private fun connectedIds(s: SyncSettings): Set<String> =
        (if (s.mdblistConnected) setOf(SyncServiceIds.MDBLIST) else emptySet()) + s.trackers.filterValues { it.signedIn }.keys.map { it.id }

    private fun forgetWatchlists() {
        watchlistCache = null
        identityCache = null
    }

    /** Keeps a watchlist join ([syncWatchlist]) and the sending of an add or removal apart. */
    private val watchlistLock = Mutex()

    /** When each profile's watchlist was last joined with its services. */
    private val watchlistSyncedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Joins Halko's watchlist with each connected service's, both ways ([tv.halko.app.data.watchlist.WatchlistMerge]):
     * reads each, then sends what each is owed. At most every [WATCHLIST_TTL_MS] unless [force]d.
     */
    suspend fun syncWatchlist(force: Boolean = false): WatchlistMoved {
        // The whole run belongs to the profile it started for: its services, and its list, even if the viewer
        // switches profile while a service answers.
        val profileId = profile.value
        val now = System.currentTimeMillis()
        if (!force && now - (watchlistSyncedAt[profileId] ?: 0L) < WATCHLIST_TTL_MS) return WatchlistMoved(0, 0)
        watchlistSyncedAt[profileId] = now
        var came = 0
        var sent = 0
        // Held while a reply is read and joined: an add sent while a reply was on its way would otherwise be taken as
        // removed there, since the older reply doesn't list it.
        watchlistLock.withLock {
            for (link in watchlistLinks(profileId)) {
                val reply = attempt { stale(link, profileId) { link.service.pullWatchlist() } }
                val before = local.read(profileId).entries.size
                val after = local.change(profileId) { tv.halko.app.data.watchlist.WatchlistMerge.read(it, link.id, reply, now) }.entries.size
                came += (after - before).coerceAtLeast(0)
                if (reply != null) sent += deliver(link, profileId)
            }
        }
        forgetWatchlists()
        return WatchlistMoved(came, sent)
    }

    /** What a watchlist sync moved: titles that came in from the services and titles sent out to them. */
    data class WatchlistMoved(val cameIn: Int, val sentOut: Int) {
        /** "Watchlist: 12 in, 3 out" for the sync result line; null when nothing moved. */
        val line: String?
            get() = if (cameIn == 0 && sentOut == 0) null else "Watchlist: $cameIn in, $sentOut out"
    }

    /** Sends [link] what it is owed, marking each as done once it got there; returns how many titles were added. */
    private suspend fun deliver(link: Linked, profileId: String): Int {
        val (adds, removes) = tv.halko.app.data.watchlist.WatchlistMerge.owed(local.read(profileId), link.id)
        var added = 0
        for (identity in adds) {
            when (attempt { held(link, profileId) { link.service.addToWatchlist(identity) } }) {
                true -> {
                    added++
                    local.change(profileId) { tv.halko.app.data.watchlist.WatchlistMerge.delivered(it, link.id, identity.type, identity.ids, added = true) }
                }
                false -> local.change(profileId) { tv.halko.app.data.watchlist.WatchlistMerge.unsupported(it, link.id, identity.type, identity.ids, added = true) }
                null -> Unit
            }
        }
        for (identity in removes) {
            when (attempt { held(link, profileId) { link.service.removeFromWatchlist(identity) } }) {
                true -> local.change(profileId) { tv.halko.app.data.watchlist.WatchlistMerge.delivered(it, link.id, identity.type, identity.ids, added = false) }
                false -> local.change(profileId) { tv.halko.app.data.watchlist.WatchlistMerge.unsupported(it, link.id, identity.type, identity.ids, added = false) }
                null -> Unit
            }
        }
        return added
    }

    /** True once [block] got there; false when the service can't hold the title at all. */
    private suspend fun held(link: Linked, profileId: String, block: suspend () -> Unit): Boolean = try {
        stale(link, profileId) { block() }
        true
    } catch (e: tv.halko.app.provider.WatchlistUnsupported) {
        false
    }

    /** A sign-in the service turned down is refreshed before its next use, as for history (and signed out if that fails). */
    private suspend fun <T> stale(link: Linked, profileId: String, block: suspend () -> T): T = try {
        block()
    } catch (e: SignInExpiredException) {
        link.tracker?.let { trackers.markStale(it, profileId) }
        throw e
    }

    /** Halko's watchlist, newest first, joined with the services' first when they are due. */
    private suspend fun watchlist(profileId: String): List<SyncIdentity> {
        tv.halko.app.data.diagnostics.StartTiming.timed({ "watchlist: service" }) { attempt { syncWatchlist() } }
        return local.read(profileId).entries.map { it.identity }
    }

    /**
     * Watchlist titles that a connected server has, as playable items for the Home "Watchlist" row.
     * Cached for 30 minutes to stay well inside the services' limits.
     */
    suspend fun watchlistItems(sources: List<MediaSource>): List<MediaItem> {
        val profileId = profile.value
        val key = cacheKey() + "|" + local.read(profileId).entries.size
        watchlistCache?.takeIf { it.first == key && System.currentTimeMillis() - watchlistAt < WATCHLIST_TTL_MS }?.let { return it.second }
        val identities = watchlist(profileId)
        val candidates = sources.filter { MediaSource.Capability.WATCH_SYNC in it.capabilities }
        val found = tv.halko.app.data.diagnostics.StartTiming.timed({ "watchlist: match ${identities.size.coerceAtMost(WATCHLIST_LIMIT)} titles on ${candidates.size} servers" }) {
            WatchlistMatch.match(
                identities.take(WATCHLIST_LIMIT), candidates,
                find = { src, identity -> attempt { src.findLocal(identity) } },
                fetch = { src, ref -> attempt { src.item(ref) } },
            )
        }
        val items = leaveWatched(profileId, found)
        watchlistAt = System.currentTimeMillis()
        watchlistCache = key to items
        return items
    }

    /**
     * Adds a film or show to Halko's watchlist (always works), with what the page needs to draw it, then sends it to
     * each connected service whose watchlist is on; one that can't be reached gets it at the next sync.
     */
    suspend fun addToWatchlist(
        identity: SyncIdentity,
        title: String? = null,
        year: Int? = null,
        poster: String? = null,
        released: String? = null,
    ) {
        val profileId = profile.value
        val links = watchlistLinks(profileId)
        val entry = tv.halko.app.data.watchlist.WatchlistEntry(
            type = identity.type,
            tmdb = identity.ids.tmdb,
            imdb = identity.ids.imdb,
            tvdb = identity.ids.tvdb,
            title = title,
            year = year,
            poster = poster,
            addedAt = System.currentTimeMillis(),
            released = released,
            checkedAt = if (released != null) System.currentTimeMillis() else 0,
        )
        local.change(profileId) { tv.halko.app.data.watchlist.WatchlistMerge.add(it, entry, links.mapTo(HashSet()) { l -> l.id }) }
        sendLater(links, profileId)
        forgetWatchlists()
    }

    /** Sends what [links] are owed without making the viewer wait for a watchlist join under way. */
    private fun sendLater(links: List<Linked>, profileId: String) {
        if (links.isEmpty()) return
        scope.launch {
            watchlistLock.withLock {
                // A service disconnected while this waited isn't sent anything.
                val still = watchlistLinks(profileId).mapTo(HashSet()) { it.id }
                links.filter { it.id in still }.forEach { attempt { deliver(it, profileId) } }
            }
            forgetWatchlists()
        }
    }

    /**
     * Takes titles a server shows watched off [profileId]'s own list when its setting is on
     * ([tv.halko.app.data.watchlist.WatchlistLeave]), and returns the server copies of those left.
     */
    private suspend fun leaveWatched(profileId: String, found: List<Pair<SyncIdentity, MediaItem>>): List<MediaItem> {
        if (found.isEmpty() || !local.readOptions(profileId).leaveWhenWatched) return found.map { it.second }
        // The titles and their watched state were read for whichever profile was active then: after a switch they may
        // be another profile's, so nothing leaves (the next read does it).
        if (profile.value != profileId) return found.map { it.second }
        val after = local.change(profileId) { tv.halko.app.data.watchlist.WatchlistLeave.sweep(it, found, System.currentTimeMillis()) }
        return found.filter { (identity, _) -> after.contains(identity.type, identity.ids) }.map { it.second }
    }

    /**
     * The viewer marked [item] watched in Halko: it leaves the active profile's own list when the setting is on and it
     * counts as watched for good (a film; a show that has ended). The services aren't told. [profileId]: the profile
     * that marked it, taken before the servers were asked, so a switch meanwhile doesn't change another profile's list.
     */
    suspend fun markedWatched(identity: SyncIdentity, item: MediaItem, profileId: String) {
        if (!local.readOptions(profileId).leaveWhenWatched) return
        val entry = local.read(profileId).find(identity.type, identity.ids) ?: return
        if (!tv.halko.app.data.watchlist.WatchlistLeave.leaves(entry, item, marked = true)) return
        local.change(profileId) { tv.halko.app.data.watchlist.WatchlistLeave.leave(it, identity, System.currentTimeMillis()) }
        forgetWatchlists()
    }

    /** Takes a title off Halko's watchlist and, now or at the next sync, off each connected service's. */
    suspend fun removeFromWatchlist(identity: SyncIdentity) {
        val profileId = profile.value
        val links = watchlistLinks(profileId)
        local.change(profileId) {
            tv.halko.app.data.watchlist.WatchlistMerge.remove(it, identity.type, identity.ids, links.mapTo(HashSet()) { l -> l.id }, System.currentTimeMillis())
        }
        sendLater(links, profileId)
        forgetWatchlists()
    }

    val isConnected: Boolean get() = settings.value.connected

    /** Whether any connected service supplies other sites' scores (only MDBList does). */
    val hasRatings: Boolean get() = settings.value.mdblistConnected

    private val ratingsCache = java.util.concurrent.ConcurrentHashMap<SyncIdentity, List<tv.halko.app.core.model.Rating>>()

    /** MDBList's scores for a film or show (Metacritic, Letterboxd, Trakt and the rest); empty when not connected. */
    suspend fun ratings(identity: SyncIdentity): List<tv.halko.app.core.model.Rating> {
        val key = settings.value.apiKey ?: return emptyList()
        ratingsCache[identity]?.let { return it }
        return service(key).ratings(identity).also { ratingsCache[identity] = it }
    }

    @Volatile private var identityCache: Triple<String, Long, List<SyncIdentity>>? = null

    /** Whether a connected watchlist has this title. */
    suspend fun watchlistContains(identity: SyncIdentity): Boolean =
        local.read(profile.value).contains(identity.type, identity.ids)

    /** Sends live "now playing" to the connected services. Fire-and-forget; failures never affect playback. */
    fun scrobble(ref: MediaRef, action: ScrobbleEvent.Action, progressPercent: Float) {
        val s = settings.value
        if (!s.connected) return
        val profileId = profile.value
        val config = configs.value.firstOrNull { it.id == ref.source } ?: return
        val source = registry[ref.source] ?: return
        scope.launch {
            val links = linked(s, profileId).filter { s.includes(config, it.id) && s.options(it.id).scrobble != false }
            if (links.isEmpty()) return@launch
            val identity = identities[ref] ?: attempt { source.syncIdentity(ref) }?.also { identities[ref] = it } ?: return@launch
            links.forEach { link -> launch { attempt { link.service.scrobble(ScrobbleEvent(action, identity, progressPercent)) } } }
        }
    }

    private suspend inline fun <T> attempt(crossinline block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private companion object {
        /** The name MDBList's account check gives an account with no user name. */
        const val MDBLIST_UNNAMED = "MDBList"
        val json = Json { ignoreUnknownKeys = true }
        val overridesSerializer = MapSerializer(String.serializer(), Boolean.serializer())
        val echoSerializer = ListSerializer(SyncEcho.serializer())
        val servicesSerializer = MapSerializer(String.serializer(), ServiceSync.serializer())
        val firstStartsSerializer = MapSerializer(String.serializer(), FirstStart.serializer())

        const val STARTUP_DELAY_MS = 30_000L
        const val CHECK_INTERVAL_MS = 15 * 60_000L
        const val SETTLE_MS = 1_000L
        const val OVERLAP_MS = 60 * 60_000L
        const val WATCHLIST_TTL_MS = 30 * 60_000L
        const val WATCHLIST_LIMIT = 40
    }
}
