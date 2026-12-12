// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.mdblist

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.ListedTitle
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.ServiceListInfo

class MdbListListsTest {

    private fun lists(fake: FakeService) = MdbListLists(fake.client, "key")

    @Test
    fun itemsReadBothArraysAndFollowTheCursor() = runTest {
        val fake = FakeService { request ->
            200 to if (request.url.queryParameter("cursor") == null) {
                """{"movies":[{"title":"A","release_year":2024,"ids":{"imdb":"tt1","tmdb":11}}],"shows":[{"title":"B","imdb_id":"tt2","tvdb_id":22,"mediatype":"show"}],"next_cursor":"c2"}"""
            } else {
                """{"movies":[{"title":"C","ids":{"tmdb":33}}],"shows":[]}"""
            }
        }
        val got = lists(fake).items("someone/x")
        assertEquals(
            listOf(
                ListedTitle(MediaType.MOVIE, ExternalIds(imdb = "tt1", tmdb = 11), "A", 2024),
                ListedTitle(MediaType.SHOW, ExternalIds(imdb = "tt2", tvdb = 22), "B"),
                ListedTitle(MediaType.MOVIE, ExternalIds(tmdb = 33), "C"),
            ),
            got,
        )
        assertEquals(listOf("GET /lists/someone/x/items", "GET /lists/someone/x/items"), fake.calls)
    }

    @Test
    fun cursorUnderPaginationIsFollowedToo() = runTest {
        var n = 0
        val fake = FakeService {
            n++
            200 to if (n == 1) """{"movies":[{"ids":{"tmdb":1}}],"pagination":{"next_cursor":"c2","has_more":true}}""" else """{"movies":[{"ids":{"tmdb":2}}]}"""
        }
        assertEquals(2, lists(fake).items("id/42").size)
    }

    @Test
    fun aListThatNeverEndsStops() = runTest {
        val empty = FakeService { 200 to """{"movies":[],"shows":[],"next_cursor":"c2"}""" }
        assertEquals(0, lists(empty).items("id/42").size)
        assertEquals(1, empty.calls.size)
        val same = FakeService { 200 to """{"movies":[{"ids":{"tmdb":1}}],"next_cursor":"c2"}""" }
        lists(same).items("id/42")
        assertEquals(2, same.calls.size)
    }

    @Test
    fun refsPickTheRightPath() = runTest {
        val fake = FakeService { 200 to """{"movies":[],"shows":[]}""" }
        lists(fake).items("official/trending")
        lists(fake).items("id/42")
        assertEquals(listOf("GET /lists/official/trending/items", "GET /lists/42/items"), fake.calls)
    }

    @Test
    fun userListsUseOwnerAndSlug() = runTest {
        val fake = FakeService { 200 to """[{"id":5,"name":"Best","slug":"best","user_name":"someone","items":40}]""" }
        assertEquals(listOf(ServiceListInfo("someone/best", "Best", "someone", 40)), lists(fake).ofUser("someone"))
        assertEquals("GET /lists/user/someone", fake.calls.single())
    }

    @Test
    fun myListsWithoutAnOwnerUseTheirId() = runTest {
        val fake = FakeService { 200 to """[{"id":7,"name":"Mine","items":3}]""" }
        assertEquals(listOf(ServiceListInfo("id/7", "Mine", null, 3)), lists(fake).mine())
        assertEquals("GET /lists/user", fake.calls.single())
    }

    @Test
    fun officialListsUseTheirSlug() = runTest {
        val fake = FakeService { 200 to """[{"id":1,"name":"Trending","slug":"trending","items":100,"user_name":"mdblist"}]""" }
        assertEquals("official/trending", lists(fake).official().single().ref)
    }

    @Test
    fun topListsUseTheirId() = runTest {
        val fake = FakeService { 200 to """[{"id":9,"name":"Great","slug":"great","user_name":"someone","items":50,"likes":3}]""" }
        assertEquals(ServiceListInfo("id/9", "Great", "someone", 50), lists(fake).top(5).single())
        assertEquals("5", fake.requests.single().url.queryParameter("limit"))
    }

    @Test
    fun maxStopsPaging() = runTest {
        val fake = FakeService { 200 to """{"movies":[{"ids":{"tmdb":1}},{"ids":{"tmdb":2}}],"next_cursor":"c2"}""" }
        assertEquals(1, lists(fake).items("id/1", max = 1).size)
        assertEquals(1, fake.calls.size)
    }
}
