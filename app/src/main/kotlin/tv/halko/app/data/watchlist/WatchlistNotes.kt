// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.watchlist

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId

/**
 * Tells the viewer when a title on the active profile's watchlist comes out ([WatchlistOut]): a quiet note in Halko
 * ([note], shown by the screens), the launcher's Watch Next row on a TV, and on a phone a system notification when the
 * profile has turned them on. Each title is told once, per profile.
 */
class WatchlistNotes(
    private val watchlist: Watchlist,
    /** Looks up dates that are due ([WatchlistDates.refresh]). */
    private val refreshDates: suspend (profileId: String, now: Long, today: String) -> Unit,
    private val television: Boolean,
    /** Puts these titles on the launcher's Watch Next row (replacing the last ones); a TV only. */
    private val publishCards: (List<WatchlistEntry>) -> Unit,
    /** Posts a system notification; false when Android won't show it (no permission, or turned off). */
    private val notify: (text: String, titles: List<WatchlistEntry>) -> Boolean,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** A note waiting to be shown in Halko, for [profileId]'s [titles]. */
    data class Note(val profileId: String, val text: String, val titles: List<WatchlistEntry>)

    private val _note = MutableStateFlow<Note?>(null)
    val note: StateFlow<Note?> = _note.asStateFlow()

    /**
     * Looks for titles that came out. [inBackground]: Halko isn't on screen, so only a notification can tell; titles are
     * then left to tell when it next opens.
     */
    suspend fun check(inBackground: Boolean = false) {
        val profileId = watchlist.profileId
        val now = clock()
        val today = Instant.ofEpochMilli(now).atZone(zone()).toLocalDate()
        refreshDates(profileId, now, today.toString())
        val entries = watchlist.read(profileId).entries
        if (television) publishCards(WatchlistOut.cards(entries, today, zone()))
        // A note left from another profile isn't this one's to see.
        if (_note.value?.profileId != profileId) _note.value = null
        val toTell = WatchlistOut.toTell(entries, today, zone())
        if (toTell.isEmpty()) return
        val text = WatchlistOut.message(toTell)
        if (!television && watchlist.readOptions(profileId).notifyOnPhone && notify(text, toTell)) {
            told(profileId, toTell)
            return
        }
        if (!inBackground) _note.value = Note(profileId, text, toTell)
    }

    /** The note was shown: its titles aren't told again. */
    suspend fun shown(note: Note) {
        told(note.profileId, note.titles)
        if (_note.value == note) _note.value = null
    }

    private suspend fun told(profileId: String, titles: List<WatchlistEntry>) {
        watchlist.change(profileId) { WatchlistOut.told(it, titles) }
    }
}
