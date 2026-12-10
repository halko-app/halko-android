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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.SourceRegistry
import tv.halko.app.discover.SeerrClient
import tv.halko.app.provider.SourceConfig

/** The sign-in dialog shows where the password goes, so an address nobody expected can be seen before typing it. */
class SeerrPromptAddressTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.Unconfined + Job())

    @After fun tearDown() = scope.cancel()

    private val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val path = chain.request().url.encodedPath
        val (code, body) = if (path.endsWith("/settings/public")) 200 to """{"mediaServerType":2,"mediaServerLogin":true,"localLogin":false}""" else 404 to "{}"
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("").body(body.toResponseBody()).build()
    }).build()

    @Test
    fun `the password prompt names the Seerr's address`() = runBlocking {
        val store = PreferenceDataStoreFactory.create(scope = scope) { folder.newFile("discover.preferences_pb").also { it.delete() } }
        store.edit { it[androidx.datastore.preferences.core.stringPreferencesKey("discover_seerr_url")] = "http://192.168.1.20:5055" }
        val den = SourceConfig(SourceId("jf-1"), "jellyfin", "Den", mapOf("username" to "sam"))
        val repo = DiscoverRepository(store, client, SourceRegistry(), scope, seerrAccounts = SeerrAccounts(store, flowOf("")), profileServers = { listOf(den) })
        repo.settings.first { it.seerrs.isNotEmpty() }
        val prompt = repo.startSeerrSignIn()!!
        assertEquals("192.168.1.20:5055", prompt.address)
    }

    @Test
    fun `an address on the scheme's own port leaves the port out`() {
        assertEquals("seerr.example.org", SeerrClient.place("https://seerr.example.org"))
        assertEquals("192.168.1.20:5055", SeerrClient.place("192.168.1.20:5055"))
        assertEquals(null, SeerrClient.place(""))
    }
}
