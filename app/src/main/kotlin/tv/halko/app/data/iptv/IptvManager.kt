// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.iptv

import android.content.Context
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.ChannelGroup
import tv.halko.app.core.model.Programme
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.AndroidHostContext
import tv.halko.app.data.ServerNames
import tv.halko.app.data.SourceStore
import tv.halko.app.provider.ConfigField
import tv.halko.app.provider.IptvSource
import tv.halko.app.provider.ProviderFactory
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.iptv.XtreamKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Refresh state of one playlist, shown in Settings › Playlists. */
data class PlaylistStatus(
    val refreshing: Boolean = false,
    val channelCount: Int = 0,
    val programmeCount: Int = 0,
    val lastRefreshEpochMs: Long? = null,
    val error: String? = null,
    /** How many streams the account allows at once, when it says; read at each refresh. */
    val streamLimit: Int? = null,
    /** When the account ends, when its provider says and the date reads plainly; read at each refresh. */
    val expiresEpochMs: Long? = null,
    /** The account is a trial, by its provider's word. */
    val trial: Boolean = false,
    /** The provider's word for an account that isn't active ("disabled"); null while it is, or when unknown. */
    val inactive: String? = null,
)

/**
 * Owns IPTV playlists: saved configs, live [IptvSource]s, and the local channel and
 * guide database. [keepUpToDate] refreshes playlists while Halko is open.
 */
class IptvManager(
    private val context: Context,
    private val store: SourceStore,
    private val db: IptvDatabase,
    factories: List<ProviderFactory<IptvSource>>,
    private val scope: CoroutineScope,
    /** Favourites belong to the active Halko profile; playlists are shared. */
    private val profile: StateFlow<String>,
) {
    private val factories = java.util.concurrent.ConcurrentHashMap(factories.associateBy { it.kind })

    private val _factoryList = MutableStateFlow(factories)
    val factoryList: StateFlow<List<ProviderFactory<IptvSource>>> = _factoryList.asStateFlow()

    private val host = AndroidHostContext(context, ::updateValues)
    private val lock = Mutex()
    private val sources = HashMap<SourceId, IptvSource>()
    private val prefs = context.getSharedPreferences("iptv_refresh", Context.MODE_PRIVATE)

    var refreshIntervalMs: Long = 12 * 60 * 60 * 1000L

    private val _playlists = MutableStateFlow<List<SourceConfig>>(emptyList())
    val playlists: StateFlow<List<SourceConfig>> = _playlists.asStateFlow()

    /** Completes once the saved playlists are loaded at start-up. */
    private val loaded = kotlinx.coroutines.CompletableDeferred<Unit>()
    private val _hasLoaded = MutableStateFlow(false)

    /**
     * Whether Live TV has anything to show: at least one playlist. True until the saved playlists have loaded, so the
     * menu doesn't drop Live TV for a moment at start-up.
     */
    val hasPlaylists: StateFlow<Boolean> = kotlinx.coroutines.flow.combine(_playlists, _hasLoaded) { list, done -> !done || list.isNotEmpty() }
        .stateIn(scope, kotlinx.coroutines.flow.SharingStarted.Eagerly, true)
    private val _status = MutableStateFlow<Map<SourceId, PlaylistStatus>>(emptyMap())
    val status: StateFlow<Map<SourceId, PlaylistStatus>> = _status.asStateFlow()

    /** Bumped whenever channels or guide data change, so screens can reload. */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val _dueReminder = MutableStateFlow<Reminder?>(null)
    /** A reminded programme that's starting now; the UI offers to switch to it. */
    val dueReminder: StateFlow<Reminder?> = _dueReminder.asStateFlow()
    /** Whose [dueReminder] it is: the profile may change before it is answered. */
    @Volatile private var dueProfile: String? = null
    /** Reminders already offered, with their profile: two profiles may set the same one. */
    private val firedReminders = HashSet<Pair<String, Reminder>>()

    /** In-app reminders: checked every 20 s while Halko is open. */
    private fun watchReminders() {
        scope.launch {
            while (true) {
                val now = System.currentTimeMillis()
                val who = profile.value
                val all = withContext(Dispatchers.IO) { db.reminders(who) }
                // Programmes that already ended are no longer useful.
                all.filter { it.endEpochMs < now }.forEach {
                    withContext(Dispatchers.IO) { db.removeReminder(who, it.playlist, it.channelId, it.startEpochMs) }
                }
                if (all.any { it.endEpochMs < now }) _revision.update { it + 1 }
                firedReminders.removeAll { it.second.endEpochMs < now }
                val due = all.firstOrNull {
                    it.startEpochMs <= now + REMINDER_LEAD_MS && it.endEpochMs > now && (who to it) !in firedReminders
                }
                // Switched profile while reading: the next turn reads the new one's.
                if (due != null && _dueReminder.value == null && profile.value == who) {
                    firedReminders += who to due
                    dueProfile = who
                    _dueReminder.value = due
                }
                kotlinx.coroutines.delay(REMINDER_CHECK_MS)
            }
        }
    }

    /** Closes the reminder prompt; the reminder is removed either way, from the profile it was offered to. */
    fun resolveReminder(reminder: Reminder) {
        val who = dueProfile ?: profile.value
        _dueReminder.value = null
        scope.launch(Dispatchers.IO) {
            db.removeReminder(who, reminder.playlist, reminder.channelId, reminder.startEpochMs)
            _revision.update { it + 1 }
        }
    }

    fun start() {
        watchReminders()
        scope.launch {
            val saved = lock.withLock {
                store.load().let { loaded ->
                    // Playlists saved under their address before are renamed once.
                    ServerNames.named(loaded).also { if (it != loaded) store.save(it) }
                }.also { configs ->
                    _playlists.value = configs
                    configs.forEach(::activate)
                }
            }
            _hasLoaded.value = true
            loaded.complete(Unit)
            val last = saved.associate { it.id to prefs.getLong(it.id.value, 0L) }
            // Under what's already there: a refresh asked for meanwhile keeps its status.
            _status.update { now ->
                now + last.mapValues { (id, t) ->
                    val status = now[id] ?: PlaylistStatus()
                    status.copy(
                        lastRefreshEpochMs = status.lastRefreshEpochMs ?: t.takeIf { it > 0 },
                        streamLimit = status.streamLimit ?: prefs.getInt(limitKey(id), 0).takeIf { it > 0 },
                        expiresEpochMs = status.expiresEpochMs ?: prefs.getLong(endKey(id), 0L).takeIf { it > 0 },
                        trial = status.trial || prefs.getBoolean(trialKey(id), false),
                        inactive = status.inactive ?: prefs.getString(inactiveKey(id), null),
                    )
                }
            }
            // One that has never loaded has nothing to show, so it doesn't wait for [keepUpToDate].
            last.filterValues { it == 0L }.keys.forEach { refresh(it) }
        }
    }

    /** Where a playlist's stream limit is kept between starts, beside its last refresh time. */
    private fun limitKey(id: SourceId) = "${id.value}:streams"
    private fun endKey(id: SourceId) = "${id.value}:ends"
    private fun trialKey(id: SourceId) = "${id.value}:trial"
    private fun inactiveKey(id: SourceId) = "${id.value}:inactive"

    private fun forgetAccount(id: SourceId) =
        prefs.edit().remove(limitKey(id)).remove(endKey(id)).remove(trialKey(id)).remove(inactiveKey(id)).apply()

    /** When each playlist's refresh last began, in this process: a failed one isn't tried again straight away. */
    private val attempted = java.util.concurrent.ConcurrentHashMap<SourceId, Long>()

    /** How many times running each playlist has failed. */
    private val failures = java.util.concurrent.ConcurrentHashMap<SourceId, Int>()

    /** When Halko was opened, whether that has been acted on, and when it left the screen (0: it hasn't). */
    private var openedAtMs = 0L
    private var refreshedOpened = false
    private var leftAtMs = 0L

    /**
     * Keeps playlists up to date while Halko is on screen; runs until cancelled, when it leaves the screen. A minute
     * after Halko opens, so starting up has the device to itself, it refreshes every playlist if [onOpen] says so,
     * and from then on those that are due. Coming back after [AWAY_MS] counts as opening; TVs rarely close an app.
     * The minute counts off screen too, but the refresh waits for the screen: Android can cut off an app behind it.
     */
    suspend fun keepUpToDate(onOpen: suspend () -> Boolean) {
        val now = System.currentTimeMillis()
        if (openedAtMs == 0L || (leftAtMs != 0L && now - leftAtMs > AWAY_MS)) {
            openedAtMs = now
            refreshedOpened = false
        }
        try {
            kotlinx.coroutines.delay(openedAtMs + SETTLE_MS - now)
            loaded.await()
            if (!refreshedOpened) {
                refreshedOpened = true
                if (onOpen()) scope.launch { refreshOpened() }.join()
            }
            while (true) {
                startDue().join()
                kotlinx.coroutines.delay(DUE_CHECK_MS)
            }
        } finally {
            leftAtMs = System.currentTimeMillis()
        }
    }

    private suspend fun refreshOpened() {
        _playlists.value.map { it.id }.forEach { id ->
            // One just added, or never loaded before, has been refreshed already.
            if ((attempted[id] ?: 0L) < openedAtMs) refresh(id)
        }
    }

    /** [refreshDue], carrying on if the caller is stopped. */
    private fun startDue(): Job = scope.launch { refreshDue() }

    /**
     * Refreshes every playlist that is due, ending when they and any refresh already running have. [background]: for
     * the background job, which runs at times of Android's choosing.
     */
    suspend fun refreshDue(background: Boolean = false) {
        loaded.await()
        _playlists.value.forEach { config ->
            val id = config.id
            val now = System.currentTimeMillis()
            if (isDue(now, prefs.getLong(id.value, 0L), attempted[id] ?: 0L, refreshIntervalMs, background, failures[id] ?: 0)) refresh(id)
            _status.first { it[id]?.refreshing != true }
        }
    }

    fun factory(kind: String): ProviderFactory<IptvSource>? = factories[kind]
    fun configFields(kind: String): List<ConfigField> = factories[kind]?.configFields.orEmpty()
    fun source(id: SourceId): IptvSource? = synchronized(sources) { sources[id] }

    /** Validates [input] with the provider, saves the playlist and downloads it. */
    suspend fun add(kind: String, input: Map<String, String>): List<SourceConfig> {
        val factory = factories[kind] ?: error("Unknown playlist type $kind")
        val configured = factory.configure(input, host)
        val configs = lock.withLock {
            val configs = distinctFrom(_playlists.value, configured)
            // Numbered after the playlists already there, so adding one never renames another.
            val merged = ServerNames.named(_playlists.value.map { old -> configs.firstOrNull { it.id == old.id } ?: old } +
                configs.filter { c -> _playlists.value.none { it.id == c.id } })
            store.save(merged)
            _playlists.value = merged
            configs.forEach(::activate)
            configs
        }
        configs.forEach { scope.launch { refresh(it.id) } }
        return configs
    }

    /** Names a playlist in Halko; blank goes back to its saved name. */
    suspend fun rename(id: SourceId, name: String) {
        val key = tv.halko.app.provider.SourceKeys.CUSTOM_NAME
        val clean = name.trim().take(MAX_NAME)
        lock.withLock {
            val updated = ServerNames.named(_playlists.value.map { c ->
                if (c.id != id) c else c.copy(values = if (clean.isEmpty()) c.values - key else c.values + (key to clean))
            })
            store.save(updated)
            _playlists.value = updated
        }
        _revision.update { it + 1 }
    }

    suspend fun remove(id: SourceId) {
        lock.withLock {
            val remaining = _playlists.value.filterNot { it.id == id }
            store.save(remaining)
            _playlists.value = remaining
            synchronized(sources) { sources.remove(id) }
        }
        withContext(Dispatchers.IO) { db.removePlaylist(id) }
        prefs.edit().remove(id.value).apply()
        forgetAccount(id)
        _status.update { it - id }
        _revision.update { it + 1 }
    }

    /** Re-downloads channels, then the guide. Safe to call repeatedly; concurrent calls for one playlist are skipped. */
    suspend fun refresh(id: SourceId) {
        val source = source(id) ?: return
        if (!startRefresh(id)) return
        run(id, source)
    }

    /**
     * One refresh of [source], with the status already saying so. If the playlist is saved again with other details
     * meanwhile, it goes straight on with those, still refreshing, so whoever waits for it waits for the new details.
     */
    private suspend fun run(id: SourceId, source: IptvSource) {
        attempted[id] = System.currentTimeMillis()
        try {
            val catalog = source.load()
            // An empty answer (a provider's bad moment) never wipes the channels the playlist had.
            if (catalog.channels.isEmpty()) throw java.io.IOException("The playlist came back with no channels; the last ones are kept.")
            if (whileListed(id, source) { db.replaceCatalog(id, catalog) } == null) return handOver(id)
            setStatus(id) { it.copy(channelCount = catalog.channels.size) }
            _revision.update { it + 1 }
            // A panel that can't be asked, or refuses the sign-in, keeps what was last read; one that answers for the account
            // without a limit or an end has none now.
            tv.halko.app.provider.runCatchingCancellable { source.account() }.getOrNull()?.let { account ->
                // Removed or replaced meanwhile: nothing of it is kept.
                if (source(id) !== source) return@let
                val limit = account.streams?.max
                val ends = account.expiresEpochMs
                setStatus(id) { it.copy(streamLimit = limit, expiresEpochMs = ends, trial = account.trial, inactive = account.inactive) }
                prefs.edit().apply {
                    if (limit != null) putInt(limitKey(id), limit) else remove(limitKey(id))
                    if (ends != null) putLong(endKey(id), ends) else remove(endKey(id))
                    if (account.trial) putBoolean(trialKey(id), true) else remove(trialKey(id))
                    if (account.inactive != null) putString(inactiveKey(id), account.inactive) else remove(inactiveKey(id))
                }.apply()
                // Removed while these were written: take them away again.
                if (source(id) == null) forgetAccount(id)
            }

            val programmes = importGuide(id, source) ?: return handOver(id)
            val now = System.currentTimeMillis()
            withContext(Dispatchers.IO) { db.pruneGuide(now - MAX_ARCHIVE_MS) }
            prefs.edit().putLong(id.value, now).apply()
            failures.remove(id)
            setStatus(id) { it.copy(refreshing = false, programmeCount = programmes, lastRefreshEpochMs = now) }
            _revision.update { it + 1 }
        } catch (e: CancellationException) {
            setStatus(id) { it.copy(refreshing = false) }
            throw e
        } catch (e: Exception) {
            // The old details failed (a password since corrected, say): the new ones decide.
            source(id)?.takeIf { it !== source }?.let { return run(id, it) }
            failures[id] = (failures[id] ?: 0) + 1
            // Only Halko's own failures have words fit to show; anything else may quote what the provider sent.
            setStatus(id) { it.copy(refreshing = false, error = (e as? java.io.IOException)?.message ?: "Refresh failed") }
        }
    }

    /**
     * Downloads the guide into a staging area and swaps it in at the end ([GuideImport]), so nothing holds the database
     * while the download runs. If the download fails or is cancelled, the previous guide stays. Null if the playlist
     * was removed meanwhile.
     */
    private suspend fun importGuide(id: SourceId, source: IptvSource): Int? = withContext(Dispatchers.IO) {
        db.startGuide(id).use { guide ->
            source.loadEpg({ ensureActive(); guide.add(it) }, guide::guideEnd, guide::name)
            // A guide that came back empty (a provider's bad moment) never replaces one with programmes in it.
            if (guide.wouldEmpty()) throw java.io.IOException("The guide came back empty; the last one is kept.")
            whileListed(id, source) { guide.publish() }
        }
    }

    /**
     * Runs [write] unless playlist [id] has been removed, or saved again with other details, since [source] was made
     * from it (null then). It holds [lock], so neither can come between the check and the write; a removal after it
     * deletes what was written.
     */
    private suspend fun <T> whileListed(id: SourceId, source: IptvSource, write: () -> T): T? = lock.withLock {
        if (_playlists.value.none { it.id == id } || source(id) !== source) null else withContext(Dispatchers.IO) { write() }
    }

    /**
     * A refresh whose playlist was removed while it ran ends without a trace. One saved again meanwhile goes on with its
     * new details: the refresh asked for then was skipped, as this one was running.
     */
    private suspend fun handOver(id: SourceId) {
        val next = source(id) ?: return _status.update { it - id }
        run(id, next)
    }

    /**
     * Refreshes playlist [id] and ends when its refresh does, even one already running. The work carries on if the
     * screen that asked goes away.
     */
    fun startRefreshing(id: SourceId): Job = scope.launch {
        refresh(id)
        _status.first { it[id]?.refreshing != true }
    }

    fun refreshAll() {
        _playlists.value.forEach { scope.launch { refresh(it.id) } }
    }

    // Queries (blocking; call from Dispatchers.IO)

    fun groups() = db.groups()

    fun searchChannels(query: String) = db.searchChannels(query)
    fun searchProgrammes(query: String) = db.searchProgrammes(query, System.currentTimeMillis())

    /** All groups with the user's order and visibility. */
    fun groupEntries() = db.groupEntries()

    /** Visible groups in the user's order, for the Live TV sidebar. */
    fun visibleGroups() = db.groupEntries().filterNot { it.hidden }.map { it.group }

    /** Channels in visible groups only ("All channels"). */
    fun visibleChannels(): List<Channel> {
        val hidden = db.groupEntries().filter { it.hidden }.map { it.group.playlist to it.group.id }.toSet()
        return db.channels().filterNot { (it.playlist to it.groupId) in hidden }
    }

    fun setGroupHidden(playlist: SourceId, groupId: String, hidden: Boolean) {
        db.setGroupHidden(playlist, groupId, hidden)
        _revision.update { it + 1 }
    }

    fun moveGroup(playlist: SourceId, groupId: String, delta: Int) {
        db.moveGroup(playlist, groupId, delta)
        _revision.update { it + 1 }
    }

    /** Puts each playlist's groups in the order they have in [groups]. */
    fun orderGroups(groups: List<ChannelGroup>) {
        groups.groupBy { it.playlist }.forEach { (playlist, its) -> db.orderGroups(playlist, its.map { it.id }) }
        _revision.update { it + 1 }
    }

    // Channel manager: hide, rename and renumber; every change bumps the revision so lists and the guide reload.

    fun channelsForManager(playlist: SourceId, groupId: String) = db.managerChannels(playlist, groupId)
    fun allChannelsForManager() = db.managerChannels()
    fun channelPref(playlist: SourceId, id: String) = db.channelPref(playlist, id)
    fun hiddenChannelCount(playlist: SourceId, groupId: String) = db.hiddenChannelCount(playlist, groupId)

    fun setChannelHidden(playlist: SourceId, id: String, hidden: Boolean) = changed { db.setChannelHidden(playlist, id, hidden) }
    fun setChannelName(playlist: SourceId, id: String, name: String?) = changed { db.setChannelName(playlist, id, name) }
    fun setChannelNumber(playlist: SourceId, id: String, number: Int?) = changed { db.setChannelNumber(playlist, id, number) }
    fun resetChannel(playlist: SourceId, id: String) = changed { db.resetChannel(playlist, id) }

    private inline fun changed(block: () -> Unit) {
        block()
        _revision.update { it + 1 }
    }

    /** Last 10 channels played, most recent first (per profile); hidden ones are left out, as in every group. */
    fun recentChannels(): List<Channel> = recentKeys().mapNotNull { (playlist, id) -> db.channel(playlist, id, includeHidden = false) }

    private fun recentKeys(): List<Pair<SourceId, String>> =
        context.getSharedPreferences("recent_channels", Context.MODE_PRIVATE)
            .getString(profile.value, null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
            .map { SourceId(it.substringBefore('\t')) to it.substringAfter('\t') }

    /**
     * The channel watched last and the group it was played in (for channel up / down), or null. Null too when that
     * channel has since been hidden, so Live TV doesn't start a channel the viewer put away.
     */
    fun lastChannel(): Pair<Channel, String?>? {
        val channel = recentKeys().firstNotNullOfOrNull { (playlist, id) -> db.channel(playlist, id) } ?: return null
        if (db.channel(channel.playlist, channel.id, includeHidden = false) == null) return null
        val group = context.getSharedPreferences("recent_channels", Context.MODE_PRIVATE).getString("group:${profile.value}", null)
        return channel to group?.takeIf { it.isNotBlank() }
    }

    /** Deletes a removed profile's favourite channels, reminders and recent channels. Playlists are shared and stay. */
    suspend fun removeProfile(profileId: String) = withContext(Dispatchers.IO) {
        db.removeProfile(profileId)
        context.getSharedPreferences("recent_channels", Context.MODE_PRIVATE).edit()
            .remove(profileId).remove("group:$profileId").apply()
    }

    /** Forgets every recent channel (and the last channel's group) for this profile. */
    fun clearRecent() {
        context.getSharedPreferences("recent_channels", Context.MODE_PRIVATE).edit()
            .remove(profile.value).remove("group:${profile.value}").apply()
        _revision.update { it + 1 }
    }

    fun recordRecent(channel: Channel, groupKey: String? = null) {
        val prefs = context.getSharedPreferences("recent_channels", Context.MODE_PRIVATE)
        val key = "${channel.playlist.value}\t${channel.id}"
        val list = (listOf(key) + prefs.getString(profile.value, null)?.split('\n').orEmpty().filter { it.isNotBlank() && it != key })
            .take(RECENT_LIMIT)
        prefs.edit().putString(profile.value, list.joinToString("\n")).putString("group:${profile.value}", groupKey.orEmpty()).apply()
        _revision.update { it + 1 }
    }

    fun reminders() = db.reminders(profile.value)

    fun toggleReminder(channel: Channel, programme: Programme): Boolean {
        val exists = reminders().any { it.playlist == channel.playlist && it.channelId == channel.id && it.startEpochMs == programme.startEpochMs }
        if (exists) db.removeReminder(profile.value, channel, programme.startEpochMs) else db.addReminder(profile.value, channel, programme)
        _revision.update { it + 1 }
        return !exists
    }

    fun removeReminder(reminder: Reminder) {
        db.removeReminder(profile.value, reminder.playlist, reminder.channelId, reminder.startEpochMs)
        _revision.update { it + 1 }
    }
    fun channels(playlist: SourceId? = null, groupId: String? = null) = db.channels(playlist, groupId)
    fun favourites() = db.favourites(profile.value)
    fun channel(playlist: SourceId, id: String) = db.channel(playlist, id)
    fun isFavourite(channel: Channel) = db.isFavourite(profile.value, channel)

    /** Screens reload when the profile changes (different favourites). */
    fun profileChanged() {
        _revision.update { it + 1 }
    }

    fun setFavourite(channel: Channel, favourite: Boolean) {
        db.setFavourite(profile.value, channel, favourite)
        _revision.update { it + 1 }
    }

    /** Guide rows for [channels] between [fromMs] and [toMs], keyed by channel. */
    fun guide(channels: List<Channel>, fromMs: Long, toMs: Long): Map<Channel, List<Programme>> {
        val result = HashMap<Channel, List<Programme>>()
        channels.groupBy { it.playlist }.forEach { (playlist, list) ->
            val byEpg = db.programmes(playlist, list.mapNotNull { it.epgId }.distinct(), fromMs, toMs)
            list.forEach { ch -> result[ch] = ch.epgId?.let { byEpg[it] }.orEmpty() }
        }
        return result
    }

    /** Marks [id] as refreshing; false if a refresh is already running. One step, so two callers can't both start one. */
    private fun startRefresh(id: SourceId): Boolean {
        var started = false
        _status.update { all ->
            val current = all[id] ?: PlaylistStatus()
            started = !current.refreshing
            if (started) all + (id to current.copy(refreshing = true, error = null)) else all
        }
        return started
    }

    private fun setStatus(id: SourceId, change: (PlaylistStatus) -> PlaylistStatus) {
        _status.update { it + (id to change(it[id] ?: PlaylistStatus())) }
    }

    private suspend fun updateValues(id: SourceId, values: Map<String, String>) = lock.withLock {
        val updated = _playlists.value.map { if (it.id == id) it.copy(values = it.values + values) else it }
        store.save(updated)
        _playlists.value = updated
    }

    private fun activate(config: SourceConfig) {
        val factory = factories[config.factoryKind] ?: return
        synchronized(sources) { sources[config.id] = factory.create(config, host) }
    }

    private companion object {
        /** Keep a week of past guide data for catch-up. */
        const val MAX_ARCHIVE_MS = 7 * 24 * 60 * 60 * 1000L
        const val MAX_NAME = 40
        /** How long Halko has been open before its playlists update. */
        const val SETTLE_MS = 60_000L
        /** Back after this long, Halko counts as opened again. */
        const val AWAY_MS = 30 * 60_000L
        /** How often playlists are checked for being due. */
        const val DUE_CHECK_MS = 15 * 60_000L
        const val REMINDER_CHECK_MS = 20_000L
        const val RECENT_LIMIT = 10
        const val REMINDER_LEAD_MS = 60_000L
    }
}

/**
 * [added] with new ids where one would take the place of a different saved playlist: two Xtream accounts with the same
 * user name on one host but another port or address. Saving the same playlist again keeps its id.
 */
internal fun distinctFrom(saved: List<SourceConfig>, added: List<SourceConfig>): List<SourceConfig> {
    val byId = saved.associateBy { it.id }
    return added.map { config ->
        val server = config.values[XtreamKeys.SERVER] ?: return@map config
        val base = config.id.value
        fun sameAccount(c: SourceConfig) = c.factoryKind == config.factoryKind && c.values[XtreamKeys.SERVER] == server
        // Saved before, under the plain id or one made here: it keeps that id.
        saved.firstOrNull { (it.id.value == base || it.id.value.startsWith("$base@")) && sameAccount(it) }
            ?.let { return@map config.copy(id = it.id) }
        if (byId[config.id] == null) return@map config
        val id = generateSequence(0) { it + 1 }
            .map { n -> SourceId("$base@" + shortHash(if (n == 0) server else "$server#$n")) }
            .first { byId[it] == null }
        config.copy(id = id)
    }
}

private fun shortHash(text: String) =
    java.security.MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).take(4).joinToString("") { "%02x".format(it) }

/** How long a playlist that failed once is left alone, unless it updates more often than that anyway. */
internal const val RETRY_MS = 60 * 60_000L

/**
 * Whether a playlist last updated at [last], and last tried at [tried], is due an update at [now]. The [background]
 * job may come early in its turn, so up to a third of the interval (an hour at most) early still counts: waiting
 * for its next turn would be later still. After each of several [failures] running the wait doubles: a playlist whose
 * guide never loads would otherwise be downloaded again every hour.
 */
internal fun isDue(now: Long, last: Long, tried: Long, intervalMs: Long, background: Boolean, failures: Int = 0): Boolean {
    val early = if (background) minOf(intervalMs / 3, 60 * 60_000L) else 0L
    return now - last > intervalMs - early && now - tried > minOf(intervalMs - early, RETRY_MS shl (failures - 1).coerceIn(0, 7))
}
