// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.data.settings.PlayerSettings

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class StyledSubtitlesTest {

    @Test
    fun `libass draws ASS only when the setting is on and the library loaded`() {
        assertTrue(StyledSubtitles.use(asAuthored = true, libraryLoaded = true))
        assertFalse(StyledSubtitles.use(asAuthored = false, libraryLoaded = true))
        // A device where the native library can't load keeps the text path.
        assertFalse(StyledSubtitles.use(asAuthored = true, libraryLoaded = false))
    }

    @Test
    fun `drawing ASS as authored is the default`() {
        assertTrue(PlayerSettings().subtitleAssAsAuthored)
    }

    @Test
    fun `only ASS is left unparsed for libass`() {
        val parsers = StyledSubtitles.parsersExceptAss()
        fun format(mime: String) = Format.Builder().setSampleMimeType(mime).build()
        assertFalse(parsers.supportsFormat(format(MimeTypes.TEXT_SSA)))
        for (mime in listOf(MimeTypes.APPLICATION_SUBRIP, MimeTypes.TEXT_VTT, MimeTypes.APPLICATION_PGS, MimeTypes.APPLICATION_VOBSUB, MimeTypes.APPLICATION_DVBSUBS)) {
            assertTrue(mime, parsers.supportsFormat(format(mime)))
        }
    }
}
