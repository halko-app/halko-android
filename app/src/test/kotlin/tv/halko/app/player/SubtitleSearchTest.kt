// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import tv.halko.app.provider.SubtitleResult
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class SubtitleSearchTest {
    @Test
    fun deviceLanguageComesFirstWithoutRepeats() {
        val languages = SubtitleSearch.languagesFor(Locale.forLanguageTag("fr-CA"))
        assertEquals(listOf("fr", "en", "es"), languages.take(3))
        assertEquals(languages.distinct(), languages)
    }

    @Test
    fun detailsNameProviderFormatAndDownloads() {
        val r = SubtitleResult("1", "subsource", "en", "Film.1080p", format = "srt", downloads = 1204, hearingImpaired = true)
        Locale.setDefault(Locale.UK)
        assertEquals("Subsource · SRT · 1,204 downloads · Hearing impaired", details(r))
    }
}
