// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.watchlist

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import tv.halko.app.data.ProfileManager

/**
 * Each Halko profile's own watchlist, kept on the device so adding a title always works, with or without a sync
 * service. [WatchlistMerge] holds the rules; this reads and writes them, one write per change.
 */
class Watchlist(private val dataStore: DataStore<Preferences>, private val profile: StateFlow<String>) {
    private fun key(profileId: String = profile.value) = stringPreferencesKey(KEY + ProfileManager.scope(profileId))

    /** The active profile's list, as it changes. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val data: Flow<WatchlistData> = profile.flatMapLatest { id -> dataStore.data.map { decode(it[key(id)]) } }

    suspend fun read(): WatchlistData = decode(dataStore.data.first()[key()])

    /** Applies [change] to the active profile's list in one write, and returns the result. */
    suspend fun change(change: (WatchlistData) -> WatchlistData): WatchlistData {
        val k = key()
        var result = WatchlistData()
        dataStore.edit { p ->
            result = change(decode(p[k]))
            p[k] = encode(result)
        }
        return result
    }

    /** Deletes a removed profile's list. */
    suspend fun forget(profileId: String) {
        dataStore.edit { it.remove(key(profileId)) }
    }

    companion object {
        private const val KEY = "watchlist"
        private val json = Json { ignoreUnknownKeys = true }

        /** Unreadable or missing reads as empty, so a damaged list never stops the app. */
        fun decode(raw: String?): WatchlistData =
            raw?.let { runCatching { json.decodeFromString(WatchlistData.serializer(), it) }.getOrNull() } ?: WatchlistData()

        fun encode(data: WatchlistData): String = json.encodeToString(WatchlistData.serializer(), data)
    }
}
