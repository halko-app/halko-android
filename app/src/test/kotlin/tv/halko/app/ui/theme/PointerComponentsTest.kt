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
    @Test
    fun `screens use the components that answer a mouse`() {
        val bare = Regex("""androidx\.tv\.material3\.(Button|OutlinedButton|IconButton|WideButton|ListItem|DenseListItem)\b""")
        val bareSurface = Regex("""(?<!Tv)\bSurface\(\s*onClick\b""")
        val found = File("src/main/kotlin").walkTopDown()
            .filter { it.extension == "kt" && it.parentFile.name != "theme" }
            .flatMap { file ->
                val text = file.readText()
                val hits = bare.findAll(text).map { it.value } +
                    if ("androidx.tv.material3" in text) bareSurface.findAll(text).map { "Surface(onClick" } else emptySequence()
                hits.map { "${file.name}: $it" }
            }
            .toList()
        assertEquals(emptyList<String>(), found)
    }
}
