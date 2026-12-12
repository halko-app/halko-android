// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTest {
    @Test
    fun externalIdsMatchOnAnySharedId() {
        assertTrue(ExternalIds(imdb = "tt1", tmdb = 5).matches(ExternalIds(tmdb = 5)))
        assertFalse(ExternalIds(imdb = "tt1").matches(ExternalIds(imdb = "tt2")))
        assertFalse(ExternalIds().matches(ExternalIds()))
    }

    @Test
    fun watchProgressIsClampedAndNullWithoutDuration() {
        assertEquals(0.5f, WatchState(positionMs = 50, durationMs = 100).progress)
        assertEquals(1f, WatchState(positionMs = 150, durationMs = 100).progress)
        assertNull(WatchState(positionMs = 10).progress)
    }

    @Test
    fun programmeLiveWindowIsHalfOpen() {
        val p = Programme("ch", startEpochMs = 100, endEpochMs = 200, title = "x")
        assertTrue(p.isLiveAt(100))
        assertFalse(p.isLiveAt(200))
    }
}

class DetailsTest {
    @Test
    fun ratingsDisplayInTheirOwnScale() {
        assertEquals("7.8", Rating(Rating.Source.IMDB, 7.8f).display)
        assertEquals("91%", Rating(Rating.Source.RT_CRITIC, 91f).display)
        assertTrue(Rating(Rating.Source.RT_CRITIC, 60f).fresh)
        assertFalse(Rating(Rating.Source.RT_CRITIC, 59f).fresh)
    }

    @Test
    fun resolutionAndAudioLabels() {
        assertEquals("4K", MediaVersion(width = 3840, height = 1600).resolutionLabel)
        assertEquals("1080p", MediaVersion(width = 1920, height = 800).resolutionLabel)
        assertEquals("English · Dolby Digital+ 5.1", AudioInfo(language = "English", codec = "eac3", channels = 6).label)
    }

    @Test
    fun extraKindsReadAsLabels() {
        org.junit.Assert.assertEquals("Behind the scenes", extraKindLabel("behindTheScenes"))
        org.junit.Assert.assertEquals("Deleted scene", extraKindLabel("deleted_scene"))
        org.junit.Assert.assertEquals("Featurette", extraKindLabel("featurette"))
        org.junit.Assert.assertEquals("Scene", extraKindLabel("sceneOrSample"))
        org.junit.Assert.assertNull(extraKindLabel(""))
    }

    @Test
    fun badgesReadShort() {
        org.junit.Assert.assertEquals("DV", hdrBadge("Dolby Vision"))
        org.junit.Assert.assertEquals("HDR10+", hdrBadge("HDR10+"))
        org.junit.Assert.assertEquals("HDR10", hdrBadge("smpte2084"))
        org.junit.Assert.assertEquals("HLG", hdrBadge("HLG"))
        org.junit.Assert.assertNull(hdrBadge("SDR"))
        org.junit.Assert.assertEquals("Atmos", audioBadge("TrueHD Atmos", "7.1"))
        org.junit.Assert.assertEquals("DTS:X", audioBadge("DTS:X"))
        org.junit.Assert.assertEquals("TrueHD 7.1", audioBadge("truehd", "8"))
        org.junit.Assert.assertEquals("DD+ 5.1", audioBadge("eac3", "5.1"))
        org.junit.Assert.assertEquals("AAC Stereo", audioBadge("aac", "2"))
        org.junit.Assert.assertNull(audioBadge(null))
    }

    @Test
    fun resolutionsReadAsShortBadges() {
        org.junit.Assert.assertEquals("4K", resolutionBadge("2160p"))
        org.junit.Assert.assertEquals("4K", resolutionBadge("4K"))
        org.junit.Assert.assertEquals("FHD", resolutionBadge("1080p"))
        org.junit.Assert.assertEquals("FHD", resolutionBadge("1080i"))
        org.junit.Assert.assertEquals("HD", resolutionBadge("720p"))
        org.junit.Assert.assertEquals("SD", resolutionBadge("480p"))
        org.junit.Assert.assertEquals("SD", resolutionBadge("576"))
        org.junit.Assert.assertEquals("SD", resolutionBadge("SD"))
        org.junit.Assert.assertNull(resolutionBadge(""))
    }

    @Test
    fun cardTitlesDropARepeatedYear() {
        org.junit.Assert.assertEquals("Trinity", titleWithoutYear("Trinity (2026)", 2026))
        org.junit.Assert.assertEquals("Doctor Who (2005)", titleWithoutYear("Doctor Who (2005)", 2023))
        org.junit.Assert.assertEquals("Winter (2026)", titleWithoutYear("Winter (2026)", null))
        org.junit.Assert.assertEquals("(2026)", titleWithoutYear("(2026)", 2026))
    }

    @Test
    fun showStatusReadsAsALabel() {
        org.junit.Assert.assertEquals("Returning", showStatusLabel("returning"))
        org.junit.Assert.assertEquals("In production", showStatusLabel("in_production"))
        org.junit.Assert.assertEquals("Cancelled", showStatusLabel("Canceled"))
        org.junit.Assert.assertNull(showStatusLabel(" "))
    }

    @Test
    fun placeholderIdsAreEmptyAndNeverMatch() {
        val ids = ExternalIds(imdb = "  ", tmdb = 0, tvdb = 0)
        assertTrue(ids.isEmpty)
        assertFalse(ids.matches(ids.copy()))
        assertFalse(ids.copy(tvdb = 7).isEmpty)
        assertTrue(ids.copy(tvdb = 7).matches(ExternalIds(tvdb = 7)))
    }

    @Test
    fun `a negative id is no id`() {
        org.junit.Assert.assertFalse(ExternalIds(tmdb = -1).matches(ExternalIds(tmdb = -1)))
        org.junit.Assert.assertTrue(ExternalIds(tmdb = -1).isEmpty)
    }
}
