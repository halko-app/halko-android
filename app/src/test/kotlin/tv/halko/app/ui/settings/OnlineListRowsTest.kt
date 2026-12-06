// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.data.lists.ListOrigin
import tv.halko.app.data.lists.ListSource
import tv.halko.app.data.lists.ListStatus
import tv.halko.app.data.lists.OnlineList
import tv.halko.app.data.lists.Suggestion
import tv.halko.app.data.settings.HomeLayout
import tv.halko.app.ui.live.SettingRow

class OnlineListRowsTest {

    private class Recorder : OnlineListActions {
        val done = mutableListOf<String>()
        override fun setOn(list: OnlineList, on: Boolean) { done += "setOn ${list.id} $on" }
        override fun toggleOnHome(key: String) { done += "home $key" }
        override fun nextUserSource() { done += "source" }
        override fun findUser(name: String) { done += "user $name" }
        override fun addAddress(text: String) { done += "address $text" }
        override fun refresh(id: String) { done += "refresh $id" }
        override fun remove(id: String) { done += "remove $id" }
    }

    private val topRated = OnlineList("tmdb:movie/top_rated", "Top rated films", ListSource.TMDB, "movie/top_rated", ListOrigin.SUGGESTED)

    private fun SettingRow.child(title: String): SettingRow = children!!.first { it.title == title }

    private fun build(state: OnlineListsState, actions: OnlineListActions = Recorder(), layout: HomeLayout = HomeLayout()) =
        onlineListsRow(state, layout.withLists(emptyList(), state.lists.map { it.id }), actions, now = 10 * 3_600_000L)

    @Test
    fun suggestionTogglesOnAndOff() {
        val actions = Recorder()
        val off = build(OnlineListsState(suggestions = listOf(Suggestion(topRated, "TMDB"))), actions)
        val row = off.child("Suggested").child("Top rated films")
        assertEquals("Off", row.value)
        assertEquals("TMDB", row.section)
        row.onClick()
        val on = build(OnlineListsState(lists = listOf(topRated), suggestions = listOf(Suggestion(topRated, "TMDB"))), actions)
        assertEquals("On", on.child("Suggested").child("Top rated films").value)
        on.child("Suggested").child("Top rated films").onClick()
        assertEquals(listOf("setOn tmdb:movie/top_rated true", "setOn tmdb:movie/top_rated false"), actions.done)
    }

    @Test
    fun nothingSetUpShowsTheHint() {
        val suggested = build(OnlineListsState(loaded = true)).child("Suggested")
        assertEquals(1, suggested.children!!.size)
        assertTrue(suggested.children!!.single().title.startsWith("Connect MDBList, Trakt or TMDB"))
    }

    @Test
    fun aListThatsOnShowsMatchesAndActions() {
        val actions = Recorder()
        val state = OnlineListsState(
            lists = listOf(topRated),
            status = mapOf(topRated.id to ListStatus(fetchedAt = 7 * 3_600_000L, count = 50)),
            counts = mapOf(topRated.id to (24 to 50)),
        )
        val group = build(state, actions).child("Top rated films")
        assertEquals("24 of 50", group.child("On your servers").value)
        assertEquals("3 hours ago", group.child("Updated").value)
        assertEquals("Yes", group.child("On Home").value)
        group.child("On Home").onClick()
        group.child("Refresh now").onClick()
        group.child("Remove").children!!.single().onClick()
        assertEquals(listOf("home online:tmdb:movie/top_rated", "refresh tmdb:movie/top_rated", "remove tmdb:movie/top_rated"), actions.done)
    }

    @Test
    fun aFailedRefreshShowsWhy() {
        val state = OnlineListsState(
            lists = listOf(topRated),
            status = mapOf(topRated.id to ListStatus(fetchedAt = null, count = 0, error = "Couldn't reach TMDB.")),
        )
        assertEquals("Couldn't reach TMDB.", build(state).child("Top rated films").child("Updated").value)
    }

    @Test
    fun letterboxdListsSayHowTheyMatch() {
        val upload = OnlineList("upload:1", "Faves", ListSource.LETTERBOXD_FILE, "upload:1", ListOrigin.UPLOAD)
        val group = build(OnlineListsState(lists = listOf(upload))).child("Faves")
        assertNotNull(group.children!!.firstOrNull { it.title == "Matched by title and year" })
        assertTrue(group.children!!.none { it.title == "Refresh now" })
    }

    @Test
    fun anotherUsersListsSearchAndSwitchOn() {
        val actions = Recorder()
        val found = OnlineList("mdblist:someone/x", "X", ListSource.MDBLIST, "someone/x", ListOrigin.USER, "someone")
        val group = build(OnlineListsState(userSource = ListSource.TRAKT, userResults = listOf(found)), actions).child("Another user's lists")
        assertEquals("Trakt", group.child("Service").value)
        group.child("Service").onClick()
        group.child("User name").edit!!.onSave("someone")
        group.child("X").onClick()
        assertEquals(listOf("source", "user someone", "setOn mdblist:someone/x true"), actions.done)
    }

    @Test
    fun addressRowAddsAndReports() {
        val actions = Recorder()
        val row = build(OnlineListsState(addressMessage = "Added Faves"), actions).child("Add by address")
        assertEquals("Added Faves", row.value)
        row.edit!!.onSave("https://mdblist.com/lists/someone/x")
        assertEquals(listOf("address https://mdblist.com/lists/someone/x"), actions.done)
    }
}
