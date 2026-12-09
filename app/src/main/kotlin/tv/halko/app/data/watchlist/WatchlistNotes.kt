// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.watchlist

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import java.time.Instant
import java.time.ZoneId

/**
 * Tells the viewer when a title on the active profile's watchlist comes out ([WatchlistOut]) or reaches one of their
 * servers ([WatchlistArrived]): a quiet note in Halko ([note], shown by the screens), the launcher's Watch Next row on a
 * TV, and on a phone a system notification when the profile has turned them on. Each title is told once of each, per
 * profile.
 */
class WatchlistNotes(
    private val watchlist: Watchlist,
    /** Looks up dates that are due ([WatchlistDates.refresh]). */
    private val refreshDates: suspend (profileId: String, now: Long, today: String) -> Unit,
    private val television: Boolean,
    /**
     * Puts these cards on the launcher's Watch Next row (replacing the last ones); a TV only. True when the row now holds
     * them, false when it couldn't be written (it is tried again at the next check).
     */
    private val publishCards: (List<WatchlistArrived.Card>) -> Boolean,
    /** What the row was last given ([WatchlistArrived.signature]), kept between runs; null when nothing is known. */
    private val publishedCards: () -> String? = { null },
    private val rememberCards: (String) -> Unit = {},
    /** Posts a system notification for [Note]; false when Android won't show it (no permission, or turned off). */
    private val notify: (Note) -> Boolean,
    /**
     * The server copies, in the servers' priority order, of these watchlist titles that the active profile can see,
     * from the catalogue's id index; null when the catalogue can't be read now (light mode).
     */
    private val copies: suspend (List<WatchlistEntry>) -> List<MediaItem>? = { emptyList() },
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /**
     * A note waiting to be shown in Halko, for [profileId]'s [titles]. [arrived]: they reached a server
     * (else they came out); [opens] is the server copy to open when there is just one.
     */
    data class Note(
        val profileId: String,
        val text: String,
        val titles: List<WatchlistEntry>,
        val arrived: Boolean = false,
        val opens: MediaRef? = null,
    )

    private val lock = Any()
    /** One check at a time: two at once would both post the same notification and both replace the cards. */
    private val checking = Mutex()
    private var waiting: List<Note> = emptyList()
    private val _note = MutableStateFlow<Note?>(null)
    /** The next note to show; the one after it follows once it is [shown]. */
    val note: StateFlow<Note?> = _note.asStateFlow()

    /**
     * Looks for titles that came out or reached a server. [inBackground]: Halko isn't on screen, so only a notification
     * can tell; titles are then left to tell when it next opens.
     */
    suspend fun check(inBackground: Boolean = false) = checking.withLock {
        val profileId = watchlist.profileId
        val now = clock()
        val today = Instant.ofEpochMilli(now).atZone(zone()).toLocalDate()
        refreshDates(profileId, now, today.toString())
        val entries = watchlist.read(profileId).entries
        // The catalogue answers for the active profile: a switch meanwhile makes the answer another profile's.
        val found = copies(entries)?.takeIf { watchlist.profileId == profileId }
        val arrivals = found?.let { WatchlistArrived.arrivals(entries, it) }.orEmpty()
        val outCards = WatchlistOut.cards(entries, today, zone())
        // The profile changed while this ran: its cards and notes aren't the new profile's to see; its check follows.
        if (watchlist.profileId != profileId) return@withLock
        if (television) {
            // The row is rewritten only when it would look different: each rewrite re-sorts it on the launcher and
            // brings back a card the viewer took off.
            val cards = WatchlistArrived.cards(arrivals, outCards, now)
            val signature = WatchlistArrived.signature(cards)
            if (publishedCards() != signature && publishCards(cards)) rememberCards(signature)
        }

        val arrived = WatchlistArrived.toTell(arrivals, now)
        val out = WatchlistOut.toTell(entries, today, zone()).filter { e -> arrived.none { it.entry.sameAs(e.type, e.ids) } }
        val notes = buildList {
            if (arrived.isNotEmpty()) {
                add(Note(profileId, WatchlistArrived.message(arrived.map { it.title }), arrived.map { it.entry }, arrived = true, opens = arrived.singleOrNull()?.copy))
            }
            if (out.isNotEmpty()) add(Note(profileId, WatchlistOut.message(out), out))
        }
        val phone = !television && watchlist.readOptions(profileId).notifyOnPhone
        val left = notes.filter { note ->
            if (phone && notify(note)) {
                told(note)
                false
            } else {
                true
            }
        }
        // Replaces what was waiting: a note left from another profile isn't this one's to see, and this profile's is
        // worked out again just now.
        set(if (inBackground) waiting.filter { it.profileId == profileId } else left)
    }

    /** The active profile changed: notes waiting for another profile go at once (untold, so that profile hears later). */
    fun profileChanged() {
        val active = watchlist.profileId
        synchronized(lock) { set(waiting.filter { it.profileId == active }) }
    }

    /** The note was shown: its titles aren't told again, and the next note (if any) comes up. */
    suspend fun shown(note: Note) {
        told(note)
        set(waiting.filter { it != note })
    }

    private fun set(notes: List<Note>) = synchronized(lock) {
        waiting = notes
        _note.value = notes.firstOrNull()
    }

    private suspend fun told(note: Note) {
        watchlist.change(note.profileId) {
            if (note.arrived) WatchlistArrived.told(it, note.titles) else WatchlistOut.told(it, note.titles)
        }
    }
}
