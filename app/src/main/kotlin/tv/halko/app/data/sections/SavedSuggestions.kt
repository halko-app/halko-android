// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sections

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

/**
 * The libraries and Halko's suggestion for each, as last worked out for each profile, so the next start has them at once: working them
 * out again needs every server's library list and a read of each library in the catalogue, a few seconds in all.
 */
class SavedSuggestions(private val places: LibraryPlaces) {

    /** What was saved for the active profile, or null when nothing was (or it can't be read). */
    suspend fun read(profileId: String = places.activeProfile()): List<Triple<Library, Suggestion, Int>>? =
        places.suggestionsText(profileId)?.let { raw -> try { decode(raw) } catch (e: kotlinx.serialization.SerializationException) { null } catch (e: IllegalArgumentException) { null } }

    suspend fun write(libraries: List<Triple<Library, Suggestion, Int>>) = write(places.activeProfile(), libraries)

    /** Saves under [profileId], the profile the suggestions were worked out for, even if another is in use by now. */
    suspend fun write(profileId: String, libraries: List<Triple<Library, Suggestion, Int>>) =
        places.saveSuggestionsText(encode(libraries), profileId)

    @Serializable
    private data class Saved(
        val source: String,
        val id: String,
        val title: String,
        val type: String,
        val hint: String? = null,
        val section: String? = null,
        val reason: String,
        val count: Int = 0,
    )

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val LIST = ListSerializer(Saved.serializer())

        internal fun encode(libraries: List<Triple<Library, Suggestion, Int>>): String =
            json.encodeToString(LIST, libraries.map { (lib, s, count) ->
                Saved(lib.ref.source.value, lib.ref.itemId, lib.title, lib.type.name, lib.hint, s.section?.code, s.reason.name, count)
            })

        /** An entry whose type, section or reason this version doesn't know is left out: it is worked out again. */
        internal fun decode(raw: String): List<Triple<Library, Suggestion, Int>> =
            json.decodeFromString(LIST, raw).mapNotNull { s ->
                val type = MediaType.entries.firstOrNull { it.name == s.type } ?: return@mapNotNull null
                val reason = PlaceReason.entries.firstOrNull { it.name == s.reason } ?: return@mapNotNull null
                val section = s.section?.let { code -> RailSection.entries.firstOrNull { it.code == code } ?: return@mapNotNull null }
                Triple(Library(MediaRef(SourceId(s.source), s.id), s.title, type, s.hint), Suggestion(section, reason), s.count)
            }
    }
}
