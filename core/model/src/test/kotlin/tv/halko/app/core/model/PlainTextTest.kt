// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PlainTextTest {
    @Test fun `named entities become the characters they stand for`() {
        assertEquals("Salt & pepper", plainText("Salt &amp; pepper"))
        assertEquals("\"Go\" <now> it's", plainText("&quot;Go&quot; &lt;now&gt; it&apos;s"))
        assertEquals("a b… – —", plainText("a&nbsp;b&hellip; &ndash; &mdash;"))
        assertEquals("‘x’ “y”", plainText("&lsquo;x&rsquo; &ldquo;y&rdquo;"))
    }

    @Test fun `numbered entities too, in decimal and hex`() {
        assertEquals("it's", plainText("it&#39;s"))
        assertEquals("it's", plainText("it&#x27;s"))
        assertEquals("€5 m", plainText("&#x20AC;5&#x202F;m"))
        assertEquals("😀", plainText("&#128512;"))
    }

    @Test fun `text that only looks like an entity is left alone`() {
        for (s in listOf("R&B", "Q&A; then more", "A & B;", "&unknown;", "&#;", "&#x;", "&#xZZ;", "&#1114112;", "&#xD800;", "&#0;", "&amp", "&")) {
            assertEquals(s, plainText(s))
        }
    }

    @Test fun `each entity is read once`() = assertEquals("&lt;b&gt;", plainText("&amp;lt;b&amp;gt;"))

    @Test fun `ordinary text comes back as it was`() {
        val s = "Nothing to change here."
        assertSame(s, plainText(s))
        assertEquals("", plainText(""))
        assertNull(plainText(null))
    }
}
