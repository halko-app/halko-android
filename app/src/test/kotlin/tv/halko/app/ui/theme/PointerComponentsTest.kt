// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.theme

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * tv-material's own clickable components ignore a mouse, so a screen that uses one looks right with the remote and does
 * nothing on a click. Screens use TvSurface, TvButton, TvOutlinedButton, TvCard and the theme's ListItem instead.
 */
class PointerComponentsTest {
    private val components = "Button|OutlinedButton|IconButton|WideButton|Card|ListItem|DenseListItem"

    /** What [text] uses of tv-material that only a remote can click. */
    private fun remoteOnly(text: String): List<String> {
        if ("androidx.tv.material3" !in text) return emptyList()
        val named = Regex("""androidx\.tv\.material3\.($components)\b""").findAll(text).map { it.groupValues[1] }
        // A Surface is clickable only when it is given onClick, anywhere in its arguments.
        val surfaces = Regex("""(?<![A-Za-z])Surface\(""").findAll(text)
            .filter { Regex("""\bonClick\s*=""").containsMatchIn(arguments(text, it.range.last)) }
            .map { "Surface" }
        return (named + surfaces).toList()
    }

    /** The text between the bracket at [open] and the one that closes it. */
    private fun arguments(text: String, open: Int): String {
        var depth = 0
        for (i in open until text.length) {
            if (text[i] == '(') depth++
            if (text[i] == ')' && --depth == 0) return text.substring(open + 1, i)
        }
        return text.substring(open + 1)
    }

    @Test
    fun `screens use the components that answer a mouse`() {
        val found = File("src/main/kotlin").walkTopDown()
            .filter { it.extension == "kt" && it.parentFile.name != "theme" }
            .flatMap { file -> remoteOnly(file.readText()).map { "${file.name}: $it" } }
            .toList()
        // The media details card is there to be scrolled to: a click on it does nothing anyway.
        assertEquals(listOf("TvDetailExtras.kt: Card"), found)
    }

    @Test
    fun `the check sees each way of using one`() {
        val tv = "import androidx.tv.material3.Surface\n"
        assertEquals(listOf("Button"), remoteOnly("import androidx.tv.material3.Button\n"))
        assertEquals(listOf("Surface"), remoteOnly(tv + "Surface(onClick = {}) {}"))
        assertEquals(listOf("Surface"), remoteOnly(tv + "Surface(\n  shape = round(8),\n  onClick = { go() },\n) {}"))
        assertEquals(emptyList<String>(), remoteOnly(tv + "Surface(shape = round(8)) { Other(onClick = {}) }"))
        assertEquals(emptyList<String>(), remoteOnly(tv + "TvSurface(onClick = {}) {}"))
    }
}
