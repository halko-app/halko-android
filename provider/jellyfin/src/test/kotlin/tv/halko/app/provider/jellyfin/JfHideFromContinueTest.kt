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
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.SourceConfig

/**
 * Taking a card off Continue watching on Jellyfin: a part-watched title loses its resume point, and a next episode
 * loses the play dates that put its show on Next Up, without anything being marked watched.
 */
class JfHideFromContinueTest {
    private val den = SourceId("den")

    private object Host : HostContext {
        override val clientId = "client-1"
        override val appVersion = "1.0"
        override val deviceName = "Den"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
        override suspend fun findInCatalog(source: SourceId, type: MediaType, ids: ExternalIds): MediaRef? = null
    }

    /** "METHOD path" and the body, for every request that would change something. */
    private val writes = mutableListOf<Pair<String, String>>()

    private fun source(items: Map<String, String>, episodes: Map<String, String> = emptyMap()): JellyfinSource {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath
            val body = when (request.method) {
                "GET" -> path.removePrefix("/").let { p ->
                    when {
                        p.startsWith("Items/") -> items[p.removePrefix("Items/")]
                        p.startsWith("Shows/") && p.endsWith("/Episodes") -> episodes[p.removePrefix("Shows/").removeSuffix("/Episodes")]
                        else -> null
                    }
                } ?: """{"Items":[]}"""
                else -> {
                    val sent = Buffer().also { request.body?.writeTo(it) }.readUtf8()
                    writes += "${request.method} $path" to sent
                    "{}"
                }
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        return JellyfinSource(
            SourceConfig(den, "jellyfin", "Den", emptyMap()),
            JellyfinHttp(client, Host, JfFlavour.JELLYFIN, "http://192.168.1.20:8096".toHttpUrl(), "token", "user-1"),
            Host,
        )
    }

    private fun episode(id: String, number: Int, played: Boolean = false, position: Long = 0, lastPlayed: String? = null): String {
        val date = lastPlayed?.let { ""","LastPlayedDate":"$it"""" }.orEmpty()
        return """{"Id":"$id","Type":"Episode","SeriesId":"show-1","ParentIndexNumber":1,"IndexNumber":$number,""" +
            """"UserData":{"Played":$played,"PlaybackPositionTicks":$position$date}}"""
    }

    @Test
    fun aPartWatchedEpisodeLosesItsResumePoint() = runBlocking {
        val e1 = episode("e1", 1, position = 6_000_000_000, lastPlayed = "2026-12-07T10:00:00Z")
        val source = source(mapOf("e1" to e1))

        assertTrue(source.hideFromContinueWatching(MediaRef(den, "e1")))

        assertEquals(listOf("POST /UserItems/e1/UserData"), writes.map { it.first })
        assertTrue(writes.single().second.contains("\"PlaybackPositionTicks\":0"))
    }

    @Test
    fun aNextEpisodeStartedAndStoppedAtTheStartLosesItsPlayDate() = runBlocking {
        // Started and stopped near the start: no resume point, but a play date, so the show sits on Next Up.
        val e1 = episode("e1", 1, lastPlayed = "2026-12-07T10:00:00Z")
        val all = """{"Items":[$e1,${episode("e2", 2)},${episode("e3", 3)}]}"""
        val source = source(mapOf("e1" to e1), mapOf("show-1" to all))

        assertTrue(source.hideFromContinueWatching(MediaRef(den, "e1")))

        // Marking it unwatched is what clears the date; nothing is marked watched.
        assertEquals(listOf("DELETE /UserPlayedItems/e1"), writes.map { it.first })
    }

    @Test
    fun everyUnwatchedEpisodeWithAPlayDateIsClearedNotOnlyTheCard() = runBlocking {
        val e1 = episode("e1", 1, lastPlayed = "2026-12-06T10:00:00Z")
        val e4 = episode("e4", 4, lastPlayed = "2026-12-07T10:00:00Z")
        val all = """{"Items":[$e1,${episode("e2", 2)},$e4]}"""
        val source = source(mapOf("e1" to e1), mapOf("show-1" to all))

        assertTrue(source.hideFromContinueWatching(MediaRef(den, "e1")))

        assertEquals(listOf("DELETE /UserPlayedItems/e1", "DELETE /UserPlayedItems/e4"), writes.map { it.first })
    }

    @Test
    fun aNextEpisodeAfterAWatchedOneCannotBeTakenOffWithoutChangingWhatWasWatched() = runBlocking {
        val e1 = episode("e1", 1, played = true, lastPlayed = "2026-12-07T10:00:00Z")
        val e2 = episode("e2", 2)
        val source = source(mapOf("e2" to e2), mapOf("show-1" to """{"Items":[$e1,$e2]}"""))

        assertFalse(source.hideFromContinueWatching(MediaRef(den, "e2")))
        assertTrue(writes.isEmpty())
    }

    @Test
    fun aFilmWithNoResumePointIsNotOnContinueWatching() = runBlocking {
        val film = """{"Id":"m1","Type":"Movie","UserData":{"Played":false,"PlaybackPositionTicks":0}}"""
        val source = source(mapOf("m1" to film))

        assertFalse(source.hideFromContinueWatching(MediaRef(den, "m1")))
        assertTrue(writes.isEmpty())
    }

    @Test
    fun aShowWithNoPlayDatesHasNothingToTakeOff() = runBlocking {
        val e1 = episode("e1", 1)
        val source = source(mapOf("e1" to e1), mapOf("show-1" to """{"Items":[$e1,${episode("e2", 2)}]}"""))

        assertFalse(source.hideFromContinueWatching(MediaRef(den, "e1")))
        assertTrue(writes.isEmpty())
    }
}
