// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.Rating

class RatingMarkTest {
    @Test
    fun `services without a logo are named in words`() {
        val words = Rating.Source.entries.filter { ratingLogo(it) == null }.associateWith { ratingWord(it) }
        assertEquals(
            mapOf(
                Rating.Source.IMDB to "IMDb",
                Rating.Source.RT_CRITIC to "RT",
                Rating.Source.RT_AUDIENCE to "RT",
                Rating.Source.METACRITIC to "MC",
                Rating.Source.LETTERBOXD to "LB",
            ),
            words,
        )
    }
}
