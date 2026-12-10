// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.SourceConfig

/** Continue watching's day limit: Jellyfin leaves out next episodes of shows not watched since then, by itself. */
class JfNextUpCutoffTest {
    private object Host : HostContext {
        override val clientId = "client-1"
        override val appVersion = "1.0"
        override val deviceName = "Den"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
        override suspend fun findInCatalog(source: SourceId, type: MediaType, ids: ExternalIds): MediaRef? = null
    }

    private val asked = mutableListOf<HttpUrl>()

    private fun source(flavour: JfFlavour): JellyfinSource {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            asked += chain.request().url
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(
                    // One next episode, so Emby has something to date.
                    (if (chain.request().url.encodedPath.endsWith("/Shows/NextUp")) """{"Items":[{"Id":"e1","Type":"Episode","SeriesId":"s1"}]}""" else """{"Items":[]}""")
                        .toResponseBody("application/json".toMediaType()),
                ).build()
        }.build()
        return JellyfinSource(
            SourceConfig(SourceId("den"), flavour.name.lowercase(), "Den", emptyMap()),
            JellyfinHttp(client, Host, flavour, "http://192.168.1.20:8096".toHttpUrl(), "token", "user-1"),
            Host,
        )
    }

    private fun nextUp() = asked.single { it.encodedPath.endsWith("/Shows/NextUp") }

    @Test
    fun aDayLimitAsksJellyfinForShowsWatchedSinceThen() = runBlocking {
        source(JfFlavour.JELLYFIN).onDeck(nextUpSinceEpochMs = 1_765_324_800_000)
        assertEquals("2025-12-10T00:00:00Z", nextUp().queryParameter("NextUpDateCutoff"))
    }

    @Test
    fun withoutALimitNothingIsLeftOut() = runBlocking {
        source(JfFlavour.JELLYFIN).onDeck()
        assertNull(nextUp().queryParameter("NextUpDateCutoff"))
    }

    @Test
    fun embyIsNotSentAFilterItDoesNotDocument() = runBlocking {
        source(JfFlavour.EMBY).onDeck(nextUpSinceEpochMs = 1_765_324_800_000)
        assertNull(nextUp().queryParameter("NextUpDateCutoff"))
    }

    private fun playedAsked() = asked.filter { it.queryParameter("Filters") == "IsPlayed" }

    @Test
    fun embyIsAskedForRecentPlaysOnlyWithALimit() = runBlocking {
        source(JfFlavour.EMBY).onDeck(nextUpSinceEpochMs = 1_765_324_800_000)
        val played = playedAsked().single()
        assertEquals("DatePlayed", played.queryParameter("SortBy"))
        assertEquals("Descending", played.queryParameter("SortOrder"))
        assertEquals("Episode", played.queryParameter("IncludeItemTypes"))
        asked.clear()
        source(JfFlavour.EMBY).onDeck()
        assertEquals(emptyList<HttpUrl>(), playedAsked())
    }

    @Test
    fun jellyfinNeedsNoExtraRequest() = runBlocking {
        source(JfFlavour.JELLYFIN).onDeck(nextUpSinceEpochMs = 1_765_324_800_000)
        assertEquals(emptyList<HttpUrl>(), playedAsked())
    }
}
