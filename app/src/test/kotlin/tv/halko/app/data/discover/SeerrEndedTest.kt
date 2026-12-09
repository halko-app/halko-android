// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A Seerr sign-in that Seerr ended is remembered per profile until the profile signs in again or out. */
class SeerrEndedTest {
    @get:Rule val folder = TemporaryFolder()

    private fun withAccounts(test: suspend (SeerrAccounts, MutableStateFlow<String>) -> Unit) = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { folder.newFile("p.preferences_pb").also { it.delete() } }
            val active = MutableStateFlow("den")
            test(SeerrAccounts(store, active), active)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `an ended sign-in shows for its own profile only`() = withAccounts { accounts, active ->
        assertFalse(accounts.ended.first())
        accounts.end("den")
        assertTrue(accounts.ended.first())
        active.value = "kids"
        assertFalse(accounts.ended.first())
    }

    @Test
    fun `signing out, or the profile going, clears it`() = withAccounts { accounts, _ ->
        accounts.end("den")
        accounts.forget("den")
        assertFalse(accounts.ended.first())
    }

    @Test
    fun `a new Seerr address clears every profile's`() = withAccounts { accounts, _ ->
        accounts.end("den")
        accounts.dataStore.edit { SeerrAccounts.clearAll(it) }
        assertFalse(accounts.ended.first())
    }

    @Test
    fun `sign-ins of profiles that no longer exist are swept, others kept`() = withAccounts { accounts, _ ->
        val store = accounts.dataStore
        fun k(name: String) = androidx.datastore.preferences.core.stringPreferencesKey(name)
        store.edit {
            it[k("discover_seerr_session")] = "default's"
            it[k("discover_seerr_session@den")] = "den's"
            it[k("discover_seerr_session@gone")] = "gone's"
            it[k("discover_seerr_ended@gone")] = "1"
            it[k("discover_seerr_servers")] = "[]"
        }
        accounts.keepOnly { setOf("default", "den") }
        val left = store.data.first().asMap().keys.map { it.name }.toSet()
        assertTrue(left.toString(), left == setOf("discover_seerr_session", "discover_seerr_session@den", "discover_seerr_servers"))
        // An empty list means the profiles aren't known yet: nothing is deleted.
        accounts.keepOnly { emptySet() }
        assertTrue(store.data.first().asMap().size == 3)
    }
}
