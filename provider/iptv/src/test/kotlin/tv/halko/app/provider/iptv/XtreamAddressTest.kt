// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig
import java.time.ZoneOffset

/** A user name or password with characters that mean something in an address still reaches the server whole. */
class XtreamAddressTest {
    private val config = SourceConfig(
        SourceId("xtream:test"), "xtream", "Den",
        mapOf(
            XtreamKeys.SERVER to "http://192.168.1.20:8080",
            XtreamKeys.USERNAME to "den user",
            XtreamKeys.PASSWORD to "p#ss?w/rd%1",
        ),
    )
    private val source = XtreamSource(config, IptvHttp(OkHttpClient(), null))
    private val channel = Channel(SourceId("xtream:test"), "123", number = 1, name = "Den One")

    @Test fun liveAddressesEncodeTheSignIn() {
        assertEquals("http://192.168.1.20:8080/live/den%20user/p%23ss%3Fw%2Frd%251/123.ts", source.liveUrl(channel))
    }

    @Test fun catchupAddressesEncodeTheSignIn() {
        val start = XmltvParser.parseTime("20261203180000 +0000")!!
        val url = Catchup.xtream(
            "http://192.168.1.20:8080", "den user", "p#ss?w/rd%1", "123",
            Programme("c", startEpochMs = start, endEpochMs = start + 30 * 60_000L, title = "P"), ZoneOffset.UTC,
        )
        assertEquals("http://192.168.1.20:8080/timeshift/den%20user/p%23ss%3Fw%2Frd%251/30/2026-12-03:18-00/123.ts", url)
    }

    @Test fun plainSignInsAreUnchanged() {
        val plain = XtreamSource(config.copy(values = config.values + (XtreamKeys.USERNAME to "den") + (XtreamKeys.PASSWORD to "secret")), IptvHttp(OkHttpClient(), null))
        assertEquals("http://192.168.1.20:8080/live/den/secret/123.ts", plain.liveUrl(channel))
    }
}
