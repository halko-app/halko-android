// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.VideoRange
import tv.halko.app.provider.ArtworkSizes
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.PlaybackMarker
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SignInExpiredException
import tv.halko.app.core.model.MediaRef
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinTest {

    private val host = object : HostContext {
        override val clientId = "client-1"
        override val appVersion = "0.7.0"
        override val deviceName = "Living \"room\" TV"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) {}
    }

    @Test fun `server addresses get a scheme, the default port and Emby's path`() {
        assertEquals("http://192.168.1.20:8096/", JellyfinHttp.parseServerUrl("192.168.1.20", JfFlavour.JELLYFIN).toString())
        assertEquals("http://192.168.1.20:8920/", JellyfinHttp.parseServerUrl("192.168.1.20:8920/", JfFlavour.JELLYFIN).toString())
        assertEquals("https://media.example.com/jellyfin", JellyfinHttp.parseServerUrl("https://media.example.com/jellyfin/", JfFlavour.JELLYFIN).toString())
        assertEquals("http://nas:8096/emby", JellyfinHttp.parseServerUrl("nas", JfFlavour.EMBY).toString())
        assertEquals("https://emby.example.com/emby", JellyfinHttp.parseServerUrl("https://emby.example.com/emby", JfFlavour.EMBY).toString())
        assertThrows { JellyfinHttp.parseServerUrl("  ", JfFlavour.JELLYFIN) }
    }

    @Test fun `a pasted browser address loses its query and fragment and gets shorter candidates`() {
        val pasted = "http://192.168.1.20:8096/web/index.html#!/home.html?x=1"
        assertEquals("http://192.168.1.20:8096/web/index.html", JellyfinHttp.parseServerUrl(pasted, JfFlavour.JELLYFIN).toString())
        assertEquals(
            listOf("http://192.168.1.20:8096/web/index.html", "http://192.168.1.20:8096/web", "http://192.168.1.20:8096/"),
            JellyfinHttp.serverUrlCandidates(pasted, JfFlavour.JELLYFIN).map { it.toString() },
        )
        // A server behind a folder keeps it: that is the longest candidate, tried first.
        assertEquals(
            listOf("https://media.example.com/jellyfin", "https://media.example.com/"),
            JellyfinHttp.serverUrlCandidates("https://media.example.com/jellyfin/", JfFlavour.JELLYFIN).map { it.toString() },
        )
        assertEquals(
            listOf("http://nas:8096/web/emby", "http://nas:8096/emby"),
            JellyfinHttp.serverUrlCandidates("nas/web", JfFlavour.EMBY).map { it.toString() },
        )
    }

    @Test fun `server-relative URLs resolve against the base path without Emby's prefix`() {
        val jf = JellyfinHttp(OkHttpClient(), host, JfFlavour.JELLYFIN, "https://h.example/jellyfin".toHttpUrl())
        assertEquals("https://h.example/jellyfin/videos/1/master.m3u8?a=1", jf.resolve("/videos/1/master.m3u8?a=1").toString())
        val emby = JellyfinHttp(OkHttpClient(), host, JfFlavour.EMBY, "http://h:8096/emby".toHttpUrl())
        assertEquals("http://h:8096/emby/videos/1/master.m3u8", emby.resolve("/emby/videos/1/master.m3u8").toString())
        assertEquals("http://h:8096/Videos/1/stream.srt", emby.resolve("/Videos/1/stream.srt").toString())
    }

    @Test fun `an item id can't climb out of its request path`() {
        val jf = JellyfinHttp(OkHttpClient(), host, JfFlavour.JELLYFIN, "http://192.168.1.20:8096/".toHttpUrl())
        assertEquals("http://192.168.1.20:8096/Items/abc", jf.url("Items/abc").toString())
        assertThrows { jf.url("Items/../../System/Info") }
        assertThrows { jf.url("Items/%2e%2e/System/Info") }
    }

    @Test fun `each server reads its own sign-in header`() {
        val jf = JellyfinHttp(OkHttpClient(), host, JfFlavour.JELLYFIN, "http://h:8096/".toHttpUrl(), token = "tok", deviceId = "dev")
        val auth = jf.headers().getValue("Authorization")
        assertTrue(auth.startsWith("MediaBrowser Client=\"Halko\""))
        assertTrue("DeviceId=\"dev\"" in auth && "Token=\"tok\"" in auth && "Living 'room' TV" in auth)
        val emby = JellyfinHttp(OkHttpClient(), host, JfFlavour.EMBY, "http://h:8096/emby".toHttpUrl(), token = "tok")
        assertEquals("tok", emby.headers()["X-Emby-Token"])
        assertFalse("Authorization" in emby.headers())
    }

    @Test fun `routes follow each server's user paths`() {
        assertEquals("UserViews" to mapOf("userId" to "u"), JfRoutes(JfFlavour.JELLYFIN, "u").views())
        assertEquals("Users/u/Views" to emptyMap<String, String>(), JfRoutes(JfFlavour.EMBY, "u").views())
        assertEquals("UserPlayedItems/i", JfRoutes(JfFlavour.JELLYFIN, "u").played("i").first)
        assertEquals("Users/u/PlayedItems/i", JfRoutes(JfFlavour.EMBY, "u").played("i").first)
        assertEquals(mapOf("UserId" to "u"), JfRoutes(JfFlavour.EMBY, "u").nextUp().second)
    }

    @Test fun `device ids are stable per user and differ between users`() {
        val a = JellyfinSourceFactory.deviceId("c", "http://h:8096/", "Alex")
        assertEquals(a, JellyfinSourceFactory.deviceId("c", "http://h:8096/", "alex"))
        assertNotEquals(a, JellyfinSourceFactory.deviceId("c", "http://h:8096/", "kids"))
    }

    private val episodeJson = """
        {"Id":"e1","Name":"Pilot","Type":"Episode","SeriesId":"s1","SeriesName":"Show","SeasonId":"se1",
         "ParentIndexNumber":1,"IndexNumber":2,"RunTimeTicks":26000000000,"CommunityRating":7.9,"CriticRating":88,
         "ProviderIds":{"Imdb":"tt1","Tmdb":"55","Tvdb":"77"},"ImageTags":{"Primary":"p"},"SeriesPrimaryImageTag":"sp",
         "ParentBackdropItemId":"s1","ParentBackdropImageTags":["b"],
         "UserData":{"Played":false,"PlaybackPositionTicks":6000000000,"LastPlayedDate":"2026-11-01T10:00:00.0000000Z"},
         "DateCreated":"2026-10-01T08:00:00.1234567Z",
         "MediaSources":[{"Id":"m1","Container":"mkv","MediaStreams":[
            {"Type":"Video","Codec":"hevc","Width":3840,"Height":2160,"VideoRangeType":"DOVIWithHDR10","RealFrameRate":23.976},
            {"Type":"Audio","Codec":"truehd","Channels":8,"DisplayTitle":"English TrueHD Atmos 7.1"},
            {"Type":"Subtitle","Codec":"subrip","Language":"eng"}]}],
         "SomethingNew":{"x":1}}
    """.trimIndent()

    @Test fun `episodes map with their show's poster, ids, progress and badges`() {
        val item = JfJson.decodeFromString(JfItem.serializer(), episodeJson)
        val mapper = JellyfinMapper(SourceId("jellyfin:x:u"), "http://h:8096/".toHttpUrl(), ArtworkSizes(1920))
        val m = mapper.item(item)
        assertEquals(MediaType.EPISODE, m.type)
        assertEquals("Show", m.showTitle)
        assertEquals(1, m.seasonNumber)
        assertEquals(2, m.episodeNumber)
        assertEquals(2_600_000L, m.runtimeMs)
        assertEquals(600_000L, m.watchState.positionMs)
        assertEquals("tt1", m.externalIds.imdb)
        assertEquals(55L, m.externalIds.tmdb)
        assertTrue(m.artwork.poster!!.startsWith("http://h:8096/Items/s1/Images/Primary?tag=sp"))
        assertTrue(m.artwork.thumb!!.startsWith("http://h:8096/Items/e1/Images/Primary?tag=p"))
        assertTrue(m.artwork.backdrop!!.startsWith("http://h:8096/Items/s1/Images/Backdrop/0?tag=b"))
        assertEquals("4K", m.resolution)
        assertEquals("DV", m.hdr)
        assertEquals("Atmos", m.audio)
        assertTrue(m.subtitles)
        assertEquals(MediaRef(SourceId("jellyfin:x:u"), "s1"), m.showRef)
        assertEquals(listOf(Rating(Rating.Source.TMDB, 7.9f), Rating(Rating.Source.RT_CRITIC, 88f)), m.ratings)
        assertTrue(m.addedAtEpochMs != null && m.watchState.lastWatchedAtEpochMs != null)
        val v = mapper.version(item.mediaSources.single())
        assertEquals(VideoRange.DOLBY_VISION, v.videoRange)
        assertEquals("23.976", v.frameRate)
    }

    @Test fun `a synopsis loses its HTML entities`() {
        val mapper = JellyfinMapper(SourceId("s"), "http://h/".toHttpUrl(), ArtworkSizes())
        assertEquals("Salt & pepper", mapper.item(JfItem("1", "Film", type = "Movie", overview = "Salt &amp; pepper")).overview)
    }

    @Test fun `libraries are films and shows only`() {
        val mapper = JellyfinMapper(SourceId("s"), "http://h/".toHttpUrl(), ArtworkSizes())
        assertEquals(MediaType.MOVIE, mapper.library(JfItem("1", "Films", collectionType = "movies"))!!.type)
        assertNull(mapper.library(JfItem("2", "Music", collectionType = "music")))
    }

    @Test fun `trailer ids come from YouTube links`() {
        assertEquals("abc123XYZ", JellyfinMapper.youtubeId("https://www.youtube.com/watch?v=abc123XYZ&t=1"))
        assertEquals("abc123XYZ", JellyfinMapper.youtubeId("https://youtu.be/abc123XYZ"))
        assertNull(JellyfinMapper.youtubeId("https://vimeo.com/1"))
    }

    private val request = PlaybackRequest(
        videoCodecs = setOf("h264", "hevc"),
        audioCodecs = setOf("aac", "ac3"),
        containers = setOf("mkv", "mp4"),
        supportsHdr = true,
        supportsDolbyVision = false,
        audioPassthrough = setOf("dca"),
    )

    @Test fun `a height limit and the quality switches reach the server`() {
        val limited = request.copy(maxHeight = 1080, allowDirectPlay = false, allowTranscode = false)
        val profile = JellyfinPlayback.deviceProfile(limited, JfFlavour.JELLYFIN)
        val height = profile.getValue("CodecProfiles").jsonArray[0].jsonObject.getValue("Conditions").jsonArray[0].jsonObject
        assertEquals("Height", height.getValue("Property").jsonPrimitive.content)
        assertEquals("1080", height.getValue("Value").jsonPrimitive.content)
        val body = JellyfinPlayback.playbackInfoBody(limited, JfFlavour.JELLYFIN, "u1", 0, null)
        assertEquals("false", body.getValue("EnableDirectPlay").jsonPrimitive.content)
        assertEquals("false", body.getValue("EnableDirectStream").jsonPrimitive.content)
        assertEquals("false", body.getValue("EnableTranscoding").jsonPrimitive.content)
        val normal = JellyfinPlayback.playbackInfoBody(request, JfFlavour.JELLYFIN, "u1", 0, null)
        assertEquals("true", normal.getValue("EnableDirectPlay").jsonPrimitive.content)
        assertEquals("true", normal.getValue("EnableTranscoding").jsonPrimitive.content)
    }

    @Test fun `re-encoding the picture still copies the sound`() {
        val body = JellyfinPlayback.playbackInfoBody(request.copy(copyVideo = false), JfFlavour.JELLYFIN, "u1", 0, null)
        assertEquals("false", body.getValue("EnableDirectPlay").jsonPrimitive.content)
        assertEquals("false", body.getValue("EnableDirectStream").jsonPrimitive.content)
        assertEquals("false", body.getValue("AllowVideoStreamCopy").jsonPrimitive.content)
        assertEquals("true", body.getValue("AllowAudioStreamCopy").jsonPrimitive.content)
        assertEquals("true", body.getValue("EnableTranscoding").jsonPrimitive.content)
    }

    @Test fun `ASS subtitles are taken as they are, never burned in or converted`() {
        for (flavour in JfFlavour.entries) {
            val profiles = JellyfinPlayback.deviceProfile(request.copy(assStyling = true), flavour)
                .getValue("SubtitleProfiles").jsonArray.map { it.jsonObject }
            for (format in listOf("ass", "ssa")) for (method in listOf("External", "Embed")) {
                assertTrue("$flavour $format $method", profiles.any {
                    it.getValue("Format").jsonPrimitive.content == format && it.getValue("Method").jsonPrimitive.content == method
                })
            }
        }
    }

    @Test fun `the device profile widens codec names and limits HDR to what the TV shows`() {
        val p = JellyfinPlayback.deviceProfile(request, JfFlavour.JELLYFIN)
        val direct = p.getValue("DirectPlayProfiles").jsonArray[0].jsonObject
        assertEquals("mkv,webm,mp4,m4v,mov", direct.getValue("Container").jsonPrimitive.content)
        assertTrue("dts" in direct.getValue("AudioCodec").jsonPrimitive.content.split(','))
        val ranges = p.getValue("CodecProfiles").jsonArray[0].jsonObject.getValue("Conditions").jsonArray[0].jsonObject
            .getValue("Value").jsonPrimitive.content.split('|')
        assertTrue("HDR10" in ranges && "DOVIWithHDR10" in ranges && "DOVI" !in ranges)
        val transcode = p.getValue("TranscodingProfiles").jsonArray[0].jsonObject
        assertEquals("aac,ac3", transcode.getValue("AudioCodec").jsonPrimitive.content)
        // Emby doesn't take VideoRangeType conditions.
        assertTrue(JellyfinPlayback.deviceProfile(request, JfFlavour.EMBY).getValue("CodecProfiles").jsonArray.isEmpty())
    }

    @Test fun `a codec decoded only at 8 bits limits the bit depth on both servers`() {
        val eightBit = request.copy(eightBitOnly = setOf("hevc"))
        fun conditions(flavour: JfFlavour, codec: String) = JellyfinPlayback.deviceProfile(eightBit, flavour)
            .getValue("CodecProfiles").jsonArray.map { it.jsonObject }
            .filter { it["Codec"]?.jsonPrimitive?.content == codec }
            .flatMap { it.getValue("Conditions").jsonArray.map { c -> c.jsonObject } }
        for (flavour in listOf(JfFlavour.JELLYFIN, JfFlavour.EMBY)) {
            val depth = conditions(flavour, "hevc").single { it.getValue("Property").jsonPrimitive.content == "VideoBitDepth" }
            assertEquals("LessThanEqual", depth.getValue("Condition").jsonPrimitive.content)
            assertEquals("8", depth.getValue("Value").jsonPrimitive.content)
            assertEquals("true", depth.getValue("IsRequired").jsonPrimitive.content)
        }
        // Jellyfin keeps its HDR condition in the same profile; AV1 has no depth limit here.
        assertTrue(conditions(JfFlavour.JELLYFIN, "hevc").any { it.getValue("Property").jsonPrimitive.content == "VideoRangeType" })
        assertTrue(conditions(JfFlavour.JELLYFIN, "av1").none { it.getValue("Property").jsonPrimitive.content == "VideoBitDepth" })
        // A conversion is never 10-bit HEVC for such a device: H.264 only.
        fun target(r: tv.halko.app.provider.PlaybackRequest) = JellyfinPlayback.deviceProfile(r, JfFlavour.JELLYFIN)
            .getValue("TranscodingProfiles").jsonArray[0].jsonObject.getValue("VideoCodec").jsonPrimitive.content
        assertEquals("h264", target(eightBit))
        assertTrue("hevc" in target(request).split(','))
    }

    @Test fun `markers come from segments, or from Emby's marker chapters`() {
        val m = JellyfinPlayback.markers(
            listOf(JfSegment("Outro", 20_000_000_000, 21_000_000_000), JfSegment("Intro", 10_000_000, 900_000_000), JfSegment("Preview", 0, 5)),
        )
        assertEquals(listOf(PlaybackMarker.Type.INTRO, PlaybackMarker.Type.CREDITS), m.map { it.type })
        assertEquals(1_000L to 90_000L, m[0].startMs to m[0].endMs)
        val emby = JellyfinPlayback.chapterMarkers(
            listOf(JfChapter(0, "Start"), JfChapter(300_000_000, markerType = "IntroStart"), JfChapter(900_000_000, markerType = "IntroEnd"), JfChapter(25_000_000_000, markerType = "CreditsStart")),
            runtimeMs = 2_600_000,
        )
        assertEquals(listOf(PlaybackMarker(PlaybackMarker.Type.INTRO, 30_000, 90_000), PlaybackMarker(PlaybackMarker.Type.CREDITS, 2_500_000, 2_600_000)), emby)
    }

    @Test fun `chapters run to the next one and leave out marker chapters`() {
        val c = JellyfinPlayback.chapters(
            listOf(JfChapter(0, "Opening", "t0"), JfChapter(300_000_000, markerType = "IntroStart"), JfChapter(600_000_000, "", null)),
            runtimeMs = 120_000,
        ) { i, tag -> "img/$i/$tag" }
        assertEquals(2, c.size)
        assertEquals(60_000L, c[0].endMs)
        assertEquals("img/0/t0", c[0].thumb)
        assertEquals("Chapter 2", c[1].title)
        assertEquals(120_000L, c[1].endMs)
    }

    @Test fun `trickplay picks the nearest width and counts its sheets`() {
        val item = JfItem(
            "i",
            trickplay = mapOf("m1" to mapOf("320" to JfTrickplay(320, 180, 10, 10, 250, 10_000), "640" to JfTrickplay(640, 360, 10, 10, 250, 10_000))),
        )
        val s = JellyfinPlayback.trickplay(item, "m1", 300) { w, i -> "$w/$i" }!!
        assertEquals(320, s.width)
        assertEquals(listOf("320/0", "320/1", "320/2"), s.urls)
    }

    @Test fun `Emby gets H264 only for an HDR file on a TV without HDR`() {
        val hdr = JfMediaSource(streams = listOf(JfStream(type = "Video", codec = "hevc", videoRange = "HDR")))
        val sdr = JfMediaSource(streams = listOf(JfStream(type = "Video", codec = "hevc", videoRange = "SDR")))
        assertTrue(JellyfinPlayback.embySdrOnly(JfFlavour.EMBY, request, hdr).not()) // request supports HDR
        val sdrTv = request.copy(supportsHdr = false)
        assertTrue(JellyfinPlayback.embySdrOnly(JfFlavour.EMBY, sdrTv, hdr))
        assertFalse(JellyfinPlayback.embySdrOnly(JfFlavour.EMBY, sdrTv, sdr))
        assertFalse(JellyfinPlayback.embySdrOnly(JfFlavour.JELLYFIN, sdrTv, hdr))
        val direct = JellyfinPlayback.deviceProfile(sdrTv, JfFlavour.EMBY, sdrOnly = true).getValue("DirectPlayProfiles").jsonArray[0].jsonObject
        assertEquals("h264", direct.getValue("VideoCodec").jsonPrimitive.content)
    }

    @Test fun `only picture re-encodes are capped`() {
        fun src(url: String?, direct: Boolean = false) = JfMediaSource(transcodingUrl = url, supportsDirectStream = direct)
        assertTrue(JellyfinPlayback.reencodesVideo(src("/videos/1/master.m3u8?a=1&TranscodeReasons=AudioCodecNotSupported,VideoRangeTypeNotSupported")))
        assertFalse(JellyfinPlayback.reencodesVideo(src("/videos/1/master.m3u8?TranscodeReasons=AudioCodecNotSupported")))
        assertFalse(JellyfinPlayback.reencodesVideo(src("/videos/1/master.m3u8?TranscodeReasons=VideoCodecNotSupported", direct = true)))
        assertFalse(JellyfinPlayback.reencodesVideo(src(null)))
    }

    @Test fun `a saved sign-in the server refuses asks to sign in again, naming the server`() = runBlocking {
        val refusing = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(401).message("x")
                .body("".toResponseBody(null)).build()
        }.build()
        for (flavour in JfFlavour.entries) {
            val signedIn = JellyfinHttp(refusing, host, flavour, "http://192.168.1.20:8096/".toHttpUrl(), "tok", "u1", name = "Den")
            val e = try {
                signedIn.get("UserViews")
                null
            } catch (e: java.io.IOException) {
                e
            }
            assertTrue("$e", e is SignInExpiredException)
            assertTrue("$e", e!!.message!!.contains("${flavour.label} sign-in for \"Den\" has expired"))
        }
        // Before signing in, a 401 is a wrong password, not an expired sign-in.
        val signingIn = JellyfinHttp(refusing, host, JfFlavour.JELLYFIN, "http://192.168.1.20:8096/".toHttpUrl())
        val e = try {
            signingIn.post("Users/AuthenticateByName")
            null
        } catch (e: java.io.IOException) {
            e
        }
        assertTrue("$e", e is JfHttpException && e.code == 401)
    }

    private fun assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (e: ProviderException) {
            return
        }
        throw AssertionError("expected ProviderException")
    }

    @Test fun `TrueHD the output can't take asks for a same-language Dolby track, or for a conversion`() {
        val dolbyOut = request.copy(audioCodecs = setOf("aac", "ac3", "eac3"), audioPassthrough = setOf("ac3", "eac3"), audioAvoided = setOf("truehd"))
        val source = JfMediaSource(
            streams = listOf(
                JfStream(index = 0, type = "Video", codec = "hevc"),
                JfStream(index = 1, type = "Audio", codec = "truehd", language = "eng", isDefault = true),
                JfStream(index = 2, type = "Audio", codec = "ac3", language = "eng"),
            ),
        )
        assertEquals(2, JellyfinPlayback.audioStreamIndex(source, dolbyOut))
        val body = JellyfinPlayback.playbackInfoBody(dolbyOut, JfFlavour.JELLYFIN, "u1", 0, null, audioStreamIndex = 2)
        assertEquals("2", body.getValue("AudioStreamIndex").jsonPrimitive.content)
        assertFalse("AudioStreamIndex" in JellyfinPlayback.playbackInfoBody(dolbyOut, JfFlavour.JELLYFIN, "u1", 0, null))
        // No such track: the profile leaves TrueHD out, so the server converts the sound to a Dolby format.
        assertNull(JellyfinPlayback.audioStreamIndex(source.copy(streams = source.streams.take(2)), dolbyOut))
        val profile = JellyfinPlayback.deviceProfile(dolbyOut, JfFlavour.JELLYFIN)
        val direct = profile.getValue("DirectPlayProfiles").jsonArray[0].jsonObject.getValue("AudioCodec").jsonPrimitive.content
        assertFalse("truehd" in direct.split(','))
        val target = profile.getValue("TranscodingProfiles").jsonArray[0].jsonObject.getValue("AudioCodec").jsonPrimitive.content
        assertEquals("aac,ac3,eac3", target)
        // Nothing avoided: the default track is left to the server as before.
        assertNull(JellyfinPlayback.audioStreamIndex(source, request))
        // A track picked by hand is kept: the server converts its sound instead.
        assertNull(JellyfinPlayback.audioStreamIndex(source, dolbyOut.copy(audioPicked = true)))
    }
}
