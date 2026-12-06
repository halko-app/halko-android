// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import org.junit.Assert.assertSame
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.catalog.MergedTitle

class CombinedTitleTest {
    @Test
    fun aTitleOnOneServerIsNotCopied() {
        val item = MediaItem(MediaRef(SourceId("a"), "1"), MediaType.MOVIE, "Film", genres = listOf("Drama"))
        assertSame(item, LibraryViewModel.combined(MergedTitle(item, listOf(item))))
    }
}
