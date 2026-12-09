// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.MediaType

class TitleExtrasTest {
    private fun json(text: String) = TmdbJson.parseToJsonElement(text).jsonObject

    @Test
    fun `logo prefers English, then language-neutral`() {
        val body = json("""{"images":{"logos":[{"iso_639_1":"fr","file_path":"/fr.png"},{"iso_639_1":null,"file_path":"/x.png"},{"iso_639_1":"en","file_path":"/en.png"}]}}""")
        assertEquals("https://image.tmdb.org/t/p/w500/en.png", TmdbClient.pickLogo(body))
        assertEquals(
            "https://image.tmdb.org/t/p/w500/x.png",
            TmdbClient.pickLogo(json("""{"images":{"logos":[{"iso_639_1":"fr","file_path":"/fr.png"},{"iso_639_1":null,"file_path":"/x.png"}]}}""")),
        )
        assertNull(TmdbClient.pickLogo(json("{}")))
    }

    @Test
    fun `cast, directors and creators`() {
        val movie = json(
            """{"credits":{"cast":[{"id":1,"name":"Lead","character":"Hero","profile_path":"/p.jpg"},{"id":2,"name":"Support"}],
            "crew":[{"name":"Dir","job":"Director"},{"name":"Writer","job":"Screenplay"}]}}""",
        )
        val cast = TmdbClient.cast(movie)
        assertEquals(listOf("Lead", "Support"), cast.map { it.name })
        assertEquals("https://image.tmdb.org/t/p/w185/p.jpg", cast[0].photo)
        assertEquals(listOf("Dir"), TmdbClient.directors(movie, MediaType.MOVIE))
        assertEquals(listOf("Creator"), TmdbClient.directors(json("""{"created_by":[{"name":"Creator"}]}"""), MediaType.SHOW))
    }

    @Test
    fun `official trailer wins over teasers`() {
        val body = json(
            """{"videos":{"results":[{"site":"YouTube","type":"Teaser","key":"t"},{"site":"Vimeo","type":"Trailer","key":"v"},
            {"site":"YouTube","type":"Trailer","official":false,"key":"fan"},{"site":"YouTube","type":"Trailer","official":true,"key":"real"}]}}""",
        )
        assertEquals("real", TmdbClient.trailer(body))
    }

    @Test
    fun `seerr status`() {
        assertEquals(RequestStatus.AVAILABLE, SeerrClient.parseStatus("""{"mediaInfo":{"status":5}}"""))
        assertEquals(RequestStatus.DOWNLOADING, SeerrClient.parseStatus("""{"mediaInfo":{"status":3,"requests":[{}]}}"""))
        assertEquals(RequestStatus.REQUESTED, SeerrClient.parseStatus("""{"mediaInfo":{"status":1,"requests":[{}]}}"""))
        assertEquals(RequestStatus.NONE, SeerrClient.parseStatus("""{"id":1}"""))
    }

    @Test
    fun `a declined seerr request can be requested again`() {
        // Seerr resets the title to unknown after a decline but keeps the declined request (status 3) in its list.
        assertEquals(RequestStatus.NONE, SeerrClient.parseStatus("""{"mediaInfo":{"status":1,"requests":[{"status":3}]}}"""))
        assertEquals(RequestStatus.REQUESTED, SeerrClient.parseStatus("""{"mediaInfo":{"status":1,"requests":[{"status":3},{"status":1}]}}"""))
    }

    @Test
    fun `a blocklisted seerr title can't be requested, a deleted one can`() {
        assertEquals(RequestStatus.UNAVAILABLE, SeerrClient.parseStatus("""{"mediaInfo":{"status":6}}"""))
        assertEquals(RequestStatus.NONE, SeerrClient.parseStatus("""{"mediaInfo":{"status":7,"requests":[{"status":5}]}}"""))
    }
}

class PersonTest {
    @Test
    fun `credits are most popular first, without duplicates or posterless entries`() {
        val json = TmdbJson.parseToJsonElement(
            """{"id":5,"name":"Someone","profile_path":"/p.jpg","biography":"Bio","known_for_department":"Acting",
            "combined_credits":{
              "cast":[
                {"id":1,"media_type":"movie","title":"Small","poster_path":"/s.jpg","popularity":2.0},
                {"id":2,"media_type":"movie","title":"Big","poster_path":"/b.jpg","popularity":90.0},
                {"id":3,"media_type":"tv","name":"Talk Show","popularity":50.0},
                {"id":2,"media_type":"movie","title":"Big","poster_path":"/b.jpg","popularity":90.0}
              ],
              "crew":[
                {"id":4,"media_type":"movie","title":"Directed","poster_path":"/d.jpg","popularity":10.0,"job":"Director"},
                {"id":6,"media_type":"movie","title":"Produced","poster_path":"/x.jpg","popularity":99.0,"job":"Producer"}
              ]}}""",
        ).jsonObject
        val person = TmdbClient.parsePerson(json)
        assertEquals("Someone", person.name)
        assertEquals(listOf("Big", "Directed", "Small"), person.credits.map { it.title })
    }

    @Test
    fun `work still to come is kept without a poster, with its date`() {
        val json = TmdbJson.parseToJsonElement(
            """{"id":5,"name":"Someone","combined_credits":{"cast":[
                {"id":7,"media_type":"movie","title":"Announced","release_date":"2027-05-14","popularity":3.0},
                {"id":8,"media_type":"tv","name":"Old talk show","first_air_date":"2001-01-01","popularity":40.0}
            ]}}""",
        ).jsonObject
        val person = TmdbClient.parsePerson(json, today = "2026-12-08")
        assertEquals(listOf("Announced"), person.credits.map { it.title })
        assertEquals("2027-05-14", person.credits.single().released)
    }

    @Test
    fun `a film is out at its home release, else the cinema`() {
        fun json(vararg types: Pair<Int, String>) = TmdbJson.parseToJsonElement(
            """{"results":[{"iso_3166_1":"US","release_dates":[""" +
                types.joinToString(",") { (t, d) -> """{"type":$t,"release_date":"${d}T00:00:00.000Z"}""" } + "]}]}",
        ).jsonObject
        assertEquals("2027-03-01", TmdbClient.parseFilmRelease(json(3 to "2026-12-20", 4 to "2027-04-01", 5 to "2027-03-01")))
        assertEquals("2026-12-20", TmdbClient.parseFilmRelease(json(1 to "2026-11-01", 3 to "2026-12-20")))
        assertNull(TmdbClient.parseFilmRelease(json()))
    }
}
