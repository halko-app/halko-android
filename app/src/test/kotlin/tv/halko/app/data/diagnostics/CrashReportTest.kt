// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.diagnostics

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportTest {

    @Test
    fun addressesHostsAndSecretsAreRemoved() {
        val text = "failed http://192.168.1.20:8096/Items?api_key=abc123 for den@example.com host \"media.example.net\" " +
            "token=SECRETVALUE and nas.local:32400 password: hunter2 Authorization Bearer xyz"
        val clean = CrashScrubber.scrub(text)
        listOf("192.168.1.20", "8096", "abc123", "den@example.com", "media.example.net", "SECRETVALUE", "nas.local", "hunter2", "xyz")
            .forEach { assertFalse("$it should be gone: $clean", clean.contains(it)) }
        assertTrue(clean.contains("<address>"))
    }

    @Test
    fun longRandomLookingValuesAreRemoved() {
        val clean = CrashScrubber.scrub("value A1b2C3d4E5f6G7h8I9j0K1l2M3n4O5p6Q7r8")
        assertFalse(clean.contains("A1b2C3d4E5f6G7h8I9j0K1l2M3n4O5p6Q7r8"))
    }

    @Test
    fun ordinaryTextIsKept() {
        assertEquals("NullPointerException in HomeViewModel.load", CrashScrubber.scrub("NullPointerException in HomeViewModel.load"))
    }

    @Test
    fun theReportCarriesTheVersionAndTheTraceButNoPrivateDetails() {
        val error = IllegalStateException("could not reach http://192.168.1.20:32400/library")
        val text = CrashReporter.format("Halko 0.8.0-beta.1 (code 1)", "main", error, 0L)
        assertTrue(text.contains("Halko 0.8.0-beta.1"))
        assertTrue(text.contains("IllegalStateException"))
        assertTrue(text.contains("CrashReportTest"))
        assertFalse(text.contains("192.168.1.20"))
    }

    @Test
    fun aReportCanBeRecordedReadAndCleared() {
        val dir = Files.createTempDirectory("crash").toFile()
        val reporter = CrashReporter(File(dir, "diagnostics/last-crash.txt"))
        assertNull(reporter.last())
        reporter.record("info", "main", RuntimeException("boom"))
        assertTrue(reporter.last()!!.contains("boom"))
        reporter.clear()
        assertNull(reporter.last())
        dir.deleteRecursively()
    }

    @Test
    fun aVeryLongTraceIsCut() {
        val deep = (1..400).fold<Int, Throwable>(RuntimeException("root")) { cause, i -> RuntimeException("level $i", cause) }
        assertTrue(CrashReporter.format("info", "main", deep, 0L).length <= 6000)
    }
}
