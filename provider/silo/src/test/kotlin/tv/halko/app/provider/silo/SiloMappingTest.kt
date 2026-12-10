// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class SiloMappingTest {

    private val mapper = SiloMapper(SourceId("silo:nas:8090:p1"), "http://nas:8090".toHttpUrl())

    @Test
    fun continueWatchingEpisodeCardMaps() {
        val json = """
            {"sections":[{"id":"s1","section_type":"continue_watching","title":"Continue Watching",
              "featured":false,"item_limit":20,"total_count":1,"is_custom":false,"customized":false,
              "items":[{"content_id":"ep42","type":"episode","title":"The Return","genres":[],"keywords":[],"status":"matched",
                "series_title":"Some Show","season_number":2,"episode_number":3,
                "series_poster_url":"/api/v2/images/p.jpg?sig=x","backdrop_url":"https://cdn.example/b.jpg",
                "position_seconds":600.5,"duration_seconds":2400,"progress_updated_at":"2026-11-30T20:15:00.000Z",
                "imdb_id":"tt123","tmdb_id":"456","tvdb_id":"","user_state":{"played":false,"is_favorite":false,"in_watchlist":true,"not_interested":false}}]}]}
        """.trimIndent()
        val sections = SiloJson.decodeFromString(SectionList.serializer(), json).sections
        val item = mapper.item(sections.single().items.single())

        assertEquals(MediaType.EPISODE, item.type)
        assertEquals("Some Show", item.showTitle)
        assertEquals(2, item.seasonNumber)
        assertEquals(3, item.episodeNumber)
        assertEquals(ExternalIds(imdb = "tt123", tmdb = 456), item.externalIds)
        assertEquals(0.25f, item.watchState.progress!!, 0.001f)
        assertEquals(1_796_069_700_000L, item.watchState.lastWatchedAtEpochMs)
        assertEquals("http://nas:8090/api/v2/images/p.jpg?sig=x", item.artwork.poster)
        assertEquals("https://cdn.example/b.jpg", item.artwork.backdrop)
    }

    @Test
    fun libraryTypesMapToItemTypes() {
        assertEquals(MediaType.MOVIE, SiloMapper.libraryType("movies"))
        assertEquals(MediaType.SHOW, SiloMapper.libraryType("tv"))
        assertEquals(MediaType.OTHER, SiloMapper.libraryType("audiobooks"))
    }

    @Test
    fun serverAddressParsing() {
        assertEquals("http://192.168.1.20:8090/", SiloAuth.parseServerUrl("192.168.1.20")?.toString())
        assertEquals("http://nas.local:9000/", SiloAuth.parseServerUrl(" nas.local:9000/ ")?.toString())
        assertEquals("https://silo.example.com/", SiloAuth.parseServerUrl("https://silo.example.com")?.toString())
        assertNull(SiloAuth.parseServerUrl(""))
    }

    @Test
    fun profileChoicePrefersPrimaryWithoutPin() {
        val kid = SiloProfile("2", "Kid")
        val parent = SiloProfile("1", "Parent", isPrimary = true)
        val locked = SiloProfile("3", "Locked", hasPin = true, isPrimary = true)
        assertEquals(parent, SiloAuth.pickProfile(listOf(kid, parent)))
        assertEquals(kid, SiloAuth.pickProfile(listOf(locked, kid)))
        assertNull(SiloAuth.pickProfile(listOf(locked)))
    }

    @Test
    fun userCodeIsGroupedFourPlusFour() {
        assertEquals("1234 5678", SiloAuth.formatUserCode("12345678"))
        assertTrue(SiloAuth.formatUserCode("1234-5678") == "1234 5678")
    }

    @Test
    fun cardsCarryTheirOverlaySummary() {
        val json = """{"content_id":"m1","type":"movie","title":"Film","overlay_summary":{"resolution":"4K","hdr":"Dolby Vision","audio":"TrueHD Atmos","audio_channels":"7.1","edition":"Extended","multi_sub":true}}"""
        val item = mapper.item(SiloJson.decodeFromString(CatalogItem.serializer(), json))
        assertEquals("4K", item.resolution)
        assertEquals("DV", item.hdr)
        assertEquals("Atmos", item.audio)
        assertEquals("Extended", item.edition)
        assertEquals(true, item.subtitles)
    }

    @Test
    fun aSynopsisLosesItsHtmlEntities() {
        val json = """{"content_id":"m1","type":"movie","title":"Film","overview":"Salt &amp; pepper"}"""
        assertEquals("Salt & pepper", mapper.item(SiloJson.decodeFromString(CatalogItem.serializer(), json)).overview)
    }

    @Test
    fun seriesCarryStatusAndEpisodesLeft() {
        val json = """{"content_id":"s1","type":"series","title":"Show","show_status":"returning","user_state":{"played":false,"unplayed_count":4}}"""
        val item = mapper.item(SiloJson.decodeFromString(CatalogItem.serializer(), json))
        assertEquals("returning", item.showStatus)
        assertEquals(4, item.unwatchedCount)
        val done = """{"content_id":"s2","type":"series","title":"Done","show_status":"ended","user_state":{"played":true,"unplayed_count":0}}"""
        assertEquals(null, mapper.item(SiloJson.decodeFromString(CatalogItem.serializer(), done)).unwatchedCount)
    }
}

class SiloDetailsTest {
    private val mapper = SiloMapper(SourceId("silo:nas:8090:p1"), "http://nas:8090".toHttpUrl())

    @Test
    fun frameRatesReadLikeNumbers() {
        assertEquals("23.976", SiloDetails.fps("24000/1001"))
        assertEquals("25", SiloDetails.fps("25/1"))
    }

    private val source = SourceId("silo:nas")

    private fun detail(json: String) = SiloJson.decodeFromString(CatalogItem.serializer(), json)

    @Test
    fun trailerOnTheServerWinsOverYoutube() {
        val d = detail(
            """{"content_id":"m1","type":"movie","extras":[{"content_id":"x1","kind":"featurette"},{"content_id":"x2","kind":"trailer"}],
               "videos":[{"kind":"Trailer","site":"YouTube","site_key":"abc","is_official":true}]}""",
        )
        assertEquals(tv.halko.app.core.model.Trailer(ref = tv.halko.app.core.model.MediaRef(source, "x2")), SiloDetails.trailer(d, source))
    }

    @Test
    fun youtubeTrailerPreferredOverTeaserAndOtherSites() {
        val d = detail(
            """{"content_id":"m1","type":"movie","videos":[{"kind":"Teaser","site":"YouTube","site_key":"t1"},
               {"kind":"Trailer","site":"Vimeo","site_key":"v1"},{"kind":"Trailer","site":"YouTube","site_key":"y1"}]}""",
        )
        assertEquals("y1", SiloDetails.trailer(d, source)?.youtubeId)
        assertNull(SiloDetails.trailer(detail("""{"content_id":"m2","type":"movie"}"""), source))
    }

    @Test
    fun trickplaySheetsMapWithTheTimelineOffset() {
        val t = SiloJson.decodeFromString(
            SiloTrickplay.serializer(),
            """{"file_id":"42","interval_ms":10000,"thumbnail_width":300,"thumbnail_height":126,"tile_columns":10,"tile_rows":10,
               "thumbnail_count":150,"sheets":[{"index":1,"url":"/s/1.jpg"},{"index":0,"url":"/s/0.jpg"}],"expires_at":"2026-01-02T03:04:05.000Z"}""",
        )
        val p = SiloPlaybackRequests.previews(t, { "http://nas$it" }, 5_000)!!
        assertEquals(listOf("http://nas/s/0.jpg", "http://nas/s/1.jpg"), p.urls)
        assertEquals(5_000L, p.timelineOffsetMs)
        assertNull(SiloPlaybackRequests.previews(t.copy(sheets = emptyList()), { it }, 0))
    }

    @Test
    fun extrasAndChaptersMapFromDetail() {
        val json = """
            {"content_id":"m1","type":"movie","title":"Film",
             "extras":[{"content_id":"x1","kind":"deleted_scene","title":"","duration_seconds":95,"still_url":"/api/v2/images/x1.jpg"}],
             "versions":[{"file_id":"f1","chapters":[{"index":0,"title":"Start","start_seconds":0,"end_seconds":61.5},{"index":1,"title":"","start_seconds":61.5,"end_seconds":120}]}]}
        """.trimIndent()
        val d = SiloJson.decodeFromString(CatalogItem.serializer(), json)
        val extra = SiloDetails.from(d, mapper).extras.single()
        org.junit.Assert.assertEquals("Deleted scene", extra.title)
        org.junit.Assert.assertEquals(95_000L, extra.durationMs)
        org.junit.Assert.assertEquals("http://nas:8090/api/v2/images/x1.jpg", extra.thumb)
        val chapters = SiloDetails.chapters(d.versions.first(), mapper::image)
        org.junit.Assert.assertEquals(listOf("Start", "Chapter 2"), chapters.map { it.title })
        org.junit.Assert.assertEquals(61_500L, chapters[1].startMs)
    }
}
