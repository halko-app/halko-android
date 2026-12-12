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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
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

    private val store = object : SiloHistoryStore {
        val saved = HashMap<String, String>()
        override suspend fun read(key: String) = saved[key]
        override suspend fun write(key: String, value: String) { saved[key] = value }
    }

    private fun stored(reader: String = "") = SiloJson.decodeFromString<List<SeriesSnapshot>>(store.saved.getValue("${source.value}/$reader"))

    /** Starting points of four syncs in a row, all before the card's watch. */
    private val first = start - 4 * day
    private val second = start - 3 * day

    private fun series(latest: Int, failed: Boolean = false, card: Long = start, unfinished: Boolean = false, hidden: Int = 0): SiloSync {
        fun item(n: Int) = MediaItem(
            MediaRef(source, "e$n"), MediaType.EPISODE, "Episode $n",
            seasonNumber = 1, episodeNumber = n, watchState = WatchState(watched = n <= latest && n != hidden),
        )
        val http = http { """{"items":[${episode("e$latest").replace(Instant.ofEpochMilli(start).toString(), Instant.ofEpochMilli(card).toString()).let { if (unfinished) it.replace("\"completed\":true", "\"completed\":false").replace("e$latest", "e${latest + 1}") else it }}]}""" }
        return SiloSync(source, http, Host, { item(latest) }, { ref ->
            when (ref.itemId) {
                "s1" -> listOf(MediaItem(MediaRef(source, "season"), MediaType.SEASON, "Season 1"))
                "season" -> {
                    if (failed) throw SiloHttpException(503, "/api/v2/catalog/items/season/episodes")
                    (1..6).map(::item)
                }
                else -> error("Unexpected listing for $ref")
            }
        }, store)
    }

    @Test
    fun differenceUsesBothNumbersAndIgnoresEpisodesNoLongerPlayed() {
        val before = SeriesSnapshot("s1", first, setOf(EpisodeNumber(1, 1), EpisodeNumber(1, 2), EpisodeNumber(2, 1)))
        val now = before.copy(played = setOf(EpisodeNumber(1, 2), EpisodeNumber(1, 3), EpisodeNumber(2, 1), EpisodeNumber(2, 3)))
        assertEquals(setOf(EpisodeNumber(1, 3), EpisodeNumber(2, 3)), now.additions(before))
    }

    @Test
    fun firstReadRecordsPlayedEpisodesButSendsOnlyTheCard() = runTest {
        assertEquals(listOf("e2"), series(2).watchedSince(first).map { it.ref.itemId })
        assertEquals(setOf(EpisodeNumber(1, 1), EpisodeNumber(1, 2)), stored().single().played)
    }

    @Test
    fun aFailedListingLeavesThePreviousSnapshotForTheRetry() = runTest {
        series(2).watchedSince(first)
        val before = store.saved.toMap()
        try {
            series(5, failed = true).watchedSince(second)
            fail("the listing failure was ignored")
        } catch (e: SiloHttpException) {
            assertEquals(503, e.code)
        }
        assertEquals(before, store.saved)
        assertEquals(3, series(5).watchedSince(second).size)
    }

    @Test
    fun aCardForFiveAlsoSendsThreeAndFourAtTheLatestCardsTime() = runTest {
        series(2, card = start - day).watchedSince(first)
        val plays = series(5).watchedSince(second)
        assertEquals(listOf("e3", "e4", "e5"), plays.map { it.ref.itemId }.sorted())
        assertEquals(listOf(3, 4, 5), plays.map { it.identity.episode!! }.sorted())
        assertEquals(setOf(start), plays.map { it.watchedAtEpochMs }.toSet())
        // Once the next sync starts later, they count as sent.
        assertEquals(listOf("e5"), series(5).watchedSince(start).map { it.ref.itemId })
    }

    @Test
    fun aSendThatFailedAfterTheReadIsReadAgainInFull() = runTest {
        series(2, card = start - day).watchedSince(first)
        series(5).watchedSince(second)
        // The sync time stayed put, so the retry starts from the same point.
        assertEquals(listOf("e3", "e4", "e5"), series(5).watchedSince(second).map { it.ref.itemId }.sorted())
    }

    @Test
    fun eachReaderHasItsOwnSnapshots() = runTest {
        series(2, card = start - day).watchedSince(first, "trakt")
        series(4, card = start - day).watchedSince(first, "simkl")
        assertEquals(listOf("e3", "e4", "e5"), series(5).watchedSince(second, "trakt").map { it.ref.itemId }.sorted())
        assertEquals(listOf("e5"), series(5).watchedSince(second, "simkl").map { it.ref.itemId })
    }

    @Test
    fun aCardForAnEpisodeStillBeingWatchedStillSendsTheFinishedOnes() = runTest {
        series(2, card = start - day).watchedSince(first)
        assertEquals(listOf("e3", "e4", "e5"), series(5, card = start, unfinished = true).watchedSince(second).map { it.ref.itemId }.sorted())
    }

    @Test
    fun anEmptyListingIsNotTakenAsNothingPlayed() = runTest {
        series(0).watchedSince(first)
        assertTrue(store.saved.isEmpty())
    }

    @Test
    fun anEpisodeMissingFromOneAnswerIsNotSentAgainLater() = runTest {
        series(4, card = start - 2 * day).watchedSince(first)
        // Episode 2 drops out of one answer, then comes back.
        series(5, card = start - day, hidden = 2).watchedSince(second)
        assertEquals(listOf("e6"), series(6).watchedSince(start - 2 * day).map { it.ref.itemId })
    }

    @Test
    fun unreadableSnapshotsStartAgainRatherThanFailingEverySync() = runTest {
        store.saved["${source.value}/"] = "not json"
        assertEquals(listOf("e3"), series(3).watchedSince(first).map { it.ref.itemId })
        assertEquals(3, stored().single().played.size)
    }

    @Test
    fun twoSnapshotsAreKeptPerSeriesAndARetryReplacesItsOwn() {
        val a = SeriesSnapshot("s1", 1, emptySet())
        val b = SeriesSnapshot("s1", 2, emptySet())
        val c = SeriesSnapshot("s1", 3, setOf(EpisodeNumber(1, 1)))
        val retry = c.copy(played = setOf(EpisodeNumber(1, 2)))
        assertEquals(listOf(c, b), SeriesSnapshot.keep(listOf(a, b), listOf(c), 300))
        assertEquals(listOf(retry, b), SeriesSnapshot.keep(listOf(b, c), listOf(retry), 300))
        assertEquals(b, SeriesSnapshot.sent(listOf(b, c), "s1", 3))
    }
}
