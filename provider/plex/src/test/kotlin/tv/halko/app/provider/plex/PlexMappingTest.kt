// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.PlaybackRequest

class PlexMappingTest {

    private val base = "http://192.168.1.10:32400".toHttpUrl()
    private val mapper = PlexMapper(SourceId("plex:abc"), base, "TOKEN")

    private val onDeckJson = """
        {"MediaContainer":{"size":1,"Metadata":[{
          "ratingKey":"5001","type":"episode","title":"Pilot",
          "grandparentTitle":"Some Show","parentIndex":1,"index":"1",
          "thumb":"/library/metadata/5001/thumb/1","grandparentThumb":"/library/metadata/4000/thumb/1",
          "grandparentArt":"/library/metadata/4000/art/1",
          "duration":3600000,"viewOffset":900000,"lastViewedAt":1700000000,
          "Guid":[{"id":"imdb://tt0959621"},{"id":"tmdb://62085"},{"id":"tvdb://349232"}],
          "unknownField":{"nested":true}
        }]}}
    """.trimIndent()

    @Test
    fun parsesAndMapsAnOnDeckEpisode() {
        val container = PlexJson.decodeFromString(PlexEnvelope.serializer(), onDeckJson).container
        val item = mapper.item(container.metadata.single())

        assertEquals(MediaType.EPISODE, item.type)
        assertEquals("Some Show", item.showTitle)
        assertEquals(1, item.seasonNumber)
        assertEquals(1, item.episodeNumber) // quoted number in the JSON
        assertEquals(ExternalIds(imdb = "tt0959621", tmdb = 62085, tvdb = 349232), item.externalIds)
        assertEquals(0.25f, item.watchState.progress)
        assertEquals(1_700_000_000_000, item.watchState.lastWatchedAtEpochMs)
        assertFalse(item.watchState.watched)
        // Episode cards use the show poster.
        assertTrue(item.artwork.poster!!.contains("url=%2Flibrary%2Fmetadata%2F4000%2Fthumb%2F1"))
        assertTrue(item.artwork.poster!!.contains("X-Plex-Token=TOKEN"))
    }

    @Test
    fun aSynopsisLosesItsHtmlEntities() {
        assertEquals("Salt & pepper", mapper.item(PlexMetadata(ratingKey = "1", type = "movie", summary = "Salt &amp; pepper")).overview)
    }

    @Test
    fun aFilmTakesItsLargestFilesBitrate() {
        val film = PlexMetadata(ratingKey = "1", type = "movie", media = listOf(PlexMedia(bitrate = 8_000), PlexMedia(bitrate = 55_000)))
        assertEquals(55_000, mapper.item(film).bitrateKbps)
        assertNull(mapper.item(film.copy(media = listOf(PlexMedia()))).bitrateKbps)
        assertNull(mapper.item(film.copy(type = "show")).bitrateKbps)
    }

    @Test
    fun showIsWatchedOnlyWhenEveryEpisodeIs() {
        val partly = PlexMetadata(ratingKey = "1", type = "show", leafCount = 10, viewedLeafCount = 9)
        val fully = partly.copy(viewedLeafCount = 10)
        assertFalse(mapper.item(partly).watchState.watched)
        assertTrue(mapper.item(fully).watchState.watched)
        assertEquals(1, mapper.item(partly).unwatchedCount)
        assertNull(mapper.item(fully).unwatchedCount)
    }

    @Test
    fun missingArtworkGivesNoUrl() {
        assertNull(mapper.image(null, 10, 10))
        assertNull(mapper.image("", 10, 10))
    }

    @Test
    fun unknownGuidSchemesAreIgnored() {
        assertEquals(ExternalIds(imdb = "tt1"), PlexMapper.externalIds(listOf("plex://movie/5d77", "imdb://tt1", "tmdb://notanumber")))
    }

    @Test
    fun connectionsArePreferredDirectLocalHttps() {
        val relay = PlexConnection("https", "1.1.1.1", 8443, "https://relay", local = false, relay = true)
        val remote = PlexConnection("https", "2.2.2.2", 32400, "https://remote", local = false)
        val localHttp = PlexConnection("http", "192.168.1.10", 32400, "http://local", local = true)
        val localHttps = PlexConnection("https", "192.168.1.10", 32400, "https://local", local = true)

        val ordered = PlexConnections.preferenceOrder(listOf(relay, remote, localHttp, localHttps))
        assertEquals(listOf(localHttps, localHttp, remote, relay), ordered)
    }

    @Test
    fun pickReachableSkipsDeadConnections() = runTest {
        val local = PlexConnection("https", "192.168.1.10", 32400, "https://local", local = true)
        val remote = PlexConnection("https", "2.2.2.2", 32400, "https://remote")
        val picked = PlexConnections.pickReachable(listOf(remote, local)) { it == remote }
        assertEquals(remote, picked)
        assertNull(PlexConnections.pickReachable(listOf(local)) { false })
    }

    @Test
    fun directPlayRequiresSupportedContainerAndCodecs() {
        val request = PlaybackRequest(
            videoCodecs = setOf("h264", "hevc"),
            audioCodecs = setOf("aac", "ac3"),
            containers = setOf("mkv", "mp4"),
            supportsHdr = true,
            supportsDolbyVision = false,
            audioPassthrough = setOf("truehd"),
        )
        assertTrue(PlexPlayback.canDirectPlay(PlexMedia("mkv", "hevc", "truehd"), request))
        assertFalse(PlexPlayback.canDirectPlay(PlexMedia("avi", "h264", "aac"), request))
        assertFalse(PlexPlayback.canDirectPlay(PlexMedia("mkv", "vc1", "aac"), request))
        assertFalse(PlexPlayback.canDirectPlay(PlexMedia("mp4", "h264", "aac", bitrate = 50_000), request.copy(maxBitrateKbps = 8_000)))
    }

    @Test
    fun aHeightLimitAndTheSwitchesDecideDirectPlay() {
        val request = PlaybackRequest(
            videoCodecs = setOf("h264", "hevc"), audioCodecs = setOf("aac"), containers = setOf("mkv"),
            supportsHdr = false, supportsDolbyVision = false,
        )
        val uhd = PlexMedia("mkv", "hevc", "aac", width = 3840, height = 2160)
        val cinemaCrop = PlexMedia("mkv", "hevc", "aac", width = 3840, height = 1600)
        val hd = PlexMedia("mkv", "h264", "aac", width = 1920, height = 1080)
        assertTrue(PlexPlayback.canDirectPlay(uhd, request))
        assertFalse(PlexPlayback.canDirectPlay(uhd, request.copy(maxHeight = 1080)))
        assertFalse(PlexPlayback.canDirectPlay(cinemaCrop, request.copy(maxHeight = 1080)))
        assertTrue(PlexPlayback.canDirectPlay(hd, request.copy(maxHeight = 1080)))
        assertFalse(PlexPlayback.canDirectPlay(hd, request.copy(allowDirectPlay = false)))
        assertEquals("1920x1080", PlexPlayback.resolutionFor(1080))
        assertEquals("854x480", PlexPlayback.resolutionFor(480))
    }

    @Test
    fun hdrAndDolbyVisionPlayAsTheyAreOnlyWhereTheScreenCanShowThem() {
        val sdrScreen = PlaybackRequest(
            videoCodecs = setOf("hevc"), audioCodecs = setOf("aac"), containers = setOf("mkv"),
            supportsHdr = false, supportsDolbyVision = false,
        )
        val hdrScreen = sdrScreen.copy(supportsHdr = true)
        val dvScreen = hdrScreen.copy(supportsDolbyVision = true)
        fun film(stream: PlexStream) = PlexMedia("mkv", "hevc", "aac", parts = listOf(PlexPart("/library/parts/1/file.mkv", streams = listOf(stream))))
        val sdr = film(PlexStream(1, 1, "hevc", colorTrc = "bt709"))
        val hdr10 = film(PlexStream(1, 1, "hevc", colorTrc = "smpte2084"))
        val hlg = film(PlexStream(1, 1, "hevc", colorTrc = "arib-std-b67"))
        val dvOnly = film(PlexStream(1, 1, "hevc", colorTrc = "smpte2084", dolbyVision = true, doviBaseLayer = 0))
        val dvOverHdr10 = film(PlexStream(1, 1, "hevc", colorTrc = "smpte2084", dolbyVision = true, doviBaseLayer = 1))
        val dvOverSdr = film(PlexStream(1, 1, "hevc", colorTrc = "bt709", dolbyVision = true, doviBaseLayer = 2))

        assertTrue(PlexPlayback.canDirectPlay(sdr, sdrScreen))
        assertFalse(PlexPlayback.canDirectPlay(hdr10, sdrScreen))
        assertFalse(PlexPlayback.canDirectPlay(hlg, sdrScreen))
        assertTrue(PlexPlayback.canDirectPlay(hdr10, hdrScreen))
        assertTrue(PlexPlayback.canDirectPlay(hlg, hdrScreen))

        // Dolby Vision without a layer the screen can show instead is converted.
        assertFalse(PlexPlayback.canDirectPlay(dvOnly, hdrScreen))
        assertTrue(PlexPlayback.canDirectPlay(dvOnly, dvScreen))
        assertTrue(PlexPlayback.canDirectPlay(dvOverHdr10, hdrScreen))
        assertFalse(PlexPlayback.canDirectPlay(dvOverHdr10, sdrScreen))
        assertTrue(PlexPlayback.canDirectPlay(dvOverSdr, sdrScreen))
    }

    @Test
    fun aPictureTheScreenCantShowIsReencodedNotCopied() {
        val sdrScreen = PlaybackRequest(
            videoCodecs = setOf("hevc"), audioCodecs = setOf("aac"), containers = setOf("mkv"),
            supportsHdr = false, supportsDolbyVision = false,
        )
        val hdr10 = PlexMedia("mkv", "hevc", "aac", parts = listOf(PlexPart("/p", streams = listOf(PlexStream(1, 1, "hevc", colorTrc = "smpte2084")))))
        val sdr = PlexMedia("mkv", "hevc", "aac", parts = listOf(PlexPart("/p", streams = listOf(PlexStream(1, 1, "hevc", colorTrc = "bt709")))))
        fun directStream(media: PlexMedia) =
            PlexPlayback.transcodeUrl(base, "1", 0, "s", sdrScreen, "c", "TOKEN", media = media).queryParameter("directStream")
        assertEquals("0", directStream(hdr10))
        assertEquals("1", directStream(sdr))
    }

    @Test
    fun tenBitVideoOnAnEightBitDecoderIsConvertedNotPlayedOrCopied() {
        val eightBit = PlaybackRequest(
            videoCodecs = setOf("h264", "hevc"), eightBitOnly = setOf("hevc"), audioCodecs = setOf("aac"), containers = setOf("mkv"),
            supportsHdr = true, supportsDolbyVision = false,
        )
        fun film(codec: String, depth: Int?) =
            PlexMedia("mkv", codec, "aac", parts = listOf(PlexPart("/p", streams = listOf(PlexStream(1, 1, codec, bitDepth = depth)))))
        assertFalse(PlexPlayback.canDirectPlay(film("hevc", 10), eightBit))
        assertTrue(PlexPlayback.canDirectPlay(film("hevc", 8), eightBit))
        assertTrue(PlexPlayback.canDirectPlay(film("hevc", null), eightBit))
        assertTrue(PlexPlayback.canDirectPlay(film("hevc", 10), eightBit.copy(eightBitOnly = emptySet())))
        fun directStream(media: PlexMedia) =
            PlexPlayback.transcodeUrl(base, "1", 0, "s", eightBit, "c", "TOKEN", media = media).queryParameter("directStream")
        assertEquals("0", directStream(film("hevc", 10)))
        assertEquals("1", directStream(film("hevc", 8)))
        // With copying off (the retry after a decoder failure), the sound isn't copied either.
        fun audioCopy(r: PlaybackRequest) =
            PlexPlayback.transcodeUrl(base, "1", 0, "s", r, "c", "TOKEN", media = film("hevc", 8)).queryParameter("directStreamAudio")
        assertEquals("1", audioCopy(eightBit))
        assertEquals("0", audioCopy(eightBit.copy(allowDirectPlay = false)))
    }

    @Test
    fun reEncodingThePictureStillCopiesTheSound() {
        val request = PlaybackRequest(
            videoCodecs = setOf("h264", "hevc"), audioCodecs = setOf("aac"), containers = setOf("mkv"),
            supportsHdr = true, supportsDolbyVision = false, audioPassthrough = setOf("eac3"),
        )
        val film = PlexMedia("mkv", "hevc", "eac3", parts = listOf(PlexPart("/p", streams = listOf(PlexStream(1, 1, "hevc", bitDepth = 8)))))
        val retry = request.copy(containers = emptySet(), copyVideo = false)
        assertFalse(PlexPlayback.canDirectPlay(film, request.copy(copyVideo = false)))
        val url = PlexPlayback.transcodeUrl(base, "1", 0, "s", retry, "c", "TOKEN", media = film)
        assertEquals("0", url.queryParameter("directStream"))
        assertEquals("1", url.queryParameter("directStreamAudio"))
    }

    @Test
    fun resourcesFilterToServers() {
        val json = """[
          {"name":"Den TV","clientIdentifier":"p1","provides":"player,pubsub-player"},
          {"name":"Den","clientIdentifier":"s1","provides":"server","owned":true,"accessToken":"srv",
           "connections":[{"protocol":"http","address":"10.0.0.2","port":32400,"uri":"http://10.0.0.2:32400","local":true}]}
        ]"""
        val resources = PlexJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(PlexResource.serializer()), json)
        val configs = resources.filter { it.isServer }.map { PlexAuth.configFor(it, "acct") }

        assertEquals(1, configs.size)
        assertEquals("plex:s1", configs.single().id.value)
        assertEquals("srv", configs.single().values[PlexKeys.SERVER_TOKEN])
    }

    @Test
    fun primaryExtraBecomesThePlayableTrailer() {
        val json = """{"MediaContainer":{"Metadata":[{"ratingKey":"10","type":"movie","title":"Film","primaryExtraKey":"/library/metadata/77"}]}}"""
        val m = PlexJson.decodeFromString(PlexEnvelope.serializer(), json).container.metadata.single()
        assertEquals("77", PlexDetails.trailer(m, SourceId("plex:abc"))?.ref?.itemId)
        assertNull(PlexDetails.trailer(m.copy(primaryExtraKey = null), SourceId("plex:abc")))
    }

    @Test
    fun extrasAndChaptersMapFromMetadata() {
        val json = """
            {"MediaContainer":{"Metadata":[{"ratingKey":"10","type":"movie","title":"Film",
              "Chapter":[{"tag":"","index":2,"startTimeOffset":600000,"endTimeOffset":900000},
                         {"tag":"Opening","index":1,"startTimeOffset":0,"endTimeOffset":600000,"thumb":"/library/media/1/chapterImages/1"}],
              "Extras":{"size":1,"Metadata":[{"ratingKey":"55","type":"clip","subtype":"behindTheScenes","title":"Making of","duration":185000,"thumb":"/library/metadata/55/thumb/1"}]}}]}}
        """.trimIndent()
        val m = PlexJson.decodeFromString(PlexEnvelope.serializer(), json).container.metadata.single()
        val extra = PlexDetails.from(m, mapper).extras.single()
        org.junit.Assert.assertEquals("55", extra.ref.itemId)
        org.junit.Assert.assertEquals("Behind the scenes", extra.kind)
        org.junit.Assert.assertEquals(185_000L, extra.durationMs)
        org.junit.Assert.assertNotNull(extra.thumb)
        val chapters = PlexPlayback.chapters(m) { it?.let { p -> "img$p" } }
        org.junit.Assert.assertEquals(listOf("Opening", "Chapter 2"), chapters.map { it.title })
        org.junit.Assert.assertEquals(600_000L, chapters[1].startMs)
        org.junit.Assert.assertEquals("img/library/media/1/chapterImages/1", chapters[0].thumb)
    }

    @Test
    fun badgesFromTheBestFile() {
        val json = """
            {"MediaContainer":{"Metadata":[{"ratingKey":"10","type":"movie","title":"Film",
              "Media":[{"width":1920,"height":1080,"audioCodec":"ac3","audioChannels":6,"Part":[{"key":"/a"}]},
                       {"width":3840,"height":2160,"audioCodec":"truehd","audioChannels":8,"Part":[{"key":"/b","Stream":[
                          {"id":1,"streamType":1,"DOVIPresent":true},
                          {"id":2,"streamType":2,"codec":"truehd","displayTitle":"English (TrueHD 7.1 Atmos)"},
                          {"id":3,"streamType":3,"codec":"srt"}]}]}]}]}}
        """.trimIndent()
        val item = mapper.item(PlexJson.decodeFromString(PlexEnvelope.serializer(), json).container.metadata.single())
        org.junit.Assert.assertEquals("DV", item.hdr)
        org.junit.Assert.assertEquals("Atmos", item.audio)
        org.junit.Assert.assertEquals(true, item.subtitles)
        org.junit.Assert.assertEquals(2, item.versionCount)
    }

    @Test
    fun trueHdThatTheOutputCantTakePlaysASameLanguageDolbyTrackOrIsConverted() {
        val request = PlaybackRequest(
            videoCodecs = setOf("hevc"),
            audioCodecs = setOf("aac", "ac3", "eac3"),
            containers = setOf("mkv"),
            supportsHdr = true,
            supportsDolbyVision = false,
            audioPassthrough = setOf("ac3", "eac3"),
            audioAvoided = setOf("truehd"),
        )
        fun film(vararg audio: PlexStream) = PlexMedia(
            "mkv", "hevc", "truehd",
            parts = listOf(PlexPart("/library/parts/1/file.mkv", streams = listOf(PlexStream(1, 1, "hevc")) + audio)),
        )
        val withDolby = film(PlexStream(2, 2, "truehd", languageCode = "eng", selected = true), PlexStream(3, 2, "eac3", languageCode = "eng"))
        assertTrue(PlexPlayback.canDirectPlay(withDolby, request))
        val otherLanguage = film(PlexStream(2, 2, "truehd", languageCode = "eng", selected = true), PlexStream(3, 2, "eac3", languageCode = "fra"))
        assertFalse(PlexPlayback.canDirectPlay(otherLanguage, request))
        assertFalse(PlexPlayback.canDirectPlay(film(PlexStream(2, 2, "truehd", languageCode = "eng")), request))
        // The device still decodes TrueHD itself when the output setting allows it.
        assertTrue(PlexPlayback.canDirectPlay(otherLanguage, request.copy(audioCodecs = request.audioCodecs + "truehd", audioAvoided = emptySet())))
    }
}
