// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme
import tv.halko.app.core.model.SourceId
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import java.util.zip.GZIPOutputStream

class IptvParsingTest {

    private val playlist = SourceId("m3u:test")

    @Test
    fun parsesExtendedM3u() {
        val m3u = """
            #EXTM3U url-tvg="http://epg.example/guide.xml.gz" catchup="shift" catchup-days="3"
            #EXTINF:-1 tvg-id="bbc1.uk" tvg-name="BBC One" tvg-logo="http://logo/bbc1.png" group-title="UK, Entertainment" tvg-chno="101",BBC One HD
            http://stream.example/bbc1.m3u8
            #EXTINF:-1 tvg-id="news" catchup="default" catchup-source="http://archive.example/news?start={utc}&dur={duration}" catchup-days="7",News, Live
            #EXTVLCOPT:http-user-agent=Foo
            http://stream.example/news.ts
            #EXTINF:-1,No Group Channel
            #EXTGRP:Misc
            http://stream.example/misc.ts
        """.trimIndent()

        val catalog = M3uParser.parse(m3u.reader().buffered(), playlist)

        assertEquals(listOf("http://epg.example/guide.xml.gz"), catalog.epgUrls)
        assertEquals(listOf("UK, Entertainment", M3uParser.UNGROUPED, "Misc"), catalog.groups.map { it.name })
        val bbc = catalog.channels[0]
        assertEquals("BBC One HD", bbc.name)
        assertEquals(101, bbc.number)
        assertEquals("bbc1.uk", bbc.epgId)
        assertEquals("shift", bbc.catchupMode) // inherited from the header
        assertEquals(3, bbc.catchupDays)
        val news = catalog.channels[1]
        assertEquals("News, Live", news.name) // comma inside the name, after the attributes
        assertEquals("default", news.catchupMode)
        assertEquals(7, news.catchupDays)
        assertEquals("Misc", catalog.groups.first { it.id == catalog.channels[2].groupId }.name)
    }

    private val guide = """
        <?xml version="1.0" encoding="UTF-8"?>
        <tv generator-info-name="test">
          <channel id="bbc1.uk"><display-name>BBC One</display-name><icon src="http://logo/bbc1.png"/></channel>
          <programme start="20261203180000 +0000" stop="20261203183000 +0000" channel="bbc1.uk">
            <title lang="en">News at Six</title>
            <desc lang="en">The headlines.</desc>
            <category lang="en">News</category>
            <episode-num system="xmltv_ns">2.4.0/1</episode-num>
          </programme>
          <programme start="20261203183000 +1100" stop="20261203190000 +1100" channel="bbc1.uk">
            <title>Local Time Show</title>
          </programme>
          <programme start="20261203190000" channel="bbc1.uk"><title>No Stop Time</title></programme>
          <programme start="bad" stop="20261203190000" channel="bbc1.uk"><title>Broken</title></programme>
        </tv>
    """.trimIndent()

    @Test
    fun streamsXmltvProgrammesAndChannelNames() {
        val programmes = ArrayList<Programme>()
        val names = HashMap<String, String>()
        XmltvParser.parse(guide.byteInputStream(), programmes::add) { id, name -> names[id] = name }

        assertEquals(mapOf("bbc1.uk" to "BBC One"), names)
        assertEquals(3, programmes.size) // the broken one is skipped
        val news = programmes[0]
        assertEquals("News at Six", news.title)
        assertEquals("The headlines.", news.description)
        assertEquals("News", news.category)
        assertEquals("S3 E5", news.episodeLabel)
        assertEquals(30 * 60_000L, news.endEpochMs - news.startEpochMs)
        // +1100 offset: 18:30 local is 07:30 UTC.
        assertEquals(XmltvParser.parseTime("20261203073000 +0000"), programmes[1].startEpochMs)
        assertEquals(60 * 60_000L, programmes[2].endEpochMs - programmes[2].startEpochMs)
    }

    @Test
    fun readsGzippedGuides() {
        val bytes = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(guide.toByteArray()) } }.toByteArray()
        var count = 0
        XmltvParser.parse(bytes.inputStream(), { count++ })
        assertEquals(3, count)
    }

    private fun programme(startMs: Long, minutes: Int) =
        Programme("c", startEpochMs = startMs, endEpochMs = startMs + minutes * 60_000L, title = "P")

    @Test
    fun xtreamCatchupUsesServerTimeZone() {
        val start = XmltvParser.parseTime("20261203180000 +0000")!!
        val url = Catchup.xtream("http://p.tv:8080/", "u", "pw", "123", programme(start, 45), ZoneId.of("Australia/Sydney"))
        // 18:00 UTC is 05:00 next day in Sydney (UTC+11 in December).
        assertEquals("http://p.tv:8080/timeshift/u/pw/45/2026-12-04:05-00/123.ts", url)
    }

    @Test
    fun catchupWindowRespectsDaysAndStart() {
        val now = XmltvParser.parseTime("20261203200000 +0000")!!
        val channel = Channel(playlist, "1", 1, "C", catchupDays = 1)
        assertTrue(Catchup.available(channel, programme(now - 3_600_000, 30), now))
        assertTrue(!Catchup.available(channel, programme(now + 60_000, 30), now)) // future
        assertTrue(!Catchup.available(channel, programme(now - 2 * 86_400_000L, 30), now)) // too old
        assertTrue(!Catchup.available(channel.copy(catchupDays = 0), programme(now - 60_000, 30), now))
    }

    @Test
    fun m3uCatchupModes() {
        val now = 1_800_000_000_000L
        val p = programme(1_799_996_400_000L, 60) // starts 1h before now
        val start = p.startEpochMs / 1000
        val base = Channel(playlist, "x", null, "C", catchupDays = 7, url = "http://s.tv/live/ch1/index.m3u8")

        assertEquals(
            "http://archive.example/news?start=$start&dur=3600",
            Catchup.m3u(base.copy(catchupMode = "default", catchupSource = "http://archive.example/news?start={utc}&dur={duration}"), p, now),
        )
        assertEquals(
            "http://s.tv/live/ch1/index.m3u8?utc=$start&lutc=${now / 1000}",
            Catchup.m3u(base.copy(catchupMode = "shift"), p, now),
        )
        assertEquals(
            "http://s.tv/live/ch1/index-$start-3600.m3u8",
            Catchup.m3u(base.copy(catchupMode = "flussonic"), p, now),
        )
        assertEquals(
            "http://s.tv/live/ch1/index.m3u8?archive=$start-3600",
            Catchup.m3u(base.copy(catchupMode = "append", catchupSource = "?archive=\${start}-{duration}"), p, now),
        )
        assertNull(Catchup.m3u(base.copy(url = null, catchupMode = "shift"), p, now))
    }

    @Test
    fun templateDateFormats() {
        val p = programme(XmltvParser.parseTime("20261203180500 +0000")!!, 30)
        assertEquals("2026-12-03/18:05", Catchup.fill("{utc:Y-m-d/H:M}", p, 0))
        assertEquals("20261203", Catchup.fill("{Y}{m}{d}", p, 0))
        assertEquals("30", Catchup.fill("{duration:60}", p, 0))
        assertEquals("2026-12-03 18:05", Catchup.fill("{utc:yyyy-MM-dd HH:mm}", p, 0))
    }

    @Test
    fun xtreamListsDecodeLooseTypes() {
        val json = """[{"num":1,"name":"Sky News","stream_type":"live","stream_id":42,"stream_icon":"","epg_channel_id":null,
            "category_id":"7","tv_archive":1,"tv_archive_duration":"5"}]"""
        val stream = XtreamJson.decodeFromString(ListSerializer(XcStream.serializer()), json).single()
        assertEquals("42", stream.streamId)
        assertEquals("1", stream.num)
        assertEquals("1", stream.tvArchive)
        assertNull(stream.epgChannelId)
        assertEquals("http://p.tv:8080", XtreamApi.normalizeServer("p.tv:8080/"))
        assertTrue(IptvHttp.redact("http://p.tv/live/user/secret/1.ts").contains("/live/***/***/"))
    }
}
