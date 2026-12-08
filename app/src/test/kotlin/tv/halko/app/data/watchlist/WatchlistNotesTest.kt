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
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

class WatchlistNotesTest {
    @get:Rule val folder = TemporaryFolder()

    private val zone = ZoneOffset.UTC
    private fun ms(date: String) = LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli()
    private val now = ms("2027-03-10") + 3_600_000
    private val profile = MutableStateFlow("default")

    /** What the launcher's row was last given, kept as Halko keeps it between runs; and whether the row takes new cards. */
    private var remembered: String? = null
    private var rowAccepts = true

    private class Run(val list: Watchlist, val notes: WatchlistNotes, val notified: MutableList<String>, val cards: MutableList<List<Long?>>)

    /** What each profile's libraries hold: the catalogue answers for the active profile only. */
    private val libraries = mutableMapOf<String, List<MediaItem>>()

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
                publishCards = { cards += it.map { c -> c.entry.tmdb }; rowAccepts },
                publishedCards = { remembered },
                rememberCards = { remembered = it },
                notify = { note -> if (allowNotify) notified += note.text; allowNotify },
                copies = { libraries[profile.value].orEmpty() },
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
    fun `the launcher row is written again only when its cards change`() = run(television = true) {
        profile.value = "default"
        list.put("default", 1, "Dune", "2027-03-09")
        repeat(3) { notes.check() }
        assertEquals(listOf(listOf<Long?>(1)), cards)
        // Telling the viewer changes nothing the row shows.
        notes.shown(notes.note.value!!)
        notes.check()
        assertEquals(1, cards.size)
        // Another title, then a new name: the row follows each.
        list.put("default", 2, "Up", "2027-03-09")
        notes.check()
        assertEquals(2, cards.size)
        list.change("default") { d -> d.copy(entries = d.entries.map { it.copy(title = "Dune: Part Two") }) }
        notes.check()
        assertEquals(3, cards.size)
        notes.check()
        assertEquals(3, cards.size)
    }

    @Test
    fun `a row that didn't take the cards is tried again at the next check`() = run(television = true) {
        profile.value = "default"
        list.put("default", 1, "Dune", "2027-03-09")
        rowAccepts = false
        notes.check()
        notes.check()
        assertEquals(2, cards.size)
        rowAccepts = true
        notes.check()
        notes.check()
        assertEquals(3, cards.size)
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
    fun `a switch of profile hides the last profile's waiting note at once`() = run(television = true) {
        profile.value = "default"
        list.put("default", 1, "Dune", "2027-03-09")
        notes.check()
        assertEquals("Out now from your watchlist: Dune", notes.note.value?.text)
        profile.value = "kids"
        notes.profileChanged()
        assertNull(notes.note.value)
        assertFalse(list.read("default").entries.single().outNoted)
    }

    @Test
    fun `a check that ends after a switch of profile neither shows its note nor replaces the cards`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "switch.preferences_pb") }
            profile.value = "default"
            val list = Watchlist(store, profile)
            list.put("default", 1, "Dune", "2027-03-09")
            val cards = mutableListOf<List<Long?>>()
            val notes = WatchlistNotes(
                list,
                // The viewer switches profile while the dates are looked up.
                refreshDates = { _, _, _ -> profile.value = "kids" },
                television = true,
                publishCards = { cards += it.map { c -> c.entry.tmdb }; true },
                notify = { false },
                zone = { zone },
                clock = { now },
            )
            notes.check()
            assertNull(notes.note.value)
            assertTrue(cards.isEmpty())
            assertFalse(list.read("default").entries.single().outNoted)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `checks at the same time run one after the other, so a title is notified once`() = run(television = false) {
        profile.value = "default"
        list.put("default", 1, "Dune", "2027-03-09")
        list.changeOptions("default") { it.copy(notifyOnPhone = true) }
        kotlinx.coroutines.coroutineScope {
            repeat(4) { launch(Dispatchers.IO) { notes.check(inBackground = true) } }
        }
        assertEquals(listOf("Out now from your watchlist: Dune"), notified)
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

    private fun onServer(tmdb: Long, added: String) =
        MediaItem(MediaRef(SourceId("den"), "item$tmdb"), MediaType.MOVIE, "Server $tmdb", externalIds = ExternalIds(tmdb = tmdb), addedAtEpochMs = ms(added))

    @Test
    fun `a title reaching a server is told once, opening the server's copy`() = run(television = true) {
        profile.value = "default"
        list.put("default", 1, "Dune", "2027-06-01")
        libraries["default"] = listOf(onServer(1, "2027-03-08"))
        notes.check()
        val note = notes.note.value!!
        assertEquals("From your watchlist, ready to watch: Dune", note.text)
        assertTrue(note.arrived)
        assertEquals(MediaRef(SourceId("den"), "item1"), note.opens)
        assertEquals(listOf(listOf<Long?>(1)), cards)
        notes.shown(note)
        assertTrue(list.read("default").entries.single().arrivedNoted)
        notes.check()
        assertNull(notes.note.value)
    }

    @Test
    fun `an arrival and an out-now note for other titles both come, one after the other`() = run(television = true) {
        profile.value = "default"
        list.put("default", 1, "Dune", "2027-06-01")
        list.put("default", 2, "Up", "2027-03-09")
        libraries["default"] = listOf(onServer(1, "2027-03-08"))
        notes.check()
        val first = notes.note.value!!
        assertTrue(first.arrived)
        notes.shown(first)
        assertEquals("Out now from your watchlist: Up", notes.note.value!!.text)
    }

    @Test
    fun `each profile hears of its own titles, and not of a library it can't see`() = run(television = true) {
        list.put("default", 1, "Dune", "2027-06-01")
        list.put("kids", 1, "Dune", "2027-06-01")
        // The title is in a library only the first profile can see.
        libraries["default"] = listOf(onServer(1, "2027-03-08"))
        profile.value = "kids"
        notes.check()
        assertNull(notes.note.value)
        assertFalse(list.read("kids").entries.single().arrivedNoted)
        profile.value = "default"
        notes.check()
        notes.shown(notes.note.value!!)
        assertFalse(list.read("kids").entries.single().arrivedNoted)
        // Once the second profile can see it, it is told there too.
        libraries["kids"] = listOf(onServer(1, "2027-03-08"))
        profile.value = "kids"
        notes.check()
        assertEquals("From your watchlist, ready to watch: Dune", notes.note.value?.text)
    }

    @Test
    fun `a phone notifies of an arrival once a server has the title`() = run(television = false) {
        profile.value = "default"
        list.put("default", 1, "Dune", "2027-06-01")
        list.changeOptions("default") { it.copy(notifyOnPhone = true) }
        notes.check(inBackground = true)
        assertTrue(notified.isEmpty())
        libraries["default"] = listOf(onServer(1, "2027-03-08"))
        notes.check(inBackground = true)
        assertEquals(listOf("From your watchlist, ready to watch: Dune"), notified)
        assertTrue(list.read("default").entries.single().arrivedNoted)
    }
}
