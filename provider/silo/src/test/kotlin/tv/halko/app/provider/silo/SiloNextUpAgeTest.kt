// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.SourceConfig

/** Continue watching's day limit on Silo: a next episode is dated by its show's place in the watch history. */
class SiloNextUpAgeTest {
    private val since = 1_765_324_800_000L // 2025-12-10T00:00:00Z
    private val before = "2025-12-09T10:00:00Z"
    private val after = "2025-12-20T10:00:00Z"

    private object Host : HostContext {
        override val clientId = "client-1"
        override val appVersion = "1.0"
        override val deviceName = "Den"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
        override suspend fun findInCatalog(source: SourceId, type: MediaType, ids: ExternalIds): MediaRef? = null
    }

    private val asked = mutableListOf<HttpUrl>()

    private fun next(show: String) =
        """{"content_id":"next-$show","title":"Two","type":"episode","item_source":"next_up","series_id":"$show","season_number":1,"episode_number":2}"""

    private val film =
        """{"content_id":"m1","title":"Film","type":"movie","item_source":"in_progress","progress_updated_at":"$before"}"""

    private fun watched(show: String, at: String) =
        """{"content_id":"$show","type":"series","watch":{"media_item_id":"e-$show","watched_at":"$at","completed":true}}"""

    private fun source(cards: List<String>, history: List<String>?, more: Boolean, separate: Boolean): SiloSource {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            asked += url
            val failed = url.encodedPath == "/api/v2/history" && history == null
            val body = when (url.encodedPath) {
                "/api/v2/home/sections" ->
                    """{"sections":[{"id":"cw","section_type":"${if (separate) "next_up" else "continue_watching"}","items":[${cards.joinToString(",")}]}]}"""
                "/api/v2/history" -> """{"items":[${history.orEmpty().joinToString(",")}],"page":{"has_more":$more}}"""
                else -> "{}"
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (failed) 500 else 200).message("x")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        return SiloSource(SourceConfig(SourceId("den"), "silo", "Den", emptyMap()), SiloHttp(client, Host, "http://192.168.1.20:8090".toHttpUrl()), Host)
    }

    private suspend fun kept(cards: List<String>, history: List<String>?, more: Boolean = false, separate: Boolean = false, limit: Boolean = true) =
        source(cards, history, more, separate).onDeck(if (limit) since else null).map { it.ref.itemId }

    @Test
    fun aShowWatchedSinceTheLimitStaysAndOneWatchedBeforeItGoes() = runBlocking {
        assertEquals(listOf("next-a"), kept(listOf(next("a"), next("b")), listOf(watched("a", after), watched("b", before))))
    }

    @Test
    fun theRowOfNextEpisodesOnItsOwnIsDatedToo() = runBlocking {
        val card = next("b").replace(""""item_source":"next_up",""", "")
        assertEquals(emptyList<String>(), kept(listOf(card), listOf(watched("b", before)), separate = true))
    }

    @Test
    fun aTitleInProgressIsLeftAsItIs() = runBlocking {
        assertEquals(listOf("m1", "next-a"), kept(listOf(film, next("a"), next("b")), listOf(watched("a", after), watched("b", before))))
    }

    @Test
    fun aShowMissingFromHistoryThatAlreadyReachesPastTheLimitGoes() = runBlocking {
        assertEquals(listOf("next-a"), kept(listOf(next("a"), next("z")), listOf(watched("a", after), watched("c", before)), more = true))
    }

    @Test
    fun aShowMissingFromHistoryThatDoesNotReachTheLimitStays() = runBlocking {
        assertEquals(listOf("next-z"), kept(listOf(next("z")), listOf(watched("a", after)), more = true))
    }

    // All of the history was read and the show isn't in it, so nothing says when it was watched.
    @Test
    fun aShowTheWholeHistoryLeavesOutStays() = runBlocking {
        assertEquals(listOf("next-z"), kept(listOf(next("z")), listOf(watched("c", before)), more = false))
    }

    @Test
    fun aShowWhoseWatchHasNoDateStays() = runBlocking {
        assertEquals(listOf("next-a"), kept(listOf(next("a")), listOf(watched("a", ""), watched("c", before)), more = true))
    }

    @Test
    fun everythingStaysWhenHistoryCannotBeRead() = runBlocking {
        assertEquals(listOf("next-a"), kept(listOf(next("a")), null))
    }

    @Test
    fun historyIsReadOnceAndOnlyWithALimitAndANextEpisode() = runBlocking {
        kept(listOf(next("a")), emptyList(), limit = false)
        kept(listOf(film), emptyList())
        assertEquals(0, asked.count { it.encodedPath == "/api/v2/history" })
        kept(listOf(next("a"), next("b")), emptyList())
        assertEquals(listOf("200"), asked.filter { it.encodedPath == "/api/v2/history" }.map { it.queryParameter("limit") })
    }
}
