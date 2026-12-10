// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState

class CopyChoiceTest {
    private val priority = listOf(SourceId("one"), SourceId("two"), SourceId("three"))

    private fun copy(source: String, resolution: String? = "1080p", hdr: String? = null, audio: String? = null, position: Long = 0, at: Long? = null, runtimeMin: Long? = null) =
        MediaItem(
            MediaRef(SourceId(source), "1"), MediaType.MOVIE, "Film",
            resolution = resolution, hdr = hdr, audio = audio,
            watchState = WatchState(positionMs = position, durationMs = runtimeMin?.let { it * 60_000 }, lastWatchedAtEpochMs = at),
        )

    private fun order(list: List<MediaItem>) = list.map { it.ref.source.value }

    @Test
    fun `a fresh play takes the best version`() {
        val copies = listOf(copy("one"), copy("two", hdr = "HDR10"), copy("three", resolution = "4K"))
        assertEquals(listOf("three", "two", "one"), order(CopyChoice.forPlay(copies, priority, fromStart = false)))
    }

    @Test
    fun `HDR and audio break resolution ties`() {
        val copies = listOf(copy("one", audio = "AAC 2.0"), copy("two", audio = "Atmos"), copy("three", hdr = "DV"))
        assertEquals(listOf("three", "two", "one"), order(CopyChoice.rank(copies, priority)))
    }

    @Test
    fun `equal versions go to the higher priority`() {
        val copies = listOf(copy("three"), copy("one"), copy("two"))
        assertEquals(listOf("one", "two", "three"), order(CopyChoice.rank(copies, priority)))
    }

    @Test
    fun `a resume stays on the server with progress`() {
        val copies = listOf(copy("one", resolution = "4K"), copy("two", position = 60_000, at = 5), copy("three", position = 90_000, at = 9))
        assertEquals(listOf("three", "one", "two"), order(CopyChoice.forPlay(copies, priority, fromStart = false)))
    }

    @Test
    fun `play from start ignores progress`() {
        val copies = listOf(copy("one", resolution = "4K"), copy("two", position = 60_000))
        assertEquals("one", CopyChoice.forPlay(copies, priority, fromStart = true).first().ref.source.value)
    }

    @Test
    fun `without 4K a 1080p copy wins`() {
        val copies = listOf(copy("one", resolution = "4K"), copy("two", resolution = "1080p"), copy("three", resolution = "720p"))
        assertEquals(listOf("two", "three", "one"), order(CopyChoice.rank(copies, priority, allow4k = false)))
    }

    @Test
    fun `the title page plays the chosen copy and keeps the others as fallbacks`() {
        val opened = copy("one")
        val copies = listOf(copy("one"), copy("two", resolution = "4K"))
        assertEquals(listOf("two", "one"), CopyChoice.refsFor(opened, copies, priority, fromStart = false, keepOpened = false).map { it.source.value })
    }

    @Test
    fun `choices made on the page keep the opened copy first`() {
        val opened = copy("one")
        val copies = listOf(copy("one"), copy("two", resolution = "4K"))
        assertEquals(listOf("one", "two"), CopyChoice.refsFor(opened, copies, priority, fromStart = false, keepOpened = true).map { it.source.value })
    }

    @Test
    fun `the opened copy's own progress counts even when the catalogue is behind`() {
        val opened = copy("two", position = 30_000, at = 1)
        val copies = listOf(copy("one", resolution = "4K"), copy("two"))
        assertEquals("two", CopyChoice.refsFor(opened, copies, priority, fromStart = false, keepOpened = false).first().source.value)
    }

    @Test
    fun `the opened copy's own resume point beats another server's later one`() {
        // The page shows this copy ticked with "Resume from" its own position, so Resume plays it from there.
        val opened = copy("two", position = 441_000, at = 1)
        val copies = listOf(copy("one", position = 1_100_000, at = 9), copy("two"))
        assertEquals(listOf("two", "one"), CopyChoice.refsFor(opened, copies, priority, fromStart = false, keepOpened = false).map { it.source.value })
    }

    @Test
    fun `an opened copy without progress plays itself, from where another server has it`() {
        // The page shows this copy ticked, so Resume plays it, at the position watched on the other server.
        val opened = copy("two")
        val copies = listOf(copy("one", position = 1_100_000, at = 9), copy("two"))
        assertEquals(listOf("two", "one"), CopyChoice.refsFor(opened, copies, priority, fromStart = false, keepOpened = false).map { it.source.value })
        assertEquals(1_100_000L, CopyChoice.resumePosition(opened, copies, priority))
    }

    @Test
    fun `Start over plays the opened copy too, when there is progress to start over from`() {
        val elsewhere = listOf(copy("one", resolution = "4K", position = 1_100_000, at = 9), copy("two"))
        assertEquals("two", CopyChoice.refsFor(copy("two"), elsewhere, priority, fromStart = true, keepOpened = false).first().source.value)
        val own = copy("two", position = 441_000, at = 1)
        assertEquals("two", CopyChoice.refsFor(own, listOf(copy("one", resolution = "4K"), copy("two")), priority, fromStart = true, keepOpened = false).first().source.value)
    }

    @Test
    fun `a fresh play with no progress anywhere still takes the best version`() {
        val copies = listOf(copy("one", resolution = "4K"), copy("two"))
        assertEquals("one", CopyChoice.refsFor(copy("two"), copies, priority, fromStart = true, keepOpened = false).first().source.value)
    }

    @Test
    fun `a short copy's progress never makes it the one that plays`() {
        val full = copy("one", runtimeMin = 110)
        val sample = copy("two", position = 30_000, at = 9, runtimeMin = 4)
        assertEquals("one", CopyChoice.refsFor(full, listOf(full, sample), priority, fromStart = false, keepOpened = false).first().source.value)
        assertEquals("one", CopyChoice.forPlay(listOf(full, sample), priority, fromStart = false).first().ref.source.value)
    }

    @Test
    fun `the newest progress elsewhere sets the position`() {
        val opened = copy("three")
        val copies = listOf(copy("one", position = 60_000, at = 5), copy("two", position = 90_000, at = 9), copy("three"))
        assertEquals(90_000L, CopyChoice.resumePosition(opened, copies, priority))
    }

    @Test
    fun `the opened copy's own position comes first`() {
        val opened = copy("two", position = 441_000, at = 1)
        val copies = listOf(copy("one", position = 1_100_000, at = 9), copy("two"))
        assertEquals(441_000L, CopyChoice.resumePosition(opened, copies, priority))
    }

    @Test
    fun `no progress anywhere has no position`() {
        assertEquals(null, CopyChoice.resumePosition(copy("one"), listOf(copy("one"), copy("two")), priority))
    }

    @Test
    fun `a watched opened copy resumes at another server's progress, still on itself`() {
        val opened = MediaItem(
            MediaRef(SourceId("two"), "1"), MediaType.MOVIE, "Film",
            watchState = WatchState(positionMs = 441_000, watched = true, lastWatchedAtEpochMs = 1),
        )
        val copies = listOf(copy("one", position = 1_100_000, at = 9), copy("two"))
        assertEquals("two", CopyChoice.refsFor(opened, copies, priority, fromStart = false, keepOpened = false).first().source.value)
        assertEquals(1_100_000L, CopyChoice.resumePosition(opened, copies, priority))
    }

    @Test
    fun `a short copy opened on its own page never takes another server's resume`() {
        val short = copy("one", runtimeMin = 2)
        val full = copy("two", position = 1_100_000, at = 9, runtimeMin = 110)
        assertEquals("two", CopyChoice.refsFor(short, listOf(short, full), priority, fromStart = false, keepOpened = false).first().source.value)
        assertEquals(null, CopyChoice.resumePosition(short, listOf(short, full), priority))
    }

    @Test
    fun `a title on one server plays from there`() {
        assertEquals(listOf("one"), CopyChoice.refsFor(copy("one"), emptyList(), priority, fromStart = false, keepOpened = false).map { it.source.value })
    }

    @Test
    fun `a copy far shorter than the film is never picked first`() {
        val copies = listOf(copy("one", resolution = "4K", runtimeMin = 3), copy("two", runtimeMin = 121), copy("three", resolution = "720p"))
        assertEquals(listOf("two", "three", "one"), order(CopyChoice.forPlay(copies, priority, fromStart = true)))
    }

    @Test
    fun `a cut a little shorter still competes on quality`() {
        val copies = listOf(copy("one", runtimeMin = 121), copy("two", resolution = "4K", runtimeMin = 98))
        assertEquals(listOf("two", "one"), order(CopyChoice.rank(copies, priority)))
    }

    @Test
    fun `a short copy opened on its own page still gives way`() {
        val short = copy("one", resolution = "4K", runtimeMin = 2)
        val full = copy("two", runtimeMin = 110)
        val refs = CopyChoice.refsFor(short, listOf(short, full), priority, fromStart = false, keepOpened = false)
        assertEquals(listOf("two", "one"), refs.map { it.source.value })
    }

    @Test
    fun `the file's length counts over the title's listed running time`() {
        val sample = copy("one", resolution = "4K", runtimeMin = 2).copy(runtimeMs = 120 * 60_000L)
        val full = copy("two").copy(runtimeMs = 118 * 60_000L)
        assertEquals(listOf("two", "one"), order(CopyChoice.rank(listOf(sample, full), priority)))
    }
}
