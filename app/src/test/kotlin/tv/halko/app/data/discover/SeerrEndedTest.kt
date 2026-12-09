// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A Seerr sign-in that Seerr ended is remembered per Seerr and per profile until the profile signs in again or out. */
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
    fun `an ended sign-in shows for its own Seerr and profile only`() = withAccounts { accounts, active ->
        assertEquals(emptySet<String>(), accounts.ended.first())
        accounts.end("s1", "den")
        assertEquals(setOf("s1"), accounts.ended.first())
        active.value = "kids"
        assertEquals(emptySet<String>(), accounts.ended.first())
    }

    @Test
    fun `the default profile's are its own`() = withAccounts { accounts, active ->
        accounts.end("s1", tv.halko.app.data.ProfileManager.DEFAULT_ID)
        assertEquals(emptySet<String>(), accounts.ended.first())
        active.value = tv.halko.app.data.ProfileManager.DEFAULT_ID
        assertEquals(setOf("s1"), accounts.ended.first())
    }

    @Test
    fun `signing out of one Seerr leaves the other`() = withAccounts { accounts, _ ->
        accounts.end("s1", "den")
        accounts.end("s2", "den")
        accounts.forget("s1", "den")
        assertEquals(setOf("s2"), accounts.ended.first())
    }

    @Test
    fun `the profile going clears every Seerr's`() = withAccounts { accounts, active ->
        accounts.end("s1", "den")
        accounts.end("s2", "den")
        accounts.end("s1", "kids")
        accounts.forget("den")
        assertEquals(emptySet<String>(), accounts.ended.first())
        active.value = "kids"
        assertEquals(setOf("s1"), accounts.ended.first())
    }

    @Test
    fun `removing a Seerr clears every profile's sign-in to it, and only to it`() = withAccounts { accounts, active ->
        accounts.end("s1", "den")
        accounts.end("s2", "den")
        accounts.end("s1", "kids")
        accounts.dataStore.edit { SeerrAccounts.clearAll(it, "s1") }
        assertEquals(setOf("s2"), accounts.ended.first())
        active.value = "kids"
        assertEquals(emptySet<String>(), accounts.ended.first())
    }

    @Test
    fun `sign-ins from when there was one Seerr move to it`() = withAccounts { accounts, active ->
        val old = stringPreferencesKey("discover_seerr_session@den")
        val oldDefault = stringPreferencesKey("discover_seerr_ended")
        accounts.dataStore.edit {
            it[old] = "sealed"
            it[oldDefault] = "1"
            SeerrAccounts.adoptOld(it, "s1")
        }
        val p = accounts.dataStore.data.first()
        assertNull(p[old])
        assertNull(p[oldDefault])
        assertEquals("sealed", p[stringPreferencesKey("discover_seerr_session.s1@den")])
        active.value = tv.halko.app.data.ProfileManager.DEFAULT_ID
        assertEquals(setOf("s1"), accounts.ended.first())
    }

    @Test
    fun `sign-ins of profiles that no longer exist are swept, others kept`() = withAccounts { accounts, _ ->
        val store = accounts.dataStore
        fun k(name: String) = androidx.datastore.preferences.core.stringPreferencesKey(name)
        store.edit {
            it[k("discover_seerr_session.s1")] = "default's"
            it[k("discover_seerr_session.s1@den")] = "den's"
            it[k("discover_seerr_session.s1@gone")] = "gone's"
            it[k("discover_seerr_ended.s2@gone")] = "1"
            it[k("discover_seerr_servers")] = "[]"
        }
        accounts.keepOnly { setOf("default", "den") }
        val left = store.data.first().asMap().keys.map { it.name }.toSet()
        org.junit.Assert.assertTrue(left.toString(), left == setOf("discover_seerr_session.s1", "discover_seerr_session.s1@den", "discover_seerr_servers"))
        // An empty list means the profiles aren't known yet: nothing is deleted.
        accounts.keepOnly { emptySet() }
        org.junit.Assert.assertTrue(store.data.first().asMap().size == 3)
    }
}
