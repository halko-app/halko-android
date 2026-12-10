// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.about

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticesTest {
    /** The groups of every library the app ships; test-only and build-only ones aren't distributed. */
    private fun shippedGroups(): List<String> {
        val notShipped = setOf("junit", "xmlpull", "net.sf.kxml", "org.xerial")
        return File("../gradle/libs.versions.toml").readLines()
            .mapNotNull { Regex("""module = "([^":]+):""").find(it)?.groupValues?.get(1) }
            .filter { it !in notShipped }
            .distinct()
    }

    @Test
    fun `every library the app ships has a notice`() {
        val covered = Notices.libraries.flatMap { it.groups }
        val missing = shippedGroups().filter { group -> covered.none { group == it || group.startsWith("$it.") } }
        assertEquals(emptyList<String>(), missing)
    }

    @Test
    fun `every licence named has its full text in the app`() {
        (Notices.libraries.map { it.licence } + Notices.APP_LICENCE).distinct().forEach { licence ->
            val file = File("src/main/assets/${licence.asset}")
            assertTrue("${licence.title}: ${licence.asset}", file.isFile && file.length() > 1000)
        }
    }

    @Test
    fun `the app's own notice gives the copyright, the address, no warranty and the right to share`() {
        val notice = Notices.ownNotice(additionalTerms = false)
        listOf(
            "Halko, copyright (C) 2026 OdinHex and the Halko contributors",
            "GNU General Public License, version 3 or later",
            "no warranty",
            "share and change it",
            "github.com/halko-app/halko-android",
        ).forEach { assertTrue(it, it in notice) }
        assertFalse("additional terms" in notice)
        assertTrue("version 3 or later, with additional terms" in Notices.ownNotice(additionalTerms = true))
    }

    @Test
    fun `additional terms in the app are the ones beside the licence, and the app shows their attribution`() {
        val beside = File("../ADDITIONAL-TERMS.txt")
        val inApp = File("src/main/assets/${Notices.Licence.ADDITIONAL.asset}")
        assertEquals(beside.exists(), inApp.exists())
        if (!beside.exists()) return
        assertEquals(beside.readText(), inApp.readText())
        // The indented lines are what the terms ask anyone sharing the app to keep showing.
        val attribution = beside.readLines().filter { it.startsWith("    ") }.map { it.trim().removePrefix("https://") }
        assertTrue(attribution.isNotEmpty())
        attribution.forEach { assertTrue(it, it in Notices.ownNotice(additionalTerms = true)) }
    }

    @Test
    fun `the additional terms are shown as running text that wraps to the screen`() {
        assertTrue(Notices.Licence.ADDITIONAL.prose)
        assertFalse(Notices.APP_LICENCE.prose)
        val text = "A title\n\nOne sentence that was\nwrapped by hand.\n\n    An address,\n    on its own lines\n"
        assertEquals(
            "A title\n\nOne sentence that was wrapped by hand.\n\n    An address,\n    on its own lines",
            Notices.reflow(text),
        )
    }

    @Test
    fun `every integration is credited and TMDB's notice is exact`() {
        val credited = Notices.credits.joinToString(" ") { it.name }
        listOf("Plex", "Silo", "Jellyfin", "Emby", "TMDB", "MDBList", "Trakt", "Simkl", "Overseerr", "Jellyseerr", "Xtream Codes")
            .forEach { assertTrue(it, it in credited) }
        assertEquals(
            "This product uses TMDB and the TMDB APIs but is not endorsed, certified, or otherwise approved by TMDB.",
            Notices.TMDB,
        )
    }

    @Test
    fun `streaming availability is credited to JustWatch`() {
        assertEquals("Where to watch information comes from JustWatch, through TMDB.", Notices.JUSTWATCH)
        assertTrue(Notices.credits.any { it.name == "JustWatch" })
        // The short form travels with every offer of a streaming service: title pages, "Play from…" and the
        // not-installed dialog.
        assertEquals("Streaming availability from JustWatch.", Notices.JUSTWATCH_SHORT)
    }

    @Test
    fun `the decoder libraries are listed under the licences of this build`() {
        assertEquals(Notices.Licence.LGPL3, Notices.libraries.first { it.name == "FFmpeg" }.licence)
        val listed = Notices.libraries.joinToString(" ") { it.name }
        listOf("dav1d", "Mbed TLS", "libass", "FreeType", "FriBidi", "HarfBuzz", "Fontconfig", "Expat", "libunibreak")
            .forEach { assertTrue(it, it in listed) }
    }

    @Test
    fun `licence text is read in paragraphs a remote can step through`() {
        val text = "Title\nsecond line\n\n\n" + (1..40).joinToString("\n") { "line $it" } + "\n\nEnd\n"
        val parts = Notices.paragraphs(text, maxLines = 15)
        assertEquals("Title\nsecond line", parts.first())
        assertEquals(listOf(2, 15, 15, 10, 1), parts.map { it.lines().size })
    }

    @Test
    fun `what leaves this device names every place Halko connects to`() {
        // A change here changes what Halko says it sends: the privacy notice on halko.tv/legal.html must change with it.
        assertEquals(
            listOf(
                "Your servers and playlists",
                "Plex's account service, if you add a Plex server",
                "TMDB, if you set it up",
                "MDBList, Trakt and Simkl, if you connect them",
                "Overseerr or Jellyseerr, if you add one",
                "halko.tv and GitHub",
                "Your TV's home screen and search",
                "Other apps",
            ),
            Notices.connections.map { it.who },
        )
        assertTrue(Notices.connections.all { it.what.endsWith(".") })
    }
}
