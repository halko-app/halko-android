// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.watchlist

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.halko.app.core.model.MediaType
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

class WatchlistNotesTest {
    @get:Rule val folder = TemporaryFolder()

    private val zone = ZoneOffset.UTC
    private fun ms(date: String) = LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli()
    private val now = ms("2027-03-10") + 3_600_000
    private val profile = MutableStateFlow("default")

    private class Run(val list: Watchlist, val notes: WatchlistNotes, val notified: MutableList<String>, val cards: MutableList<List<Long?>>)

    private fun run(television: Boolean, allowNotify: Boolean = true, test: suspend Run.() -> Unit) = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "notes.preferences_pb") }
            val list = Watchlist(store, profile)
            val notified = mutableListOf<String>()
            val cards = mutableListOf<List<Long?>>()
            val notes = WatchlistNotes(
                list,
                refreshDates = { _, _, _ -> },
                television = television,
                publishCards = { cards += it.map { e -> e.tmdb } },
                notify = { text, _ -> if (allowNotify) notified += text; allowNotify },
                zone = { zone },
                clock = { now },
            )
            Run(list, notes, notified, cards).test()
        } finally {
            scope.cancel()
        }
    }

    private suspend fun Watchlist.put(profileId: String, tmdb: Long, title: String, released: String) = change(profileId) {
        WatchlistMerge.add(it, WatchlistEntry(MediaType.MOVIE, tmdb = tmdb, title = title, addedAt = ms("2027-01-01"), released = released), emptySet())
    }

    @Test
    fun `settings start as leave on, notifications off, and are each profile's own`() = run(television = false) {
        assertEquals(WatchlistOptions(leaveWhenWatched = true, notifyOnPhone = false), list.readOptions("default"))
        list.changeOptions("kids") { it.copy(leaveWhenWatched = false, notifyOnPhone = true) }
        assertEquals(WatchlistOptions(), list.readOptions("default"))
        assertEquals(WatchlistOptions(leaveWhenWatched = false, notifyOnPhone = true), list.readOptions("kids"))
        list.forget("kids")
        assertEquals(WatchlistOptions(), list.readOptions("kids"))
    }

    @Test
    fun `the TV shows a note once per title, and only to the profile whose list it is`() = run(television = true) {
        list.put("default", 1, "Dune", "2027-03-09")
        list.put("kids", 2, "Up", "2027-03-09")
        notes.check()
        val note = notes.note.value!!
        assertEquals("Out now from your watchlist: Dune", note.text)
        assertEquals(listOf(listOf<Long?>(1)), cards)
        notes.shown(note)
        assertNull(notes.note.value)
        notes.check()
        assertNull(notes.note.value)
        // The other profile hasn't been told about its own title.
        assertFalse(list.read("kids").entries.single().outNoted)
        profile.value = "kids"
        notes.check()
        assertEquals("Out now from your watchlist: Up", notes.note.value!!.text)
        assertTrue(notified.isEmpty())
    }

    @Test
    fun `a switch of profile drops the last profile's note unshown, so it is told later`() = run(television = true) {
        profile.value = "default"
        list.put("default", 1, "Dune", "2027-03-09")
        notes.check()
        profile.value = "kids"
        notes.check()
        assertNull(notes.note.value)
        assertFalse(list.read("default").entries.single().outNoted)
    }

    @Test
    fun `a phone notifies only when the profile turned it on`() = run(television = false) {
        profile.value = "default"
        list.put("default", 1, "Dune", "2027-03-09")
        notes.check(inBackground = true)
        assertTrue(notified.isEmpty())
        assertNull(notes.note.value)
        assertFalse(list.read("default").entries.single().outNoted)
        list.changeOptions("default") { it.copy(notifyOnPhone = true) }
        notes.check(inBackground = true)
        assertEquals(listOf("Out now from your watchlist: Dune"), notified)
        assertTrue(list.read("default").entries.single().outNoted)
        assertTrue(cards.isEmpty())
    }

    @Test
    fun `without the permission a phone falls back to the note in Halko`() = run(television = false, allowNotify = false) {
        profile.value = "default"
        list.put("default", 1, "Dune", "2027-03-09")
        list.changeOptions("default") { it.copy(notifyOnPhone = true) }
        notes.check()
        assertEquals("Out now from your watchlist: Dune", notes.note.value?.text)
        assertFalse(list.read("default").entries.single().outNoted)
    }
}
