// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.trakt

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.ListedTitle
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.ServiceListInfo

class TraktListsTest {

    private fun lists(fake: FakeService, token: (suspend () -> String)? = null) = TraktLists(fake.client, "id", "Halko/test", token)

    @Test
    fun chartRowsInAllThreeShapes() = runTest {
        val fake = FakeService { request ->
            200 to when (request.url.encodedPath) {
                "/movies/trending" -> """[{"watchers":5,"movie":{"title":"A","year":2020,"ids":{"trakt":1,"imdb":"tt1","tmdb":11}}}]"""
                "/movies/popular" -> """[{"title":"B","year":2019,"ids":{"tmdb":22}}]"""
                else -> """[{"watcher_count":3,"show":{"title":"C","ids":{"tvdb":33}}}]"""
            }
        }
        val l = lists(fake)
        assertEquals(listOf(ListedTitle(MediaType.MOVIE, ExternalIds(imdb = "tt1", tmdb = 11), "A", 2020)), l.items("movies/trending"))
        assertEquals(listOf(ListedTitle(MediaType.MOVIE, ExternalIds(tmdb = 22), "B", 2019)), l.items("movies/popular"))
        assertEquals(listOf(ListedTitle(MediaType.SHOW, ExternalIds(tvdb = 33), "C")), l.items("shows/watched/weekly"))
        assertEquals("100", fake.requests.first().url.queryParameter("limit"))
    }

    @Test
    fun listItemsPageUntilThePageCount() = runTest {
        val fake = FakeService(headers = mapOf("X-Pagination-Page-Count" to "2")) { request ->
            200 to if (request.url.queryParameter("page") == "1") {
                """[{"rank":1,"type":"movie","movie":{"title":"A","ids":{"tmdb":1}}},{"rank":2,"type":"person","person":{"name":"P"}}]"""
            } else {
                """[{"rank":3,"type":"show","show":{"title":"B","ids":{"tmdb":2}}}]"""
            }
        }
        val got = lists(fake).items("users/someone/lists/faves")
        assertEquals(listOf(MediaType.MOVIE to 1L, MediaType.SHOW to 2L), got.map { it.type to it.ids.tmdb })
        assertEquals(listOf("GET /users/someone/lists/faves/items", "GET /users/someone/lists/faves/items"), fake.calls)
    }

    @Test
    fun userListsBuildRefsFromSlugs() = runTest {
        val fake = FakeService {
            200 to """[{"name":"Faves","item_count":12,"ids":{"trakt":9,"slug":"faves"},"user":{"username":"Some One","ids":{"slug":"some-one"}}}]"""
        }
        assertEquals(listOf(ServiceListInfo("users/some-one/lists/faves", "Faves", "Some One", 12)), lists(fake).ofUser("someone"))
        assertEquals("GET /users/someone/lists", fake.calls.single())
    }

    @Test
    fun mineSendsTheToken() = runTest {
        val fake = FakeService { 200 to "[]" }
        lists(fake) { "token" }.mine()
        assertEquals("GET /users/me/lists", fake.calls.single())
        assertEquals("Bearer token", fake.requests.single().header("Authorization"))
    }

    @Test
    fun noTokenIsSentForPublicLists() = runTest {
        val fake = FakeService { 200 to "[]" }
        lists(fake) { "token" }.ofUser("someone")
        assertNull(fake.requests.single().header("Authorization"))
    }

    @Test
    fun ownListItemsSendTheToken() = runTest {
        val fake = FakeService { 200 to "[]" }
        lists(fake) { "token" }.items("users/me-slug/lists/private-one")
        assertEquals("Bearer token", fake.requests.single().header("Authorization"))
    }

    @Test(expected = IllegalStateException::class)
    fun mineNeedsASignIn() = runTest {
        lists(FakeService { 200 to "[]" }).mine()
    }
}
