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

/** A profile's watchlist settings. */
@kotlinx.serialization.Serializable
data class WatchlistOptions(
    /** Watched titles leave Halko's own list ([WatchlistLeave]). */
    val leaveWhenWatched: Boolean = true,
    /** On a phone: a system notification when a title comes out ([WatchlistOut]) or reaches a server ([WatchlistArrived]). */
    val notifyOnPhone: Boolean = false,
)

/**
 * Each Halko profile's own watchlist, kept on the device so adding a title always works, with or without a sync
 * service. [WatchlistMerge] holds the rules; this reads and writes them, one write per change.
 */
class Watchlist(private val dataStore: DataStore<Preferences>, private val profile: StateFlow<String>) {
    private fun key(profileId: String = profile.value) = stringPreferencesKey(KEY + ProfileManager.scope(profileId))
    private fun optionsKey(profileId: String) = stringPreferencesKey(OPTIONS_KEY + ProfileManager.scope(profileId))

    /** The active profile's id, for work that must keep to one profile across a wait. */
    val profileId: String get() = profile.value

    /** The active profile's list, as it changes. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val data: Flow<WatchlistData> = profile.flatMapLatest { id -> dataStore.data.map { decode(it[key(id)]) } }

    /** [profileId]'s list; the active profile's unless given. */
    suspend fun read(profileId: String = profile.value): WatchlistData = decode(dataStore.data.first()[key(profileId)])

    /**
     * Applies [change] to [profileId]'s list (the active profile's unless given) in one write, and returns the result.
     * Work that spans a network call names its profile, so a switch meanwhile can't send it to another profile's list.
     */
    suspend fun change(profileId: String = profile.value, change: (WatchlistData) -> WatchlistData): WatchlistData {
        val k = key(profileId)
        var result = WatchlistData()
        dataStore.edit { p ->
            result = change(decode(p[k]))
            p[k] = encode(result)
        }
        return result
    }

    /** The active profile's watchlist settings, as they change. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val options: Flow<WatchlistOptions> = profile.flatMapLatest { id -> dataStore.data.map { decodeOptions(it[optionsKey(id)]) } }

    /** [profileId]'s watchlist settings; the active profile's unless given. */
    suspend fun readOptions(profileId: String = profile.value): WatchlistOptions = decodeOptions(dataStore.data.first()[optionsKey(profileId)])

    /** Changes [profileId]'s watchlist settings (the active profile's unless given). */
    suspend fun changeOptions(profileId: String = profile.value, change: (WatchlistOptions) -> WatchlistOptions) {
        val k = optionsKey(profileId)
        dataStore.edit { p -> p[k] = json.encodeToString(WatchlistOptions.serializer(), change(decodeOptions(p[k]))) }
    }

    /** Deletes a removed profile's list and settings. */
    suspend fun forget(profileId: String) {
        dataStore.edit {
            it.remove(key(profileId))
            it.remove(optionsKey(profileId))
        }
    }

    companion object {
        private const val KEY = "watchlist"
        private const val OPTIONS_KEY = "watchlist_options"
        private val json = Json { ignoreUnknownKeys = true }

        /** Unreadable or missing reads as empty, so a damaged list never stops the app. */
        fun decode(raw: String?): WatchlistData =
            raw?.let { runCatching { json.decodeFromString(WatchlistData.serializer(), it) }.getOrNull() } ?: WatchlistData()

        fun encode(data: WatchlistData): String = json.encodeToString(WatchlistData.serializer(), data)

        private fun decodeOptions(raw: String?): WatchlistOptions =
            raw?.let { runCatching { json.decodeFromString(WatchlistOptions.serializer(), it) }.getOrNull() } ?: WatchlistOptions()
    }
}
