// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProfileLeftoversTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `stray keys are other profiles' copies of the named keys, never the default profile's`() {
        val prefs = mutablePreferencesOf(
            stringPreferencesKey("library_places") to "",
            stringPreferencesKey("library_places@kid") to "",
            stringPreferencesKey("library_places@gone") to "",
            stringPreferencesKey("library_places_before_off@gone") to "",
            stringPreferencesKey("watchlist@gone") to "",
        )
        assertEquals(
            listOf("library_places@gone"),
            ProfileManager.strayKeys(prefs, listOf("library_places"), setOf("default", "kid")),
        )
        assertEquals(emptyList<String>(), ProfileManager.strayKeys(prefs, listOf("library_places"), emptySet()))
    }

    private fun run(test: suspend (store: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>) -> Unit) =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.IO + Job())
            try {
                test(PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "profiles.preferences_pb") })
            } finally {
                scope.cancel()
            }
        }

    private fun removal(profiles: ProfileManager, swept: MutableList<Set<String>>) = ProfileRemoval(
        profiles,
        servers = { emptyList() },
        signOut = {},
        forget = emptyList(),
        keepOnly = listOf<suspend (() -> Set<String>) -> Unit>({ ids -> swept += ids() }),
    )

    @Test
    fun `leftovers are swept once, keeping every saved profile`() = run { store ->
        val first = ProfileManager(store).apply { load() }
        val kid = first.create("Kid", isKids = true, pin = null).id
        // The next start reads the list back from saved data.
        val profiles = ProfileManager(store).apply { load() }
        val swept = ArrayList<Set<String>>()

        removal(profiles, swept).finishUnfinished()
        removal(profiles, swept).finishUnfinished()

        assertEquals(listOf(setOf(ProfileManager.DEFAULT_ID, kid)), swept)
    }

    @Test
    fun `a sweep finished before a step was added runs once more`() = run { store ->
        // As an earlier version left it: the sweep done, with fewer steps than now.
        store.edit { it[booleanPreferencesKey("profiles_leftovers_swept")] = true }
        ProfileManager(store).apply { load() }
        val profiles = ProfileManager(store).apply { load() }
        val swept = ArrayList<Set<String>>()

        removal(profiles, swept).finishUnfinished()
        removal(profiles, swept).finishUnfinished()

        assertEquals(listOf(setOf(ProfileManager.DEFAULT_ID)), swept)
    }

    @Test
    fun `nothing is swept on the default list made on first run`() = run { store ->
        val profiles = ProfileManager(store).apply { load() }
        val swept = ArrayList<Set<String>>()

        removal(profiles, swept).finishUnfinished()

        assertEquals(emptyList<Set<String>>(), swept)
    }

    @Test
    fun `a failed sweep is tried again at the next start`() = run { store ->
        ProfileManager(store).apply { load() }
        val profiles = ProfileManager(store).apply { load() }
        var fail = true
        val swept = ArrayList<Set<String>>()
        val removal = ProfileRemoval(
            profiles,
            servers = { emptyList() },
            signOut = {},
            forget = emptyList(),
            keepOnly = listOf<suspend (() -> Set<String>) -> Unit>({ ids -> if (fail) error("disk full") else swept += ids() }),
        )

        removal.finishUnfinished()
        fail = false
        removal.finishUnfinished()

        assertEquals(listOf(setOf(ProfileManager.DEFAULT_ID)), swept)
    }

    @Test
    fun `a profile made while the sweep runs is kept by the steps after it`() = run { store ->
        ProfileManager(store).apply { load() }
        val profiles = ProfileManager(store).apply { load() }
        val swept = ArrayList<Set<String>>()
        var made: String? = null
        val removal = ProfileRemoval(
            profiles,
            servers = { emptyList() },
            signOut = {},
            forget = emptyList(),
            keepOnly = listOf<suspend (() -> Set<String>) -> Unit>(
                { ids -> swept += ids(); made = profiles.create("New", isKids = false, pin = null).id },
                { ids -> swept += ids() },
            ),
        )

        removal.finishUnfinished()

        assertEquals(listOf(setOf(ProfileManager.DEFAULT_ID), setOf(ProfileManager.DEFAULT_ID, made!!)), swept)
    }
}
