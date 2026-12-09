// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sections

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import tv.halko.app.core.model.Library
import tv.halko.app.data.ProfileManager

/**
 * Each profile's side menu choices: where each library goes, how each section shows, and which libraries the
 * viewer has already reviewed. Profiles have their own servers, so these follow the profile.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryPlaces(private val dataStore: DataStore<Preferences>, private val profile: StateFlow<String>) {
    private fun key(name: String, id: String) = stringPreferencesKey(name + ProfileManager.scope(id))

    private fun <T> read(name: String, decode: (String?) -> T): Flow<T> =
        profile.flatMapLatest { id -> dataStore.data.map { decode(it[key(name, id)]) } }.distinctUntilChanged()

    /** Library key ("server/library") to its place; libraries not listed are Automatic. */
    val places: Flow<Map<String, Placement>> = read(PLACES) { decodeMap(it).mapValues { (_, v) -> Placement.decode(v) } }

    /** Which libraries are Off, for this profile and for the shared catalogue. */
    fun loading(profiles: StateFlow<List<tv.halko.app.core.model.Profile>>): Flow<LibraryLoading> =
        combine(dataStore.data, profile, profiles) { prefs, active, all ->
            val ids = all.map { it.id }.ifEmpty { listOf(active) }
            val held = ids.map { id ->
                val servers = tv.halko.app.data.SourceStore.serverIds(prefs, ProfileManager.scope(id))
                val off = decodeMap(prefs[key(PLACES, id)]).filterValues { Placement.decode(it) == Placement.Off }.keys
                LibraryLoading.Profile(servers, off)
            }
            LibraryLoading.of(held, ids.indexOf(active))
        }.distinctUntilChanged()

    val sections: Flow<Map<RailSection, SectionMode>> = read(SECTIONS) { raw ->
        decodeMap(raw).mapNotNull { (k, v) ->
            val section = RailSection.entries.firstOrNull { it.code == k } ?: return@mapNotNull null
            val mode = SectionMode.entries.firstOrNull { it.name == v } ?: return@mapNotNull null
            section to mode
        }.toMap()
    }

    /** Libraries the viewer has seen in "Your libraries"; any other is new and prompts a review. */
    val seen: Flow<Set<String>> = read(SEEN) { raw -> raw?.let { runCatching { json.decodeFromString(LIST, it) }.getOrNull() }.orEmpty().toSet() }

    suspend fun setPlace(library: String, place: Placement) = editMap(PLACES) { if (place == Placement.Auto) it - library else it + (library to place.code) }

    /**
     * The phone's Libraries switch: off saves Off and keeps the place it had; on puts that place back (Automatic if
     * it had none), so a library placed by hand keeps its place after one off and on.
     */
    suspend fun setLoaded(library: String, on: Boolean) {
        val id = profile.value
        val placesKey = key(PLACES, id)
        val beforeKey = key(BEFORE_OFF, id)
        dataStore.edit { p ->
            val now = decodeMap(p[placesKey])
            val before = decodeMap(p[beforeKey])
            val current = now[library]
            val off = current == Placement.Off.code
            if (on == !off) return@edit
            if (on) {
                val back = before[library]
                p[placesKey] = json.encodeToString(MAP, if (back == null) now - library else now + (library to back))
                p[beforeKey] = json.encodeToString(MAP, before - library)
            } else {
                p[placesKey] = json.encodeToString(MAP, now + (library to Placement.Off.code))
                p[beforeKey] = json.encodeToString(MAP, if (current == null) before - library else before + (library to current))
            }
        }
    }

    /** The profile in use now. */
    fun activeProfile(): String = profile.value

    /** [profileId]'s saved library suggestions ([SavedSuggestions]' text), if any. */
    suspend fun suggestionsText(profileId: String = profile.value): String? = dataStore.data.first()[key(SUGGESTED, profileId)]

    suspend fun saveSuggestionsText(raw: String, profileId: String = profile.value) {
        val k = key(SUGGESTED, profileId)
        dataStore.edit { p -> if (p[k] != raw) p[k] = raw }
    }

    suspend fun setSection(section: RailSection, mode: SectionMode) =
        editMap(SECTIONS) { if (mode == SectionMode.AUTO) it - section.code else it + (section.code to mode.name) }

    suspend fun markSeen(libraries: Collection<String>) {
        val k = key(SEEN, profile.value)
        dataStore.edit { p ->
            val now = p[k]?.let { runCatching { json.decodeFromString(LIST, it) }.getOrNull() }.orEmpty().toSet()
            p[k] = json.encodeToString(LIST, (now + libraries).sorted())
        }
    }

    /** Server [old] now goes by [new] (its user switched): its libraries keep their places and stay reviewed. */
    suspend fun renameServer(old: String, new: String) {
        val id = profile.value
        val places = key(PLACES, id)
        val seenKey = key(SEEN, id)
        val beforeKey = key(BEFORE_OFF, id)
        dataStore.edit { p ->
            p[places] = json.encodeToString(MAP, decodeMap(p[places]).mapKeys { (k, _) -> moved(k, old, new) })
            p[beforeKey]?.let { raw -> p[beforeKey] = json.encodeToString(MAP, decodeMap(raw).mapKeys { (k, _) -> moved(k, old, new) }) }
            p[seenKey]?.let { raw ->
                val now = runCatching { json.decodeFromString(LIST, raw) }.getOrNull().orEmpty()
                p[seenKey] = json.encodeToString(LIST, now.map { moved(it, old, new) }.distinct().sorted())
            }
        }
    }

    /** Deletes a removed profile's side menu choices; other profiles' stay. */
    suspend fun forget(profileId: String) {
        dataStore.edit { p -> PROFILE_KEYS.forEach { p.remove(key(it, profileId)) } }
    }

    /** Deletes the side menu choices of every profile not in [profileIds], read at the moment of deleting. */
    suspend fun keepOnly(profileIds: () -> Set<String>) {
        dataStore.edit { p -> ProfileManager.strayKeys(p, PROFILE_KEYS, profileIds()).forEach { p.remove(stringPreferencesKey(it)) } }
    }

    private suspend fun editMap(name: String, change: (Map<String, String>) -> Map<String, String>) {
        val k = key(name, profile.value)
        dataStore.edit { p -> p[k] = json.encodeToString(MAP, change(decodeMap(p[k]))) }
    }

    companion object {
        private const val PLACES = "library_places"
        private const val SECTIONS = "rail_sections"
        private const val SEEN = "libraries_seen"
        /** Where each library that is Off was placed before it was turned off. */
        private const val BEFORE_OFF = "library_places_before_off"
        /** The library suggestions as last worked out, for the next start. */
        private const val SUGGESTED = "library_suggestions"
        /** Every key kept per profile; removing a profile deletes them all. */
        private val PROFILE_KEYS = listOf(PLACES, SECTIONS, SEEN, BEFORE_OFF, SUGGESTED)
        private val json = Json { ignoreUnknownKeys = true }
        private val MAP = MapSerializer(String.serializer(), String.serializer())
        private val LIST = ListSerializer(String.serializer())

        private fun decodeMap(raw: String?): Map<String, String> =
            raw?.let { runCatching { json.decodeFromString(MAP, it) }.getOrNull() }.orEmpty()

        /** [key] ("server/library") with server [old] renamed to [new]. */
        fun moved(key: String, old: String, new: String): String = if (key.startsWith("$old/")) new + key.substring(old.length) else key

        /** A library's key in these settings. */
        fun keyOf(library: Library): String = "${library.ref.source.value}/${library.ref.itemId}"
    }
}
