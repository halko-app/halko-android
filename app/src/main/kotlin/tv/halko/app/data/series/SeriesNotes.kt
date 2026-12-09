// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.series

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.data.ProfileManager
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/**
 * Where a show is being watched, so a series started on a server stays there: the server and
 * quality its last episode played at. [keys] name the show on any server (its TMDB, TVDB and IMDb ids) and on its own
 * ("ref:server/show"); [source] and [show] are the server and the show's id there.
 */
@Serializable
data class SeriesNote(
    val keys: List<String>,
    val source: String,
    val show: String,
    /** The quality cap chosen in the player or on the title page; null is the original. */
    val maxBitrateKbps: Int? = null,
    /** The server's own quality choice (Silo), by its label; null is the server's automatic choice. */
    val quality: String? = null,
    /** The resolution the episode played at, to notice when the show's server only has a lower one. */
    val resolution: String? = null,
    val at: Long,
)

/** Each profile's series notes, newest first. */
class SeriesNotes(private val dataStore: DataStore<Preferences>, private val profile: StateFlow<String>) {
    private fun key() = keyFor(profile.value)

    private fun keyFor(profileId: String) = stringPreferencesKey(NOTES + ProfileManager.scope(profileId))

    /** Deletes a removed profile's series notes; other profiles' stay. */
    suspend fun forget(profileId: String) {
        dataStore.edit { it.remove(keyFor(profileId)) }
    }

    /** Deletes the series notes of every profile not in [profileIds], read at the moment of deleting. */
    suspend fun keepOnly(profileIds: () -> Set<String>) {
        dataStore.edit { p -> ProfileManager.strayKeys(p, listOf(NOTES), profileIds()).forEach { p.remove(stringPreferencesKey(it)) } }
    }

    private suspend fun all(): List<SeriesNote> = decode(dataStore.data.first()[key()])

    /** The note for [show] (any server's copy of it), if it's been watched. */
    suspend fun find(show: MediaItem): SeriesNote? = find(all(), keysOf(show))

    suspend fun remember(note: SeriesNote) {
        val k = key()
        dataStore.edit { p -> p[k] = encode(put(decode(p[k]), note)) }
    }

    /** Server [old] now goes by [new] (its user switched): its shows stay on it. */
    suspend fun renameServer(old: String, new: String) {
        val k = key()
        dataStore.edit { p -> p[k] = encode(renamed(decode(p[k]), old, new)) }
    }

    companion object {
        private const val NOTES = "series_notes"
        private const val CAP = 300
        private val json = Json { ignoreUnknownKeys = true }
        private val LIST = ListSerializer(SeriesNote.serializer())

        private fun decode(raw: String?): List<SeriesNote> = raw?.let { runCatching { json.decodeFromString(LIST, it) }.getOrNull() }.orEmpty()
        private fun encode(notes: List<SeriesNote>): String = json.encodeToString(LIST, notes)

        fun keysOf(show: MediaItem): List<String> = listOfNotNull(
            show.externalIds.tmdb?.let { "tmdb:$it" },
            show.externalIds.tvdb?.let { "tvdb:$it" },
            show.externalIds.imdb?.let { "imdb:$it" },
            "ref:${show.ref.source.value}/${show.ref.itemId}",
        )

        /**
         * Whether an episode playing on [source] moves its show's [note] there: on the show's own server (keeping its
         * quality current), a show's first episode, or a server the viewer [chosen] (including at a prompt). A play elsewhere the viewer didn't choose doesn't.
         */
        fun moves(note: SeriesNote?, source: String, chosen: Boolean): Boolean = note == null || note.source == source || chosen

        fun find(notes: List<SeriesNote>, keys: List<String>): SeriesNote? = notes.firstOrNull { n -> n.keys.any { it in keys } }

        /** [note] first; older notes for the same show go, and the oldest beyond [cap]. */
        fun put(notes: List<SeriesNote>, note: SeriesNote, cap: Int = CAP): List<SeriesNote> =
            (listOf(note) + notes.filter { n -> n.keys.none { it in note.keys } }).take(cap)

        fun renamed(notes: List<SeriesNote>, old: String, new: String): List<SeriesNote> = notes.map { n ->
            if (n.source != old) n else n.copy(source = new, keys = n.keys.map { if (it == "ref:$old/${n.show}") "ref:$new/${n.show}" else it })
        }
    }
}

/**
 * Servers the viewer chose on purpose: a show opened from that server's own library tab or picked under "Available
 * on", or an episode played from a server offered at a prompt. They play from that server, and the show's note moves
 * there. Kept for this run of the app.
 */
object ChosenServer {
    private val refs = ConcurrentHashMap.newKeySet<MediaRef>()

    /** [ref] is a show or an episode. */
    fun mark(ref: MediaRef) {
        refs += ref
    }

    fun isChosen(show: MediaRef?): Boolean = show != null && show in refs

    /** Whether [episode], or its [show], was chosen. */
    fun isChosen(episode: MediaRef, show: MediaRef?): Boolean = episode in refs || isChosen(show)
}
