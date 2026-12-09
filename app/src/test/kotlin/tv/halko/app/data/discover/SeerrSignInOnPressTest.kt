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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.SourceRegistry
import tv.halko.app.provider.SourceConfig

/** A Plex profile's token goes to Seerr only when the viewer asks (Request or Sign in), never when a page opens. */
class SeerrSignInOnPressTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.Unconfined + Job())

    @After fun tearDown() = scope.cancel()

    private val asked = mutableListOf<String>()

    private val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val path = chain.request().url.encodedPath
        asked += path
        val (code, body) = when {
            path.endsWith("/settings/public") -> 200 to """{"mediaServerType":1,"mediaServerLogin":true,"localLogin":false}"""
            path.endsWith("/auth/plex") -> 200 to """{"id":7,"displayName":"Sam"}"""
            else -> 404 to "{}"
        }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("")
            .apply { if (path.endsWith("/auth/plex")) header("Set-Cookie", "connect.sid=c; Path=/") }
            .body(body.toResponseBody()).build()
    }).build()

    private fun repository(): DiscoverRepository {
        val store = PreferenceDataStoreFactory.create(scope = scope) { folder.newFile("discover.preferences_pb").also { it.delete() } }
        runBlocking { store.edit { it[androidx.datastore.preferences.core.stringPreferencesKey("discover_seerr_url")] = "http://192.168.1.20:5055" } }
        val plex = SourceConfig(SourceId("plex-1"), "plex", "Den", mapOf("accountToken" to "account"))
        return DiscoverRepository(
            store, client, SourceRegistry(), scope,
            seerrAccounts = SeerrAccounts(store, flowOf("")),
            profileServers = { listOf(plex) },
        ).also { repo -> runBlocking { repo.settings.first { it.seerrs.isNotEmpty() } } }
    }

    @Test
    fun `opening a title page sends nothing to sign in`() = runBlocking {
        val repo = repository()
        repo.requestStates(MediaType.MOVIE, 603, repo.requestTargets())
        assertTrue("asked: $asked", asked.none { it.contains("/auth/") })
    }

    @Test
    fun `pressing Sign in uses the Plex account`() = runBlocking {
        val repo = repository()
        // Saving the session needs Android's keystore, which unit tests lack; the sign-in call is what matters here.
        runCatching { repo.startSeerrSignIn() }
        assertEquals(listOf("/api/v1/auth/plex"), asked.filter { it.contains("/auth/") })
    }
}
