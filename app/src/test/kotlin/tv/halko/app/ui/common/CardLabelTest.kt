// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState

class CardLabelTest {
    private fun film(
        title: String = "Trinity",
        year: Int? = 2026,
        state: WatchState = WatchState(),
        rating: String? = null,
    ) = MediaItem(MediaRef(SourceId("den"), "1"), MediaType.MOVIE, title, year = year, watchState = state, contentRating = rating)

    @Test
    fun aFilmNamesItsYear() {
        assertEquals("Trinity, 2026", film().cardLabel())
    }

    @Test
    fun theYearIsNotRepeatedWhenTheNameHasIt() {
        assertEquals("Trinity (2026)", film(title = "Trinity (2026)").cardLabel())
    }

    @Test
    fun aWatchedFilmSaysSo() {
        assertEquals("Trinity, 2026, rated TV-14, watched", film(state = WatchState(watched = true), rating = "TV-14").cardLabel())
    }

    @Test
    fun aRatingIsSpokenTidily() {
        assertEquals("Trinity, 2026, rated MA 15+", film(rating = "au/MA15+").cardLabel())
    }

    @Test
    fun noRatingMeansNothingIsSaid() {
        assertEquals("Trinity, 2026", film(rating = "Not Rated").cardLabel())
    }

    @Test
    fun aFilmPartWayThroughSaysHowFar() {
        assertEquals("Trinity, 2026, 40 percent watched", film(state = WatchState(positionMs = 4_000, durationMs = 10_000)).cardLabel())
    }

    @Test
    fun anEpisodeNamesItsShowSeasonAndEpisode() {
        val episode = MediaItem(
            MediaRef(SourceId("den"), "2"), MediaType.EPISODE, "The Letter",
            showTitle = "Harbour", seasonNumber = 2, episodeNumber = 5,
        )
        assertEquals("Harbour, season 2, episode 5, The Letter", episode.cardLabel())
    }

    @Test
    fun aShowCountsItsUnwatchedEpisodes() {
        val show = MediaItem(MediaRef(SourceId("den"), "3"), MediaType.SHOW, "Harbour", year = 2024, unwatchedCount = 3)
        assertEquals("Harbour, 2024, 3 unwatched episodes", show.cardLabel())
        assertEquals("Harbour, 2024, 1 unwatched episode", show.copy(unwatchedCount = 1).cardLabel())
    }

    @Test
    fun noProgressAddsNothing() {
        assertEquals("Trinity", film(year = null, state = WatchState(positionMs = 0, durationMs = 10_000)).cardLabel())
    }
}
