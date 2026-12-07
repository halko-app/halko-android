// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.SourceConfig
import java.time.Instant

/** What a sync reads from the server: every play since the last sync, and nothing lost to a failed lookup. */
class JfWatchedSinceTest {
    private val den = SourceId("den")

    private object Host : HostContext {
        override val clientId = "client-1"
        override val appVersion = "1.0"
        override val deviceName = "Den"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
        override suspend fun findInCatalog(source: SourceId, type: MediaType, ids: ExternalIds): MediaRef? = null
    }

    private val day = 24 * 60 * 60_000L
    private val start = Instant.parse("2026-12-01T00:00:00Z").toEpochMilli()

    /** Films played one a day, newest first, as the server sorts them. */
    private fun film(n: Int) =
        """{"Id":"m$n","Type":"Movie","ProviderIds":{"Imdb":"tt$n"},"UserData":{"Played":true,"LastPlayedDate":"${Instant.ofEpochMilli(start - n * day)}"}}"""

    private fun source(answer: (path: String, query: Map<String, String>) -> Pair<Int, String>): JellyfinSource {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val query = request.url.queryParameterNames.associateWith { request.url.queryParameter(it).orEmpty() }
            val (code, body) = answer(request.url.encodedPath, query)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        return JellyfinSource(
            SourceConfig(den, "jellyfin", "Den", emptyMap()),
            JellyfinHttp(client, Host, JfFlavour.JELLYFIN, "http://192.168.1.20:8096".toHttpUrl(), "token", "user-1"),
            Host,
        )
    }

    @Test
    fun everyPlaySinceTheLastSyncIsReadNotJustTheNewestPage() = runBlocking {
        val total = 1_200
        val starts = ArrayList<Int>()
        val source = source { _, q ->
            val from = q["StartIndex"]?.toInt() ?: 0
            val limit = q["Limit"]!!.toInt()
            starts += from
            val page = (from until minOf(from + limit, total)).joinToString(",") { film(it) }
            200 to """{"Items":[$page],"TotalRecordCount":$total}"""
        }

        val plays = source.watchedSince(start - 1_000 * day - 1)

        assertEquals(1_001, plays.size)
        assertEquals("m1000", plays.last().ref.itemId)
        // It stopped once a page reached plays older than the last sync.
        assertTrue(starts.size < 1_200 / 100)
    }

    @Test
    fun aSeriesThatCannotBeReadFailsTheReadRatherThanDroppingThePlay() = runBlocking {
        val episode = """{"Id":"e1","Type":"Episode","SeriesId":"s1","ParentIndexNumber":1,"IndexNumber":2,
            "UserData":{"Played":true,"LastPlayedDate":"${Instant.ofEpochMilli(start)}"}}"""
        val source = source { path, _ ->
            if (path.endsWith("/Items/s1")) 500 to "" else 200 to """{"Items":[$episode],"TotalRecordCount":1}"""
        }
        try {
            source.watchedSince(0)
            fail("the play was dropped instead of the read failing")
        } catch (e: JfHttpException) {
            assertEquals(500, e.code)
        }
    }

    @Test
    fun aSeriesThatIsGoneIsSkipped() = runBlocking {
        val episode = """{"Id":"e1","Type":"Episode","SeriesId":"s1","ParentIndexNumber":1,"IndexNumber":2,
            "UserData":{"Played":true,"LastPlayedDate":"${Instant.ofEpochMilli(start)}"}}"""
        val source = source { path, _ ->
            if (path.endsWith("/Items/s1")) 404 to "" else 200 to """{"Items":[$episode,${film(1)}],"TotalRecordCount":2}"""
        }
        assertEquals(listOf("m1"), source.watchedSince(0).map { it.ref.itemId })
    }
}
