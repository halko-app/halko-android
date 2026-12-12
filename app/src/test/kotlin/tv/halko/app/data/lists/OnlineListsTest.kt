// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.lists

import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.ListedTitle
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.catalog.MergedTitle
import tv.halko.app.discover.TmdbClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class OnlineListsTest {

    private fun item(id: String, type: MediaType, ids: ExternalIds, title: String = id, year: Int? = null, source: String = "a") =
        MediaItem(MediaRef(SourceId(source), id), type, title, year = year, externalIds = ids)

    private fun merged(vararg copies: MediaItem) = MergedTitle(copies.first(), copies.toList())

    @Test
    fun oneUnreadableOnlineListLeavesTheOthersInOrder() {
        val lists = listOf(topRated, topRated.copy(id = "next"))
        val value = OnlineList.encode(lists).replace("},{", "},{},{")
        assertEquals(lists, OnlineList.decode(value))
        assertTrue(OnlineList.decode("{}").isEmpty())
    }

    // ListMatcher

    @Test
    fun matcherUsesAnyIdAndShowsATitleOnce() {
        val title = merged(item("x", MediaType.MOVIE, ExternalIds(imdb = "tt1")), item("y", MediaType.MOVIE, ExternalIds(tmdb = 11), source = "b"))
        val got = ListMatcher.items(
            listOf(ListedTitle(MediaType.MOVIE, ExternalIds(tmdb = 11)), ListedTitle(MediaType.MOVIE, ExternalIds(imdb = "tt1"))),
            listOf(title),
            byTitle = false,
        )
        assertEquals(listOf("x"), got.items.map { it.ref.itemId })
        assertEquals(1, got.matched)
        assertEquals(1, got.total)
        assertTrue(got.missing.isEmpty())
    }

    @Test
    fun matcherKeepsListOrderAndReportsMissing() {
        val one = merged(item("1", MediaType.MOVIE, ExternalIds(tmdb = 1)))
        val three = merged(item("3", MediaType.MOVIE, ExternalIds(tmdb = 3)))
        val missing = ListedTitle(MediaType.MOVIE, ExternalIds(tmdb = 99))
        val got = ListMatcher.items(
            listOf(ListedTitle(MediaType.MOVIE, ExternalIds(tmdb = 3)), missing, ListedTitle(MediaType.MOVIE, ExternalIds(tmdb = 1))),
            listOf(one, three),
            byTitle = false,
        )
        assertEquals(listOf("3", "1"), got.items.map { it.ref.itemId })
        assertEquals(3, got.total)
        assertEquals(listOf(missing), got.missing)
    }

    @Test
    fun matcherByTitleAndYear() {
        val lotr = merged(item("l", MediaType.MOVIE, ExternalIds(tmdb = 120), "Lord of the Rings - The Fellowship of the Ring", 2002))
        val listed = listOf(ListedTitle(MediaType.MOVIE, ExternalIds(), "The Lord of the Rings: The Fellowship of the Ring", 2001))
        assertEquals(1, ListMatcher.items(listed, listOf(lotr), byTitle = true).items.size)
        assertEquals(0, ListMatcher.items(listed, listOf(lotr), byTitle = false).items.size)
        val wrongYear = listOf(ListedTitle(MediaType.MOVIE, ExternalIds(), "The Lord of the Rings: The Fellowship of the Ring", 1978))
        assertEquals(0, ListMatcher.items(wrongYear, listOf(lotr), byTitle = true).items.size)
    }

    @Test
    fun typesDontCrossMatch() {
        val film = merged(item("f", MediaType.MOVIE, ExternalIds(tmdb = 5)))
        assertTrue(ListMatcher.items(listOf(ListedTitle(MediaType.SHOW, ExternalIds(tmdb = 5))), listOf(film), byTitle = false).items.isEmpty())
    }

    @Test
    fun matcherLimitsTheRowButCountsEverything() {
        val titles = (1..60L).map { merged(item("$it", MediaType.MOVIE, ExternalIds(tmdb = it))) }
        val got = ListMatcher.items((1..60L).map { ListedTitle(MediaType.MOVIE, ExternalIds(tmdb = it)) }, titles, byTitle = false)
        assertEquals(50, got.items.size)
        assertEquals(60, got.matched)
    }

    @Test
    fun repeatedImdbIdCountsOnceWhetherFoundOrMissing() {
        val titles = parseListCsv("Const\ntt1\ntt1")!!.titles
        val film = merged(item("one", MediaType.MOVIE, ExternalIds(imdb = "tt1")))
        val found = ListMatcher.items(titles, listOf(film), byTitle = false)
        assertEquals(1 to 1, found.matched to found.total)
        val absent = ListMatcher.items(titles, emptyList(), byTitle = false)
        assertEquals(0 to 1, absent.matched to absent.total)
        assertEquals(listOf(titles.first()), absent.missing)
    }

    @Test
    fun missingRemakesKeepTheirYears() {
        val film = ListedTitle(MediaType.MOVIE, ExternalIds(), "Dune", 1984)
        val remake = film.copy(year = 2021)
        val result = ListMatcher.items(listOf(film, film, remake), emptyList(), byTitle = true)
        assertEquals(listOf(film, remake), result.missing)
        assertEquals(2, result.total)
    }

    // OnlineLists

    private class Fixture(val scope: TestScope) {
        val saved = MutableStateFlow<List<OnlineList>>(emptyList())
        var now = 1_000_000L
        val calls = mutableListOf<String>()
        val cacheDir = Files.createTempDirectory("lists").toFile()
        val dir = cacheDir.resolve("online-lists")
        var failedPath: String? = null
        var token: String? = null
        var tmdbStatus = 200
        var tmdbBody = """{"total_pages":1,"results":[{"id":1,"title":"One"},{"id":2,"title":"Two"}]}"""
        var mdbKey: String? = null
        var tmdbKey: String? = "0123456789abcdef0123456789abcdef"
        val catalogue = listOf(
            MergedTitle(MediaItem(MediaRef(SourceId("a"), "one"), MediaType.MOVIE, "One", externalIds = ExternalIds(tmdb = 1, imdb = "tt0111161")), emptyList()),
        ).map { it.copy(copies = listOf(it.primary)) }
        val library = mapOf("one" to "a/hidden")

        val http: OkHttpClient = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val request: Request = chain.request()
            calls += "${request.url.host}${request.url.encodedPath}"
            val (code, body) = when (request.url.host) {
                "api.themoviedb.org" -> tmdbStatus to tmdbBody
                "api.trakt.tv" -> 200 to if (request.header("Authorization") == "Bearer second") {
                    """[{"name":"Later","ids":{"slug":"later"}}]"""
                } else """[{"name":"Watch","ids":{"slug":"watch"}}]"""
                "api.mdblist.com" -> 200 to when (request.url.encodedPath) {
                    "/lists/official" -> """[{"id":1,"name":"Trending","slug":"trending","items":100}]"""
                    "/lists/top" -> """[{"id":9,"name":"Great","slug":"great","user_name":"someone","items":50}]"""
                    "/lists/user" -> if (request.url.queryParameter("apikey") == "second") {
                        """[{"id":8,"name":"Favourites","items":2}]"""
                    } else """[{"id":7,"name":"Mine","items":3}]"""
                    else -> """{"movies":[],"shows":[]}"""
                }
                else -> 404 to "{}"
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(if (request.url.encodedPath == failedPath) 500 else code).message("")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }).build()

        var beforeUpdate: suspend () -> Unit = {}
        val lists = OnlineLists(
            lists = saved,
            update = { change ->
                beforeUpdate()
                saved.update(change)
            },
            cacheDir = cacheDir,
            catalogue = { _, _, leaveOut ->
                catalogue.filterNot { library.getValue(it.primary.ref.itemId) in leaveOut }
            },
            mdbKey = { mdbKey },
            traktClientId = { token?.let { "client" } },
            traktToken = { if (token == null) null else suspend { checkNotNull(token) } },
            tmdb = { tmdbKey?.let { TmdbClient(http, it, "AU") } },
            http = http,
            scope = scope.backgroundScope,
            now = { now },
        )
    }

    private val topRated = OnlineList("tmdb:movie/top_rated", "Top rated films", ListSource.TMDB, "movie/top_rated", ListOrigin.SUGGESTED)

    @Test
    fun failedReplacementKeepsTheOldUpload() = runTest {
        val f = Fixture(this)
        val list = f.lists.upload("Picks", "Const\ntt0111161").getOrThrow()
        val status = f.lists.status.value
        val revision = f.lists.revision.value
        val original = f.dir.listFiles()!!.single().readText()
        // Block writes even when the test runs with permission to write read-only files.
        val backup = f.cacheDir.resolve("backup")
        assertTrue(f.dir.renameTo(backup))
        assertTrue(f.dir.createNewFile())
        f.now++
        assertTrue(f.lists.upload("Picks", "Const\ntt9\ntt8").isFailure)
        assertTrue(f.dir.delete())
        assertTrue(backup.renameTo(f.dir))
        assertEquals(original, f.dir.listFiles()!!.single().readText())
        assertEquals(status, f.lists.status.value)
        assertEquals(revision, f.lists.revision.value)
        assertEquals(1, f.lists.rows(listOf(list)).single().items.size)
    }

    @Test
    fun concurrentUploadsWithTheSameNameShareOneList() = runTest {
        val f = Fixture(this)
        val first = async { f.lists.upload("Picks", "Const\ntt1").getOrThrow() }
        val second = async { f.lists.upload(" picks ", "Const\ntt2").getOrThrow() }
        assertEquals(first.await().id, second.await().id)
        assertEquals(1, f.saved.value.size)
        assertEquals(1, f.dir.listFiles()!!.size)
    }

    @Test
    fun refreshSkipsAListRemovedAfterItsSnapshot() = runTest {
        val f = Fixture(this)
        val next = topRated.copy(id = "next")
        f.saved.value = listOf(topRated, next)
        // The first list's disk read suspends after refresh has taken its snapshot.
        val refresh = async(start = CoroutineStart.UNDISPATCHED) { f.lists.refresh() }
        f.lists.remove(next.id)
        refresh.await()
        assertEquals(setOf(topRated.id), f.lists.status.value.keys)
        assertEquals(1, f.calls.size)
        assertEquals(1, f.dir.listFiles()!!.size)
    }

    @Test
    fun switchingBackOnWhileRemovalFinishesFetchesAgain() = runTest {
        val f = Fixture(this)
        f.saved.value = listOf(topRated)
        f.lists.refresh()
        val removal = async(start = CoroutineStart.UNDISPATCHED) { f.lists.remove(topRated.id) }
        f.lists.setOn(topRated, true)
        val refresh = async(start = CoroutineStart.UNDISPATCHED) { f.lists.refresh() }
        removal.await()
        refresh.await()
        assertEquals(2, f.calls.size)
        assertEquals(2, f.lists.status.value[topRated.id]?.count)
    }

    @Test
    fun removalWaitsForTheReplacementToBeSaved() = runTest {
        val f = Fixture(this)
        val list = f.lists.upload("Picks", "Const\ntt1").getOrThrow()
        val stored = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        f.beforeUpdate = {
            f.beforeUpdate = {}
            stored.complete(Unit)
            resume.await()
        }
        val replacement = async { f.lists.upload("Picks", "Const\ntt2").getOrThrow() }
        stored.await()
        val removal = async(start = CoroutineStart.UNDISPATCHED) { f.lists.remove(list.id) }
        resume.complete(Unit)
        replacement.await()
        removal.await()
        assertTrue(f.saved.value.isEmpty())
        assertTrue(f.dir.listFiles()!!.isEmpty())
    }

    @Test
    fun aColdReadDuringRemovalLeavesNoTitlesOrStatus() = runTest {
        val f = Fixture(this)
        val list = f.lists.upload("Picks", "Const\ntt0111161").getOrThrow()
        val cold = Fixture(this)
        cold.saved.value = listOf(list)
        assertTrue(f.dir.renameTo(cold.dir))
        val read = async(start = CoroutineStart.UNDISPATCHED) { cold.lists.matchCounts(listOf(list), emptySet()) }
        cold.lists.remove(list.id)
        read.await()
        assertTrue(cold.lists.status.value.isEmpty())
        assertEquals(0 to 0, cold.lists.matchCounts(listOf(list), emptySet())[list.id])
    }

    @Test
    fun removalClearsTitlesAndLetsAListRetryStraightAway() = runTest {
        val f = Fixture(this)
        f.saved.value = listOf(topRated)
        f.lists.refresh()
        f.tmdbStatus = 500
        f.lists.refresh(force = true)
        assertNotNull(f.lists.status.value[topRated.id]?.error)
        val upload = f.lists.upload("Picks", "Const\ntt0111161").getOrThrow()
        val both = f.saved.value
        f.lists.remove(topRated.id)
        f.lists.remove(upload.id)
        assertTrue(f.dir.listFiles()!!.isEmpty())
        assertTrue(f.lists.status.value.isEmpty())
        assertTrue(f.lists.matchCounts(both, emptySet()).values.all { it == (0 to 0) })
        f.tmdbStatus = 200
        f.saved.value = listOf(topRated)
        f.lists.refresh()
        assertEquals(2, f.lists.status.value[topRated.id]?.count)
    }

    @Test
    fun ownListsRetryAfterEmptyAndPartialFailures() = runTest {
        val f = Fixture(this)
        f.mdbKey = "key"
        f.failedPath = "/lists/user"
        assertTrue(f.lists.own().isEmpty())
        f.failedPath = null
        assertEquals(1, f.lists.own().size)
        f.token = "first"
        f.failedPath = "/users/me/lists"
        assertEquals(listOf("Mine"), f.lists.own().map { it.list.name })
        f.failedPath = null
        f.now += 59_999L
        assertEquals(listOf("Mine"), f.lists.own().map { it.list.name })
        assertEquals(4, f.calls.size)
        f.now++
        assertEquals(listOf("Mine", "Watch"), f.lists.own().map { it.list.name })
    }

    @Test
    fun ownListsFollowBothAccounts() = runTest {
        val f = Fixture(this)
        f.mdbKey = "first"
        f.token = "first"
        f.lists.own()
        f.lists.own()
        assertEquals(2, f.calls.size)
        f.mdbKey = "second"
        assertEquals(listOf("Favourites", "Watch"), f.lists.own().map { it.list.name })
        assertEquals(4, f.calls.size)
        f.token = "second"
        assertEquals(listOf("Favourites", "Later"), f.lists.own().map { it.list.name })
        assertEquals(6, f.calls.size)
    }

    @Test
    fun partialSuggestionsAreKeptForOneMinute() = runTest {
        val f = Fixture(this)
        f.tmdbKey = null
        f.mdbKey = "key"
        f.failedPath = "/lists/top"
        assertEquals(listOf("Trending"), f.lists.suggestions().map { it.list.name })
        f.failedPath = null
        f.now += 59_999L
        assertEquals(listOf("Trending"), f.lists.suggestions().map { it.list.name })
        assertEquals(2, f.calls.size)
        f.now++
        assertEquals(2, f.lists.suggestions().size)
        f.now += 60_000L
        f.lists.suggestions()
        assertEquals(4, f.calls.size)
    }

    @Test
    fun suggestionsOnlyForServicesThatAreSetUp() = runTest {
        val f = Fixture(this)
        val tmdbOnly = f.lists.suggestions()
        assertEquals(setOf("TMDB"), tmdbOnly.map { it.group }.toSet())
        assertTrue(tmdbOnly.any { it.list == topRated })
        f.mdbKey = "key"
        f.tmdbKey = null
        val mdb = f.lists.suggestions()
        assertEquals(setOf("MDBList"), mdb.map { it.group }.toSet())
        assertEquals(listOf("mdblist:official/trending", "mdblist:id/9"), mdb.map { it.list.id })
    }

    @Test
    fun ownListsAreKeptForAFewMinutes() = runTest {
        val f = Fixture(this)
        f.mdbKey = "key"
        assertEquals(listOf("mdblist:id/7"), f.lists.own().map { it.list.id })
        f.lists.own()
        assertEquals(1, f.calls.count { it.endsWith("/lists/user") })
        f.now += 16 * 60_000L
        f.lists.own()
        assertEquals(2, f.calls.count { it.endsWith("/lists/user") })
    }

    @Test
    fun switchingOnAndOffChangesTheSavedLists() = runTest {
        val f = Fixture(this)
        f.lists.setOn(topRated, true)
        assertEquals(listOf(topRated), f.saved.value)
        f.lists.setOn(topRated, false)
        assertTrue(f.saved.value.isEmpty())
    }

    @Test
    fun rowsShowWhatTheServersHave() = runTest {
        val f = Fixture(this)
        f.lists.setOn(topRated, true)
        f.lists.refresh(force = true)
        val row = f.lists.rows(listOf(topRated)).single()
        assertEquals("online:tmdb:movie/top_rated", row.id)
        assertEquals("Top rated films", row.title)
        assertEquals(listOf("one"), row.items.map { it.ref.itemId })
        assertEquals(mapOf(topRated.id to (1 to 2)), f.lists.matchCounts(listOf(topRated), emptySet<String>()))
        assertEquals(listOf(2L), f.lists.missing(listOf(topRated)).map { it.ids.tmdb })
    }

    @Test
    fun theEditorsCountsLeaveOutWhatTheRowLeavesOut() = runTest {
        val f = Fixture(this)
        f.lists.setOn(topRated, true)
        f.lists.refresh(force = true)
        val counts = f.lists.matchCounts(listOf(topRated), setOf("a/hidden"))
        assertEquals(0 to 2, counts[topRated.id])
    }

    @Test
    fun revisionBumpsWhenTitlesArrive() = runTest {
        val f = Fixture(this)
        f.lists.setOn(topRated, true)
        val before = f.lists.revision.value
        f.lists.refresh(force = true)
        assertTrue(f.lists.revision.value > before)
    }

    @Test
    fun refreshKeepsOldTitlesWhenFetchFails() = runTest {
        val f = Fixture(this)
        f.lists.setOn(topRated, true)
        f.lists.refresh(force = true)
        f.tmdbStatus = 500
        f.lists.refresh(force = true)
        assertEquals(1, f.lists.rows(listOf(topRated)).single().items.size)
        assertNotNull(f.lists.status.value[topRated.id]?.error)
    }

    @Test
    fun failingListsWaitBeforeTryingAgain() = runTest {
        val f = Fixture(this)
        f.tmdbStatus = 500
        f.saved.value = listOf(topRated)
        f.lists.refresh()
        assertEquals(1, f.calls.size)
        f.lists.refresh()
        f.lists.rows(listOf(topRated))
        testScheduler.advanceUntilIdle()
        assertEquals(1, f.calls.size)
        f.now += 31 * 60_000L
        f.lists.refresh()
        assertEquals(2, f.calls.size)
        // Refresh now always tries.
        f.lists.refresh(force = true)
        assertEquals(3, f.calls.size)
    }

    @Test
    fun staleOnlyAfterTwelveHours() = runTest {
        val f = Fixture(this)
        f.lists.setOn(topRated, true)
        f.lists.refresh()
        assertEquals(1, f.calls.size)
        f.now += 11 * 3_600_000L
        f.lists.refresh()
        assertEquals(1, f.calls.size)
        f.now += 2 * 3_600_000L
        f.lists.refresh()
        assertEquals(2, f.calls.size)
        assertNull(f.lists.status.value[topRated.id]?.error)
    }

    @Test
    fun uploadIsKeptAndNeverRefreshed() = runTest {
        val f = Fixture(this)
        val list = f.lists.upload("My picks", "Const,Title\ntt0111161,The Shawshank Redemption\ntt9,Other").getOrThrow()
        assertEquals(ListSource.IMDB_FILE, list.source)
        assertEquals(ListOrigin.UPLOAD, list.origin)
        assertEquals(listOf(list), f.saved.value)
        f.now += 100 * 3_600_000L
        f.lists.refresh(force = true)
        assertTrue(f.calls.isEmpty())
        assertEquals(listOf("one"), f.lists.rows(listOf(list)).single().items.map { it.ref.itemId })
        // The same name replaces it rather than adding another.
        f.lists.upload("My picks", "Const\ntt9").getOrThrow()
        assertEquals(1, f.saved.value.size)
        assertTrue(f.lists.rows(f.saved.value).single().items.isEmpty())
    }

    @Test
    fun uploadErrorsAreFriendly() = runTest {
        val f = Fixture(this)
        assertEquals("That file has no IMDb IDs or titles Halko can read.", f.lists.upload("x", "a,b\n1,2").exceptionOrNull()?.message)
        assertEquals("The file is larger than 2 MB.", f.lists.upload("x", "Const\n" + "tt1\n".repeat(600_000)).exceptionOrNull()?.message)
    }

    @Test
    fun addressErrorsAreFriendly() = runTest {
        val f = Fixture(this)
        assertEquals(
            "Export this list from IMDb and upload the file in the web configuration.",
            f.lists.addAddress("https://www.imdb.com/list/ls012345678/").exceptionOrNull()?.message,
        )
        assertEquals("That isn't an MDBList, Trakt or TMDB list address.", f.lists.addAddress("hello").exceptionOrNull()?.message)
    }

    @Test
    fun addressTakesTheListsNameFromTheService() = runTest {
        val f = Fixture(this)
        f.tmdbBody = """{"name":"Great films","items":[],"total_pages":1}"""
        val list = f.lists.addAddress("https://www.themoviedb.org/list/8123-great").getOrThrow()
        assertEquals("Great films", list.name)
        assertEquals(ListOrigin.ADDRESS, list.origin)
        assertEquals(listOf(list), f.saved.value)
    }

    @Test
    fun homeRowsLeaveOutTheLibrariesTheyAreToldTo() = runTest {
        val f = Fixture(this)
        f.saved.value = listOf(topRated)
        f.lists.refresh()
        assertEquals(1, f.lists.rows(f.saved.value).single().items.size)
        assertTrue(f.lists.rows(f.saved.value, setOf("a/hidden")).single().items.isEmpty())
    }
}
