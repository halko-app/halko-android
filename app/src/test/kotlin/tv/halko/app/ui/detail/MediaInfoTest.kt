// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.detail

import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import tv.halko.app.core.model.AudioInfo
import tv.halko.app.core.model.SubtitleInfo
import tv.halko.app.core.model.languageName

/** A title page's media information: languages by name, each once, and formats as people know them. */
class MediaInfoTest {
    private val before = Locale.getDefault()

    @Before
    fun english() = Locale.setDefault(Locale.ENGLISH)

    @After
    fun restore() = Locale.setDefault(before)

    @Test
    fun `the same language several times is named once`() {
        val tracks = listOf(SubtitleInfo("en", "subrip"), SubtitleInfo("eng", "subrip"), SubtitleInfo("English", "srt"), SubtitleInfo("fr", "srt"))
        assertEquals(listOf("English, French · SRT"), subtitleLines(tracks))
    }

    @Test
    fun `each format, forced and external kind has its own line`() {
        val tracks = listOf(
            SubtitleInfo("en", "hdmv_pgs_subtitle"),
            SubtitleInfo("en", "hdmv_pgs_subtitle", forced = true),
            SubtitleInfo("en", "ass", external = true),
        )
        assertEquals(listOf("English · PGS", "English · PGS · Forced", "English · ASS · External"), subtitleLines(tracks))
    }

    @Test
    fun `a language the file doesn't say is unknown, and an odd one stays as written`() {
        assertEquals("Unknown", languageName(null))
        assertEquals("Unknown", languageName("und"))
        assertEquals("Français", languageName("Français"))
        assertEquals("qqq", languageName("qqq"))
    }

    @Test
    fun `the older three-letter codes are known`() {
        assertEquals(listOf("French, German, Chinese · SRT"), subtitleLines(listOf("fre", "ger", "fr", "chi").map { SubtitleInfo(it, "srt") }))
        assertEquals("English · Dolby TrueHD 7.1", AudioInfo("eng", "truehd", 8).label)
    }

    @Test
    fun `a codec's long name is not a track's title`() {
        assertEquals("English · Dolby Digital+ 5.1", AudioInfo("English", "eac3", 6, "ATSC A/52B (AC-3, E-AC-3)").label)
        assertEquals("English · Dolby Digital+ 7.1", AudioInfo("English", "eac3", 8, "Dolby Digital Plus / 7.1 / 48 kHz / 1024 kbps").label)
        assertEquals("Director's Commentary · Dolby Digital Stereo", AudioInfo("eng", "ac3", 2, "Director's Commentary / Dolby Digital / 2.0 / 48 kHz / 192 kbps").label)
        assertEquals("Commentary · AAC Stereo", AudioInfo("English", "aac", 2, "Commentary").label)
    }
}
