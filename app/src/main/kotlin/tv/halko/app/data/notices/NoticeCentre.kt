// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.notices

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import tv.halko.app.data.ProfileManager
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.runCatchingCancellable

/**
 * Each profile's notifications, read from its servers' own inboxes ([MediaSource.notices]) and kept on the device, one
 * value per profile. A read here is sent back to the server; a read on the server (its web page, another device) shows
 * here at the next check.
 */
class NoticeCentre(
    private val dataStore: DataStore<Preferences>,
    private val profile: StateFlow<String>,
    /** The active profile's servers. */
    private val sources: () -> List<MediaSource>,
    /** The ids of a profile's saved servers; null when they can't be read just now. */
    private val savedServers: suspend (profileId: String) -> Set<String>?,
    private val scope: CoroutineScope,
    /** How to read a profile's requests on each Seerr it is signed in to; null, or none, leaves Seerr out. */
    private val seerr: (suspend (profileId: String) -> List<SeerrReader>)? = null,
    /** A Seerr refused the profile's sign-in ([SeerrReader.signIn]) while its requests were read. */
    private val seerrRefused: suspend (profileId: String, seerrId: String, signIn: String) -> Unit = { _, _, _ -> },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private fun key(profileId: String) = stringPreferencesKey(KEY + ProfileManager.scope(profileId))

    /** The active profile's notifications, as they change. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val data: Flow<NoticeData> =
        profile.flatMapLatest { id -> dataStore.data.map { it[key(id)] }.distinctUntilChanged().map(::decode) }

    private suspend fun read(profileId: String): NoticeData = decode(dataStore.data.first()[key(profileId)])

    // Only touched inside DataStore edits, so a late check can't undo a removal.
    private val forgotten = mutableSetOf<String>()

    private suspend fun change(profileId: String, change: (NoticeData) -> NoticeData): NoticeData {
        val k = key(profileId)
        var result = NoticeData()
        dataStore.edit { p ->
            if (profileId in forgotten) return@edit
            result = change(decode(p[k]))
            p[k] = json.encodeToString(NoticeData.serializer(), result)
        }
        return result
    }

    private val checking = Mutex()

    /** Sends reads that are waiting, then reads each server's newest notices. A server that doesn't answer keeps its own. */
    suspend fun check() = checking.withLock {
        val profileId = profile.value
        val servers = sources()
        if (profile.value != profileId) return@withLock
        sendReads(profileId, servers)
        val fetched = coroutineScope {
            servers.map { s ->
                // A server that answers without an inbox (turned off) has none: what was kept from it goes. One that
                // doesn't answer keeps what it had.
                async { runCatchingCancellable { s.notices(NoticeMerge.MAX_ITEMS) ?: emptyList() }.getOrNull()?.let { s.id.value to it } }
            }.awaitAll().filterNotNull()
        }
        val fromSeerr = seerr?.let { readers -> checkSeerr(profileId, readers) }.orEmpty()
        val saved = savedServers(profileId)
        val now = clock()
        change(profileId) { d ->
            val merged = fetched.fold(d) { acc, (origin, list) -> NoticeMerge.merge(acc, origin, list, now) }
            val kept = saved?.let { NoticeMerge.keepOrigins(merged, it) } ?: merged
            val told = fromSeerr.fold(kept) { acc, (watch, notices) ->
                val watches = acc.seerrWatches.filter { it.server != watch.server } + watch
                // The one watch of before is carried into the list the first time its Seerr is read.
                val old = acc.seerr?.takeIf { it.server != watch.server && watches.none { w -> w.server == it.server } }
                NoticeMerge.add(acc.copy(seerr = null, seerrWatches = watches + listOfNotNull(old)), NoticeMerge.SEERR, notices, now)
            }
            NoticeMerge.spreadReads(NoticeMerge.ageOut(told, now))
        }
    }

    /** What the profile's requests on each Seerr tell since the last check; a Seerr that can't be read now is left out. */
    private suspend fun checkSeerr(profileId: String, open: suspend (String) -> List<SeerrReader>): List<Pair<SeerrWatch, List<tv.halko.app.core.model.Notice>>> {
        val readers = runCatchingCancellable { open(profileId) }.getOrNull().orEmpty()
        if (readers.isEmpty()) return emptyList()
        val data = read(profileId)
        return readers.mapNotNull { reader ->
            runCatchingCancellable { SeerrNotices.check(data.seerrWatch(reader.server), reader, clock()) }
                .onFailure { if (it is tv.halko.app.discover.SeerrSignedOut) runCatchingCancellable { seerrRefused(profileId, reader.seerrId, reader.signIn) } }
                .getOrNull()
        }
    }

    /** Marks these read, here at once and on their servers as soon as they answer. */
    fun markRead(items: Collection<StoredNotice>) {
        if (items.none { !it.notice.read }) return
        val profileId = profile.value
        scope.launch {
            change(profileId) { NoticeMerge.markRead(it, items.map { i -> i.key }.toSet()) }
            if (profile.value == profileId) sendReads(profileId, sources())
        }
    }

    /** Takes these out of Halko (and marks them read on their servers). */
    fun remove(items: Collection<StoredNotice>) {
        val profileId = profile.value
        scope.launch {
            change(profileId) { d -> items.fold(d) { acc, i -> NoticeMerge.remove(acc, i.key) } }
            if (profile.value == profileId) sendReads(profileId, sources())
        }
    }

    /** The list was opened: nothing that came before now is new any more. Returns when it was last opened before this. */
    suspend fun opened(): Long {
        var before = 0L
        val now = clock()
        change(profile.value) { before = it.openedAt; it.copy(openedAt = now) }
        return before
    }

    /** Deletes a removed profile's notifications. */
    suspend fun forget(profileId: String) {
        dataStore.edit {
            forgotten += profileId
            it.remove(key(profileId))
        }
    }

    /** Deletes notifications of profiles not in [profileIds] (a removal whose clear-up failed). */
    suspend fun keepOnly(profileIds: () -> Set<String>) {
        dataStore.edit { p ->
            ProfileManager.strayKeys(p, listOf(KEY), profileIds()).forEach { name ->
                forgotten += name.removePrefix("$KEY@")
                p.remove(stringPreferencesKey(name))
            }
        }
    }

    private suspend fun sendReads(profileId: String, servers: List<MediaSource>) {
        for ((origin, ids) in read(profileId).unsent) {
            val server = servers.firstOrNull { it.id.value == origin } ?: continue
            runCatchingCancellable { server.markNoticesRead(ids.toList()) }
                .onSuccess { change(profileId) { NoticeMerge.sent(it, origin, ids) } }
        }
    }

    companion object {
        private const val KEY = "notices"
        private val json = Json { ignoreUnknownKeys = true }

        /** Unreadable or missing reads as empty, so a damaged list never stops the app. */
        fun decode(raw: String?): NoticeData =
            raw?.let { runCatching { json.decodeFromString(NoticeData.serializer(), it) }.getOrNull() } ?: NoticeData()
    }
}
