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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.halko.app.data.SourceRegistry

/** A household that had one Seerr address keeps it, as the first of the list, with every profile's sign-in to it. */
class SeerrUpgradeTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `the one address becomes the first Seerr, keeping its sign-ins`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { folder.newFile("d.preferences_pb").also { it.delete() } }
            // Nothing answers here, so Seerr's kind stays unknown and nothing is tied yet.
            val address = "http://127.0.0.1:1"
            store.edit {
                it[stringPreferencesKey("discover_seerr_url")] = address
                it[stringPreferencesKey("discover_seerr_session@den")] = "sealed"
                it[stringPreferencesKey("discover_seerr_key")] = "admin key"
            }
            val accounts = SeerrAccounts(store, MutableStateFlow("den"))
            val repo = DiscoverRepository(store, OkHttpClient(), SourceRegistry(), scope, seerrAccounts = accounts)
            val seerrs = withTimeout(10_000) { repo.settings.first { it.seerrs.isNotEmpty() }.seerrs }
            assertEquals(1, seerrs.size)
            assertEquals(address, seerrs.single().url)
            assertNull(seerrs.single().server)
            val p = withTimeout(10_000) { store.data.first { it[stringPreferencesKey("discover_seerr_url")] == null } }
            assertNull(p[stringPreferencesKey("discover_seerr_key")])
            assertNull(p[stringPreferencesKey("discover_seerr_session@den")])
            assertEquals("sealed", p[stringPreferencesKey("discover_seerr_session.${seerrs.single().id}@den")])
        } finally {
            scope.cancel()
        }
    }
}
