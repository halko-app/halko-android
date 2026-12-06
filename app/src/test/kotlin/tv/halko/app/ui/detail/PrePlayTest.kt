// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.AudioInfo
import tv.halko.app.core.model.MediaVersion
import tv.halko.app.core.model.SubtitleInfo
import tv.halko.app.core.model.TitleDetails
import tv.halko.app.core.model.VideoRange
import tv.halko.app.player.PlayOptions

class PrePlayTest {
    private val uhd = MediaVersion(
        label = "Director's Cut", width = 3840, height = 2160, videoRange = VideoRange.DOLBY_VISION,
        audio = listOf(AudioInfo("eng", "truehd", 8), AudioInfo("eng", "ac3", 2, "Commentary")),
        subtitles = listOf(SubtitleInfo("English", "srt"), SubtitleInfo("French", "pgs")),
    )
    private val hd = MediaVersion(width = 1920, height = 1080, audio = listOf(AudioInfo("eng", "aac", 2)))

    @Test
    fun `menus appear only when there is a choice`() {
        assertEquals(listOf("Quality"), prePlayMenus(TitleDetails(versions = listOf(hd)), PlayOptions()).map { it.title })
        assertEquals(
            listOf("Version", "Audio", "Subtitles", "Quality"),
            prePlayMenus(TitleDetails(versions = listOf(uhd, hd)), PlayOptions()).map { it.title },
        )
    }

    @Test
    fun `picking another version resets track choices`() {
        val menus = prePlayMenus(TitleDetails(versions = listOf(uhd, hd)), PlayOptions(audio = 1, audioLanguage = "eng", subtitlesOff = true))
        val picked = menus.first { it.title == "Version" }.choices[1].apply(PlayOptions(audio = 1, audioLanguage = "eng"))
        assertEquals(1, picked.version)
        assertNull(picked.audio)
        assertNull(picked.audioLanguage)
    }

    @Test
    fun `audio and subtitle choices carry index and language`() {
        val menus = prePlayMenus(TitleDetails(versions = listOf(uhd)), PlayOptions()).associateBy { it.title }
        val audio = menus.getValue("Audio").choices[2].apply(PlayOptions())
        assertEquals(1, audio.audio)
        assertEquals("eng", audio.audioLanguage)
        val off = menus.getValue("Subtitles").choices[1].apply(PlayOptions(subtitle = 0))
        assertTrue(off.subtitlesOff)
        assertNull(off.subtitle)
        assertEquals("Automatic", menus.getValue("Subtitles").current)
    }

    @Test
    fun `version labels describe the file`() {
        assertEquals("Director's Cut · 4K Dolby Vision · Dolby TrueHD 7.1", versionLabel(uhd, 0))
        assertEquals("Version 3", versionLabel(MediaVersion(), 2))
    }

    @Test
    fun `quality label falls back to megabits`() {
        assertEquals("Original", PlayOptions.qualityLabel(null))
        assertEquals("8 Mbps · 1080p", PlayOptions.qualityLabel(8_000))
        assertEquals("3 Mbps", PlayOptions.qualityLabel(3_000))
    }
}
