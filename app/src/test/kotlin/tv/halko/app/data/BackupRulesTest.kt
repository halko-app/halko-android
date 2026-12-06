// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * What Android may copy off the device. Only files named here leave it, so a new database or preference file stays
 * behind until someone has checked it holds no stream addresses or access tokens.
 */
class BackupRulesTest {
    private val allowed = setOf(
        "file:datastore/halko.preferences_pb", // settings; saved sign-ins in it are encrypted with a device key
        "file:online-lists/", // lists the viewer uploaded
        "database:history.db",
        "database:history.db-journal",
        "database:history.db-wal",
        "sharedpref:library_sort.xml",
        "sharedpref:library_filters.xml",
        "sharedpref:track_memory.xml",
    )

    private fun parse(path: String): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/$path")).documentElement

    private fun Element.children(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private fun Element.included(): Set<String> {
        assertTrue("only includes: anything unnamed is left out", children().all { it.tagName == "include" })
        return children().map { "${it.getAttribute("domain")}:${it.getAttribute("path")}" }.toSet()
    }

    @Test
    fun `Android 11 and older back up only the allowed files`() {
        assertEquals(allowed, parse("res/xml/backup_rules.xml").included())
    }

    @Test
    fun `Android 12 and newer back up and transfer only the allowed files`() {
        val sections = parse("res/xml/data_extraction_rules.xml").children().associateBy { it.tagName }
        assertEquals(setOf("cloud-backup", "device-transfer"), sections.keys)
        sections.values.forEach { assertEquals(it.tagName, allowed, it.included()) }
    }

    @Test
    fun `the manifest uses both sets of rules`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue("android:fullBackupContent=\"@xml/backup_rules\"" in manifest)
        assertTrue("android:dataExtractionRules=\"@xml/data_extraction_rules\"" in manifest)
    }
}
