// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import tv.halko.app.provider.SourceConfig

/**
 * Persists configured sources, encrypted with a Keystore key ([CryptoBox]) because
 * they hold server tokens and passwords. Plain JSON from older builds is read and
 * re-encrypted on the next save.
 */
class SourceStore(private val dataStore: DataStore<Preferences>, keyName: String = "sources") {
    private val key = stringPreferencesKey(keyName)
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(SourceConfig.serializer())

    suspend fun load(): List<SourceConfig> {
        val raw = dataStore.data.first()[key] ?: return emptyList()
        return runCatching { json.decodeFromString(serializer, CryptoBox.decrypt(raw)) }.getOrDefault(emptyList())
    }

    companion object {
        /** The servers saved under the profile storage suffix [scope], read from preferences already in hand. */
        fun serverIds(prefs: Preferences, scope: String): Set<String> {
            val raw = prefs[stringPreferencesKey("sources$scope")] ?: return emptySet()
            val json = Json { ignoreUnknownKeys = true }
            return runCatching { json.decodeFromString(ListSerializer(SourceConfig.serializer()), CryptoBox.decrypt(raw)) }
                .getOrDefault(emptyList()).mapTo(HashSet()) { it.id.value }
        }
    }

    suspend fun save(configs: List<SourceConfig>) {
        val sealed = CryptoBox.encrypt(json.encodeToString(serializer, configs))
        dataStore.edit { it[key] = sealed }
    }

    /** Deletes every saved server (a removed profile's). */
    suspend fun clear() {
        dataStore.edit { it.remove(key) }
    }
}
