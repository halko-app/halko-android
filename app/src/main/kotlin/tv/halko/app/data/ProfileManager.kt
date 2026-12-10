// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import tv.halko.app.core.model.Profile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.UUID

/**
 * Halko profiles. Each profile has its own media server accounts, MDBList connection
 * and favourites; IPTV playlists are shared by the household.
 */
class ProfileManager(private val dataStore: DataStore<Preferences>) {

    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    private val _active = MutableStateFlow(DEFAULT_ID)
    val active: StateFlow<String> = _active.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /** Whether someone picked a profile this session (drives "Who's watching?"). */
    private val _chosen = MutableStateFlow(false)
    val chosen: StateFlow<Boolean> = _chosen.asStateFlow()

    /** Whether the profile list came from saved data, not the default made on first run or when it couldn't be read. */
    @Volatile private var fromSaved = false

    /** Loads profiles, creating the default one on first run. Call before anything profile-scoped. */
    suspend fun load() {
        val prefs = dataStore.data.first()
        val saved = prefs[PROFILES]?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()
        // Every profile wears an icon; profiles made before icons get one here, once, unlike the others'.
        val list = tv.halko.app.data.profiles.ProfileIcon.fillMissing(saved.ifEmpty { listOf(Profile(DEFAULT_ID, "Me")) })
        if (list != saved) save(list)
        fromSaved = saved.isNotEmpty()
        _profiles.value = list
        _active.value = prefs[ACTIVE]?.takeIf { id -> list.any { it.id == id } } ?: list.first().id
        // One profile without a PIN needs no picker.
        _chosen.value = list.size == 1 && list.first().pinHash == null
        _loaded.value = true
    }

    fun profile(id: String): Profile? = _profiles.value.firstOrNull { it.id == id }

    fun checkPin(profile: Profile, pin: String): Boolean = profile.pinHash == null || profile.pinHash == hash(profile.id, pin)

    /** Makes [id] the profile in use; false, changing nothing, when it is no longer a profile. */
    suspend fun activate(id: String): Boolean {
        if (profile(id) == null) return false
        _active.value = id
        _chosen.value = true
        dataStore.edit { it[ACTIVE] = id }
        return true
    }

    /** A new profile wearing [icon], or one generated unlike the other profiles' when it's null. */
    suspend fun create(name: String, isKids: Boolean, pin: String?, icon: tv.halko.app.data.profiles.ProfileIcon? = null): Profile {
        val id = UUID.randomUUID().toString()
        val worn = icon ?: tv.halko.app.data.profiles.ProfileIcon.generate(id, takenIcons())
        val profile = Profile(
            id = id,
            name = name.trim().ifEmpty { "Profile" },
            avatar = worn.encode(),
            pinHash = pin?.takeIf { it.isNotBlank() }?.let { hash(id, it) },
            isKids = isKids,
        )
        save(_profiles.value + profile)
        return profile
    }

    /** The icons the profiles wear now. */
    fun takenIcons(): List<tv.halko.app.data.profiles.ProfileIcon> =
        _profiles.value.mapNotNull { tv.halko.app.data.profiles.ProfileIcon.parse(it.avatar) }

    /** Changes a profile's icon. */
    suspend fun setIcon(id: String, icon: tv.halko.app.data.profiles.ProfileIcon) {
        if (profile(id) == null) return
        save(_profiles.value.map { if (it.id == id) it.copy(avatar = icon.encode()) else it })
    }

    /** Gives a profile a new name; a blank name changes nothing. */
    suspend fun rename(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || profile(id) == null) return
        save(_profiles.value.map { if (it.id == id) it.copy(name = trimmed) else it })
    }

    /**
     * Takes a profile off the list; false for the profile in use or the last one. Its data is [ProfileRemoval]'s job:
     * the profile is noted as removed but not cleared up, in the same write, until [removalFinished].
     */
    suspend fun delete(id: String): Boolean {
        if (id == _active.value || _profiles.value.size <= 1 || profile(id) == null) return false
        val list = _profiles.value.filterNot { it.id == id }
        _profiles.value = list
        dataStore.edit {
            it[PROFILES] = json.encodeToString(serializer, list)
            it[UNFINISHED] = it[UNFINISHED].orEmpty() + id
        }
        return true
    }

    /** Removed profiles whose data isn't all cleared up yet. */
    suspend fun unfinishedRemovals(): Set<String> = dataStore.data.first()[UNFINISHED].orEmpty()

    /** Notes that a removed profile's data is all cleared up. */
    suspend fun removalFinished(id: String) {
        dataStore.edit { p ->
            val left = p[UNFINISHED].orEmpty() - id
            if (left.isEmpty()) p.remove(UNFINISHED) else p[UNFINISHED] = left
        }
    }

    /**
     * Every profile's id, but only once the list has been read from saved data: null before then, and when the list is
     * the default made on first run or because the saved one couldn't be read. Data is never deleted on a guessed list.
     */
    fun settledIds(): Set<String>? = if (_loaded.value && fromSaved) _profiles.value.map { it.id }.toSet() else null

    /**
     * Whether data left by profiles removed before removal cleared everything has been swept away by sweep [version]
     * or a later one. The first sweep was noted as a plain yes, which counts as version 1.
     */
    suspend fun leftoversSwept(version: Int): Boolean = dataStore.data.first().let { p ->
        (p[LEFTOVERS_SWEPT_VERSION] ?: if (p[LEFTOVERS_SWEPT] == true) 1 else 0) >= version
    }

    suspend fun markLeftoversSwept(version: Int) {
        dataStore.edit { it[LEFTOVERS_SWEPT_VERSION] = version }
    }

    private suspend fun save(list: List<Profile>) {
        _profiles.value = list
        dataStore.edit { it[PROFILES] = json.encodeToString(serializer, list) }
    }

    /** Salted with the profile id so equal PINs don't share a hash. */
    private fun hash(profileId: String, pin: String): String =
        MessageDigest.getInstance("SHA-256").digest("$profileId:$pin".toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        /** The first profile; its data keeps the pre-profiles storage keys. */
        const val DEFAULT_ID = "default"

        /** Storage-key suffix for profile-scoped data. */
        fun scope(profileId: String) = if (profileId == DEFAULT_ID) "" else "@$profileId"

        /**
         * The names of keys in [prefs] that are one of [bases] scoped to a profile not in [keep]. The default profile's
         * keys carry no scope and are never listed; nothing is listed when [keep] is empty.
         */
        fun strayKeys(prefs: Preferences, bases: Collection<String>, keep: Set<String>): List<String> {
            if (keep.isEmpty()) return emptyList()
            return prefs.asMap().keys.map { it.name }.filter { name ->
                bases.any { base -> name.startsWith("$base@") && name.removePrefix("$base@") !in keep }
            }
        }

        private val LEFTOVERS_SWEPT = booleanPreferencesKey("profiles_leftovers_swept")
        private val LEFTOVERS_SWEPT_VERSION = intPreferencesKey("profiles_leftovers_swept_version")

        private val PROFILES = stringPreferencesKey("profiles")
        private val ACTIVE = stringPreferencesKey("active_profile")
        private val UNFINISHED = stringSetPreferencesKey("profiles_removed_unfinished")
        private val json = Json { ignoreUnknownKeys = true }
        private val serializer = ListSerializer(Profile.serializer())
    }
}
