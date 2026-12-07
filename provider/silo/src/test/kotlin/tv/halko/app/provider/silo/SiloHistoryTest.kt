// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import java.time.Instant

/** What a sync reads from history: every play since the last sync, and nothing lost to a failed lookup. */
class SiloHistoryTest {
    private val source = SourceId("silo-1")
    private val day = 24 * 60 * 60_000L
    private val start = Instant.parse("2026-12-01T00:00:00Z").toEpochMilli()

    private object Host : HostContext {
        override val clientId = "client-1"
        override val appVersion = "1.0"
        override val deviceName = "Den"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
        override suspend fun findInCatalog(source: SourceId, type: MediaType, ids: ExternalIds): MediaRef? = null
    }

    private fun film(n: Int) =
        """{"content_id":"m$n","type":"movie","imdb_id":"tt$n","watch":{"media_item_id":"m$n","watched_at":"${Instant.ofEpochMilli(start - n * day)}","completed":true}}"""

    private fun episode(id: String) =
        """{"content_id":"s1","type":"series","tvdb_id":"81189","watch":{"media_item_id":"$id","watched_at":"${Instant.ofEpochMilli(start)}","completed":true}}"""

    private fun http(page: (cursor: String?) -> String): SiloHttp {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(page(request.url.queryParameter("cursor")).toResponseBody("application/json".toMediaType())).build()
        }.build()
        return SiloHttp(client, Host, "http://192.168.1.20:8090".toHttpUrl())
    }

    @Test
    fun historyIsReadToTheLastSyncHoweverLongItIs() = runTest {
        val total = 3_000
        val http = http { cursor ->
            val from = cursor?.toInt() ?: 0
            val to = minOf(from + 100, total)
            val more = if (to < total) """{"has_more":true,"next_cursor":"$to"}""" else """{"has_more":false}"""
            """{"items":[${(from until to).joinToString(",") { film(it) }}],"page":$more}"""
        }
        val sync = SiloSync(source, http, Host, { error("unused") }, { emptyList() })

        val plays = sync.watchedSince(start - 2_500 * day)

        assertEquals(2_501, plays.size)
    }

    @Test
    fun anEpisodeThatCannotBeReadFailsTheReadRatherThanDroppingThePlay() = runTest {
        val http = http { """{"items":[${episode("e1")}],"page":{"has_more":false}}""" }
        val sync = SiloSync(source, http, Host, { throw SiloHttpException(503, "/api/v2/catalog/items/e1") }, { emptyList() })
        try {
            sync.watchedSince(0)
            fail("the play was dropped instead of the read failing")
        } catch (e: SiloHttpException) {
            assertEquals(503, e.code)
        }
    }

    @Test
    fun anEpisodeThatIsGoneIsSkipped() = runTest {
        val http = http { """{"items":[${episode("gone")},${episode("e2")}],"page":{"has_more":false}}""" }
        val sync = SiloSync(source, http, Host, { ref ->
            if (ref.itemId == "gone") throw SiloHttpException(404, "/api/v2/catalog/items/gone")
            MediaItem(ref, MediaType.EPISODE, "Pilot", seasonNumber = 1, episodeNumber = 2)
        }, { emptyList() })
        assertEquals(listOf("e2"), sync.watchedSince(0).map { it.ref.itemId })
    }
}
