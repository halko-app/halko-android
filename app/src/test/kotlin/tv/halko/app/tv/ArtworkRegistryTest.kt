// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArtworkRegistryTest {
    @get:Rule val folder = TemporaryFolder()

    private val url = "http://192.168.1.20:8096/poster.jpg"

    @Test
    fun anEntryKeepsItsAddressAndWhenItWasRegistered() {
        val value = ArtworkRegistry.entry(url, now = 1_000)
        assertEquals(url, ArtworkRegistry.urlOf(value))
        assertEquals(1_000L, ArtworkRegistry.registeredAt(value))
    }

    @Test
    fun anEntryFromBeforeTimesWereKeptStillServesAndCountsAsOldest() {
        assertEquals(url, ArtworkRegistry.urlOf(url))
        assertEquals(0L, ArtworkRegistry.registeredAt(url))
    }

    @Test
    fun theOldestEntriesGoWhenTheRegistryIsFull() {
        val entries = mapOf(
            "a" to ArtworkRegistry.entry(url, now = 3),
            "b" to url,
            "c" to ArtworkRegistry.entry(url, now = 1),
            "d" to ArtworkRegistry.entry(url, now = 2),
        )
        assertEquals(setOf("b", "c"), ArtworkRegistry.overflow(entries, max = 2).toSet())
        assertTrue(ArtworkRegistry.overflow(entries, max = 4).isEmpty())
    }

    @Test
    fun aRecentEntryIsNotWrittenAgain() {
        val value = ArtworkRegistry.entry(url, now = 1_000)
        assertFalse(ArtworkRegistry.needsWrite(value, url, now = 2_000))
        assertTrue(ArtworkRegistry.needsWrite(value, url, now = 1_000 + ArtworkRegistry.REFRESH_MS + 1))
        assertTrue(ArtworkRegistry.needsWrite(null, url, now = 2_000))
    }

    @Test
    fun anEmptyImageIsNotKept() {
        val target = folder.root.resolve("a.img")
        assertFalse(ArtworkRegistry.save(target, ByteArray(0).inputStream()))
        assertFalse(target.exists())
        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }

    @Test
    fun anImageIsWrittenThroughItsOwnTemporaryFile() {
        val target = folder.root.resolve("a.img")
        assertTrue(ArtworkRegistry.save(target, byteArrayOf(1, 2, 3).inputStream()))
        assertEquals(3L, target.length())
        assertEquals(listOf("a.img"), folder.root.list()!!.toList())
    }

    @Test
    fun aFailedDownloadLeavesNothingBehind() {
        val target = folder.root.resolve("a.img")
        val broken = object : java.io.InputStream() {
            var sent = 0
            override fun read(): Int = if (sent++ < 10) 1 else throw java.io.IOException("connection reset")
        }
        assertNull(runCatching { ArtworkRegistry.save(target, broken) }.getOrNull())
        assertFalse(target.exists())
        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }
}
