// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.AudioInfo
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.MediaVersion
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.TitleDetails
import tv.halko.app.core.model.VideoRange

class HeroFormattingTest {
    private fun item(type: MediaType, show: String? = null, season: Int? = null, episode: Int? = null) = MediaItem(
        ref = MediaRef(SourceId("s"), "1"), type = type, title = "T", year = 2021, contentRating = "M",
        runtimeMs = 134 * 60_000L, showTitle = show, seasonNumber = season, episodeNumber = episode,
    )

    @Test
    fun `eyebrow names the kind and studio`() {
        assertEquals("MOVIE · A24", item(MediaType.MOVIE).eyebrow(TitleDetails(studio = "A24")))
        assertEquals("TV SERIES", item(MediaType.SHOW).eyebrow(null))
        assertEquals("SEVERANCE · SEASON 2 · EPISODE 3", item(MediaType.EPISODE, "Severance", 2, 3).eyebrow(TitleDetails(studio = "Apple")))
    }

    @Test
    fun `badges list facts then the main file`() {
        val details = TitleDetails(
            versions = listOf(
                MediaVersion(width = 3840, height = 2160, videoRange = VideoRange.DOLBY_VISION, audio = listOf(AudioInfo(codec = "truehd", channels = 8))),
                MediaVersion(width = 1920, height = 1080),
            ),
        )
        assertEquals(
            listOf("2021", "M", "2h 14m", "4K", "Dolby Vision", "Dolby TrueHD 7.1", "2 versions"),
            heroBadges(item(MediaType.MOVIE), details).map { it.text },
        )
        assertEquals(listOf("2021", "M"), heroBadges(item(MediaType.SHOW), null).map { it.text })
        assertEquals(listOf("M"), heroBadges(item(MediaType.MOVIE), details).filterIsInstance<TitleFact.Rated>().map { it.text })
    }

    @Test
    fun `crew line joins directors and writers`() {
        assertEquals("Directed by A, B  ·  Written by C", TitleDetails(directors = listOf("A", "B", "X"), writers = listOf("C")).crewLine())
        assertNull(TitleDetails().crewLine())
    }
}
