// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.ListedTitle
import tv.halko.app.core.model.MediaType

class TmdbListsTest {

    private val asked = mutableListOf<Request>()

    private fun tmdb(reply: (Request) -> String): TmdbClient {
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val request = chain.request()
            asked += request
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("")
                .body(reply(request).toResponseBody("application/json".toMediaType())).build()
        }).build()
        return TmdbClient(client, "0123456789abcdef0123456789abcdef", "AU")
    }

    @Test
    fun chartPagesUntilTotalPages() = runTest {
        val api = tmdb { request ->
            val page = request.url.queryParameter("page")!!.toInt()
            val results = (1..20).joinToString(",") { """{"id":${page * 100 + it},"title":"T$it","release_date":"2020-01-01"}""" }
            """{"page":$page,"total_pages":2,"results":[$results]}"""
        }
        val got = api.listTitles("movie/top_rated")
        assertEquals(40, got.size)
        assertEquals(ListedTitle(MediaType.MOVIE, ExternalIds(tmdb = 101), "T1", 2020), got.first())
        assertEquals(listOf("/3/movie/top_rated", "/3/movie/top_rated"), asked.map { it.url.encodedPath })
    }

    @Test
    fun chartsStopAtFivePages() = runTest {
        val api = tmdb { """{"total_pages":50,"results":[{"id":1,"media_type":"tv","name":"S"}]}""" }
        api.listTitles("trending/all/week")
        assertEquals(5, asked.size)
    }

    @Test
    fun listReadsMixedItems() = runTest {
        val api = tmdb {
            """{"name":"Great","items":[{"media_type":"movie","title":"Missing"},{"id":1,"media_type":"movie","title":"A","release_date":"2001-01-01"},{"id":2,"media_type":"tv","name":"B"},{"id":3,"media_type":"person","name":"P"}],"total_pages":1}"""
        }
        assertEquals(
            listOf(ListedTitle(MediaType.MOVIE, ExternalIds(tmdb = 1), "A", 2001), ListedTitle(MediaType.SHOW, ExternalIds(tmdb = 2), "B")),
            api.listTitles("list/8123"),
        )
        assertEquals("/3/list/8123", asked.single().url.encodedPath)
        assertEquals("Great", api.listName("list/8123"))
    }

    @Test
    fun findMapsImdbToTmdb() = runTest {
        val api = tmdb { """{"movie_results":[{},{"id":5}],"tv_results":[]}""" }
        assertEquals(MediaType.MOVIE to 5L, api.imdbToTmdb("tt0000001"))
        assertEquals("imdb_id", asked.single().url.queryParameter("external_source"))
        assertNull(tmdb { """{"movie_results":[],"tv_results":[]}""" }.imdbToTmdb("tt2"))
    }
}
