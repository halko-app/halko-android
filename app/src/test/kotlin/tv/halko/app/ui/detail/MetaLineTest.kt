// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

/** The line under a title's name shows its rating as it is properly written, and nothing for "not rated". */
class MetaLineTest {
    private fun film(rated: String?) = MediaItem(
        ref = MediaRef(SourceId("den"), "f"),
        type = MediaType.MOVIE,
        title = "Film",
        year = 2019,
        contentRating = rated,
    )

    @Test
    fun `a rating is written the way its board writes it`() {
        assertEquals("2019  ·  MA 15+", film("au/MA15+").metaLine())
    }

    @Test
    fun `not rated shows no rating`() {
        assertEquals("2019", film("Not Rated").metaLine())
        assertEquals("2019", film(null).metaLine())
    }
}
