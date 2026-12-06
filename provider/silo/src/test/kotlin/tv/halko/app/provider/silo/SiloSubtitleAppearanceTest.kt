// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.provider.SubtitleAppearance

class SiloSubtitleAppearanceTest {
    @Test
    fun readsTheEffectiveValue() {
        val body = """{"key":"subtitle_appearance","profile_id":"1","global_value":"{\"fontSize\":\"large\"}","device_value":"{\"fontSize\":\"xxlarge\"}","effective_value":"{\"fontSize\":\"xxlarge\",\"position\":\"top\"}","has_device_override":true}"""
        val value = SiloJson.decodeFromString(EffectiveSubtitleAppearance.serializer(), body).effectiveValue
        val a = SiloAppearance.parse(value)!!.toAppearance()
        assertEquals(0.08f, a.textSize)
        assertEquals(SubtitleAppearance.Position.TOP, a.position)
        // Silo's defaults fill the rest: white text on a 75% black box.
        assertEquals(0xFFFFFFFF.toInt(), a.textColour)
        assertEquals(0xBF000000.toInt(), a.backgroundColour)
        assertEquals(SubtitleAppearance.Edge.NONE, a.edge)
    }

    @Test
    fun mapsStylesWithoutABox() {
        val a = SiloAppearance.parse("""{"backgroundStyle":"outline","textOutlineColor":"#112233","fontColor":"#ffe14d","textOpacity":50,"fontFamily":"serif"}""")!!.toAppearance()
        assertEquals(0, a.backgroundColour)
        assertEquals(SubtitleAppearance.Edge.OUTLINE, a.edge)
        assertEquals(0xFF112233.toInt(), a.edgeColour)
        assertEquals(0x80FFE14D.toInt(), a.textColour)
        assertEquals("serif", a.fontFamily)
        assertEquals(SubtitleAppearance.Edge.DROP_SHADOW, SiloAppearance.parse("""{"backgroundStyle":"shadow"}""")!!.toAppearance().edge)
    }

    @Test
    fun nothingSetMeansHalkosOwnStyle() {
        assertNull(SiloAppearance.parse(""))
        assertNull(SiloAppearance.parse("not json"))
    }

    @Test
    fun `reads the title's resolved subtitle choice, and none when the server sends nothing`() {
        fun preference(extra: String) = SiloPlaybackRequests.subtitlePreference(
            SiloJson.decodeFromString(CatalogItem.serializer(), """{"content_id":"movie:x","type":"movie"$extra}"""),
        )
        org.junit.Assert.assertNull(preference(""))
        val read = preference(
            ""","effective_subtitle_language":"fr","effective_subtitle_mode":"default","effective_show_forced_subtitles":false,
               "effective_subtitle_track_signature":{"source":"embedded","language":"fre","label":"SDH","hearing_impaired":true}""",
        )!!
        org.junit.Assert.assertEquals(tv.halko.app.provider.SubtitlePreference.Mode.AUTO, read.mode)
        org.junit.Assert.assertEquals("fr", read.language)
        org.junit.Assert.assertEquals(false, read.showForced)
        org.junit.Assert.assertEquals(true, read.lastTrack?.hearingImpaired)
    }
}
