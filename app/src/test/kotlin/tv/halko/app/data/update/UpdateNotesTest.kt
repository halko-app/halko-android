// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateNotesTest {
    @Test
    fun releaseMarkdownBecomesPlainText() {
        val body = """
            A short summary that is
            wrapped over two lines.

            **Install:** download `halko-1.0.0.apk` (works on every device), or the smaller file
            for your processor.

            ## New

            - **Alerts:** Halko tells you when a title
              comes out. See [the help](https://example.com/help).
            * A second point with `code`.

            ### Fixed
            1. Numbered points stay numbered.
        """.trimIndent()

        assertEquals(
            """
            A short summary that is wrapped over two lines.

            New
            • Alerts: Halko tells you when a title comes out. See the help.
            • A second point with code.

            Fixed
            1. Numbered points stay numbered.
            """.trimIndent(),
            UpdateNotes.plain(body),
        )
    }

    @Test
    fun plainTextIsLeftAlone() {
        assertEquals("Bug fixes.", UpdateNotes.plain("Bug fixes.\r\n"))
        assertEquals("", UpdateNotes.plain(""))
    }

    @Test
    fun aRuleEndsAParagraphAndTextUnderAHeadingKeepsItsOwnLine() {
        val body = """
            Draft line.

            ---

            ## Known issues
            Live channels may take a moment
            to start.
        """.trimIndent()

        assertEquals("Draft line.\n\nKnown issues\nLive channels may take a moment to start.", UpdateNotes.plain(body))
    }

    @Test
    fun onlyTheInstallParagraphIsLeftOutWhereverItSits() {
        val body = """
            Summary.
            **Install:** download the file
            for your processor.
            - **Fix:** something.
        """.trimIndent()

        assertEquals("Summary.\n\n• Fix: something.", UpdateNotes.plain(body))
    }

    @Test
    fun imagesAutolinksAndClosingHashesLoseTheirMarks() {
        val body = """
            ## New ##
            ![The new menu](menu.png) See <https://example.com/help>.
        """.trimIndent()

        assertEquals("New\nThe new menu See https://example.com/help.", UpdateNotes.plain(body))
    }

    @Test
    fun `very long notes are cut to the limit, before and after cleaning`() {
        val long = "## Fixes\n" + "- A fix.\n".repeat(100_000)
        val short = UpdateNotes.plainShort(long)
        assertEquals(true, short.length <= UpdateSources.MAX_NOTES_CHARS)
        assertEquals(UpdateNotes.plain(long).take(UpdateSources.MAX_NOTES_CHARS), short)
    }

    @Test
    fun `the raw notes are cut before long image addresses are stripped`() {
        val limit = UpdateSources.MAX_NOTES_CHARS
        val body = "![Menu](https://example.com/${"a".repeat(500)})\n".repeat(limit / 4)
        assertTrue(UpdateNotes.plain(body).length >= limit)
        assertTrue(UpdateNotes.plainShort(body).length < limit)
        assertEquals(UpdateNotes.plain(body.take(limit * 2)).take(limit), UpdateNotes.plainShort(body))
    }
}
