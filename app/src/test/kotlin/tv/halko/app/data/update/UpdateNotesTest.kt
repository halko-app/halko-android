// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.update

import org.junit.Assert.assertEquals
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
}
