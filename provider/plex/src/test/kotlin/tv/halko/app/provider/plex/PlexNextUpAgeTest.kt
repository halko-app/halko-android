// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import kotlinx.coroutines.runBlocking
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

/** Continue watching's day limit on Plex: a next episode is dated by when its show was last watched. */
class PlexNextUpAgeTest {
    private val since = 1_765_324_800L // 2025-12-10T00:00:00Z, in seconds as Plex sends times
    private val before = since - 60
    private val after = since + 60

    private object Host : HostContext {
        override val clientId = "client-1"
        override val appVersion = "1.0"
        override val deviceName = "Den"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
        override suspend fun findInCatalog(source: SourceId, type: MediaType, ids: ExternalIds): MediaRef? = null
    }

    /** What the server was asked for, without the question of which address answers. */
    private val asked = mutableListOf<String>()

    private fun source(deck: String, shows: String?): PlexSource {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            if (path != "/identity") asked += path
            val failed = path.startsWith("/library/metadata/") && shows == null
            val body = when {
                path == "/identity" -> """{"MediaContainer":{"machineIdentifier":"machine-1"}}"""
                path == "/hubs/home/continueWatching" -> """{"MediaContainer":{"Metadata":[$deck]}}"""
                path.startsWith("/library/metadata/") -> """{"MediaContainer":{"Metadata":[${shows.orEmpty()}]}}"""
                else -> "{}"
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (failed) 500 else 200).message("x")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val connection = """{"protocol":"http","address":"192.168.1.20","port":32400,"uri":"http://192.168.1.20:32400","local":true}"""
        val config = SourceConfig(
            SourceId("den"), "plex", "Den",
            mapOf(PlexKeys.MACHINE_ID to "machine-1", PlexKeys.SERVER_TOKEN to "server", PlexKeys.CONNECTIONS to "[$connection]"),
        )
        return PlexSource(config, PlexHttp(client, Host), Host)
    }

    private fun episode(id: String, show: String, viewed: Long? = null, offset: Long? = null) =
        """{"ratingKey":"$id","type":"episode","title":"$id","grandparentRatingKey":"$show"""" +
            viewed?.let { ""","lastViewedAt":$it""" }.orEmpty() + offset?.let { ""","viewOffset":$it""" }.orEmpty() + "}"

    private fun show(id: String, viewed: Long?) =
        """{"ratingKey":"$id","type":"show","title":"$id"""" + viewed?.let { ""","lastViewedAt":$it""" }.orEmpty() + "}"

    private suspend fun onDeck(deck: List<String>, shows: List<String>?, limit: Boolean = true) =
        source(deck.joinToString(","), shows?.joinToString(",")).onDeck(if (limit) since * 1000 else null)

    @Test
    fun aShowWatchedSinceTheLimitStaysAndOneWatchedBeforeItGoes() = runBlocking {
        val kept = onDeck(listOf(episode("1", "10"), episode("2", "20")), listOf(show("10", after), show("20", before)))
        assertEquals(listOf("1"), kept.map { it.ref.itemId })
    }

    @Test
    fun theShowsAreReadInOneRequest() = runBlocking {
        onDeck(listOf(episode("1", "10"), episode("2", "20"), episode("3", "10")), listOf(show("10", after), show("20", after)))
        assertEquals(listOf("/hubs/home/continueWatching", "/library/metadata/10,20"), asked)
    }

    @Test
    fun nothingMoreIsAskedWithoutALimitOrWithoutANextEpisode() = runBlocking {
        onDeck(listOf(episode("1", "10")), listOf(show("10", before)), limit = false)
        onDeck(listOf(episode("1", "10", viewed = before, offset = 5_000)), listOf(show("10", after)))
        assertEquals(listOf("/hubs/home/continueWatching", "/hubs/home/continueWatching"), asked)
    }

    @Test
    fun aTitleInProgressIsLeftAsItIs() = runBlocking {
        val kept = onDeck(
            listOf(episode("1", "10", viewed = before, offset = 5_000), episode("2", "20")),
            listOf(show("10", after), show("20", after)),
        )
        assertEquals(listOf(before * 1000, null), kept.map { it.watchState.lastWatchedAtEpochMs })
    }

    // Watching a show again: the next episode still carries the day it was first seen. It stays, without that date (Home
    // would drop it) or its show's (it would come before another server's copy that is part-way through).
    @Test
    fun anEpisodeSeenLongAgoStaysWithoutADate() = runBlocking {
        val kept = onDeck(listOf(episode("1", "10", viewed = before)), listOf(show("10", after)))
        assertEquals(listOf("1" to null), kept.map { it.ref.itemId to it.watchState.lastWatchedAtEpochMs })
    }

    @Test
    fun aShowWithNoDateStaysAndIsNotJudgedByTheEpisode() = runBlocking {
        val kept = onDeck(listOf(episode("1", "10", viewed = before), episode("2", "20")), listOf(show("10", null)))
        assertEquals(listOf("1" to null, "2" to null), kept.map { it.ref.itemId to it.watchState.lastWatchedAtEpochMs })
    }

    @Test
    fun everythingStaysWhenTheShowsCannotBeRead() = runBlocking {
        val kept = onDeck(listOf(episode("1", "10", viewed = before), episode("2", "20")), null)
        assertEquals(listOf("1" to null, "2" to null), kept.map { it.ref.itemId to it.watchState.lastWatchedAtEpochMs })
    }
}
