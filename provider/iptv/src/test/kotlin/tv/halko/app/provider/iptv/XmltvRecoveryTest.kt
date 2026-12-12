// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import tv.halko.app.core.model.Programme
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig
import java.io.IOException

/** A guide with a slip in it still gives every programme that can be read. */
class XmltvRecoveryTest {

    private fun programme(title: String, start: String) =
        """<programme start="$start" stop="20261203235900 +0000" channel="den.one"><title>$title</title></programme>"""

    private fun guide(vararg body: String) = """<?xml version="1.0" encoding="UTF-8"?>
        <tv>
          <channel id="den.one"><display-name>Den One</display-name></channel>
          ${body.joinToString("\n")}
        </tv>"""

    private fun titles(xml: String): List<String> = ArrayList<Programme>().also { out ->
        XmltvParser.parse(xml.byteInputStream(), out::add)
    }.map { it.title }

    @Test fun aBareAmpersandKeepsTheGuide() {
        val xml = guide(programme("News", "20261203180000 +0000"), programme("Fish & Chips", "20261203190000 +0000"))
        assertEquals(listOf("News", "Fish & Chips"), titles(xml))
    }

    @Test fun anUnknownEntityKeepsTheGuide() {
        val xml = guide(programme("Café&nbsp;Hour", "20261203180000 +0000"), programme("Late", "20261203190000 +0000"))
        assertEquals(2, titles(xml).size)
    }

    @Test fun aProgrammeThatCantBeReadIsSkippedAlone() {
        val broken = """<programme start="20261203190000 +0000" stop="20261203200000 +0000" channel="den.one">
            <title>Odd</title><desc>Text with <b>markup</b> inside</desc></programme>"""
        val xml = guide(programme("Before", "20261203180000 +0000"), broken, programme("After", "20261203200000 +0000"))
        assertEquals(listOf("Before", "After"), titles(xml))
    }

    @Test fun aGuideCutShortIsAnError() {
        val xml = guide(programme("News", "20261203180000 +0000")).substringBefore("</tv>")
        assertThrows(IOException::class.java) { titles(xml) }
    }

    private fun source(guides: Map<String, String>): M3uSource {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = guides[request.url.encodedPath] ?: ""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(if (body.isEmpty()) 404 else 200).message("OK")
                .body(body.toResponseBody("application/xml".toMediaType())).build()
        }.build()
        val config = SourceConfig(
            SourceId("m3u:test"), "m3u", "Den",
            mapOf(M3uKeys.URL to "http://192.168.1.20/list.m3u", M3uKeys.EPG_URL to "http://192.168.1.20/a.xml,http://192.168.1.20/b.xml"),
        )
        return M3uSource(config, IptvHttp(client, null))
    }

    @Test fun aBrokenFirstGuideDoesNotStopTheSecond() = runTest {
        val good = guide(programme("Second guide", "20261203180000 +0000"))
        val src = source(mapOf("/a.xml" to "<tv><programme start=", "/b.xml" to good))
        val out = ArrayList<Programme>()
        src.loadEpg(out::add) { _, _ -> }
        assertEquals(listOf("Second guide"), out.map { it.title })
    }

    @Test fun aFailureInTheAppStopsTheImport() {
        val src = source(mapOf("/a.xml" to guide(programme("One", "20261203180000 +0000")), "/b.xml" to guide(programme("Two", "20261203180000 +0000"))))
        var calls = 0
        assertThrows(IllegalStateException::class.java) {
            runBlocking { src.loadEpg({ calls++; error("disk full") }) { _, _ -> } }
        }
        assertEquals(1, calls)
    }

    @Test fun anErrorPageIsNotAGuide() {
        assertThrows(IOException::class.java) { titles("<html><body>Account expired</body></html>") }
    }

    @Test fun anImpossibleOffsetSkipsOnlyItsProgramme() {
        val odd = """<programme start="20261203190000 +2500" stop="20261203200000 +0000" channel="den.one"><title>Odd</title></programme>"""
        val oddStop = """<programme start="20261203190000 +0000" stop="20261203193000 +2500" channel="den.one"><title>Odd stop</title></programme>"""
        assertEquals(listOf("Before", "After"), titles(guide(programme("Before", "20261203180000 +0000"), odd, oddStop, programme("After", "20261203200000 +0000"))))
    }

    @Test fun aProgrammeWithoutAStopEndsWhenTheNextBegins() {
        val news = """<programme start="20261203180000 +0000" channel="den.one"><title>News</title></programme>"""
        val sport = """<programme start="20261203183000 +0000" stop="20261203190000 +0000" channel="den.one"><title>Sport</title></programme>"""
        val late = """<programme start="20261203200000 +0000" channel="den.one"><title>Late</title></programme>"""
        val out = ArrayList<Programme>().also { XmltvParser.parse(guide(news, sport, late).byteInputStream(), it::add) }
        val byTitle = out.associateBy { it.title }
        assertEquals(byTitle.getValue("Sport").startEpochMs, byTitle.getValue("News").endEpochMs)
        // The last one has nothing after it: an hour.
        assertEquals(60 * 60_000L, byTitle.getValue("Late").endEpochMs - byTitle.getValue("Late").startEpochMs)
    }

    @Test fun aGuideThatFailsPartWayIsDropped() = runTest {
        val cut = guide(programme("Old News", "20261203180000 +0000")).substringBefore("</tv>")
        val src = source(mapOf("/a.xml" to cut, "/b.xml" to guide(programme("Correct News", "20261203180000 +0000"))))
        val events = ArrayList<String>()
        src.loadEpg({ events += it.title }, { kept -> events += if (kept) "keep" else "drop" })
        assertEquals(listOf("Old News", "drop", "Correct News", "keep"), events)
    }
}
