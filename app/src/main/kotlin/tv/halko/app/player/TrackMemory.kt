// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import android.content.Context

/** The audio and subtitle languages last picked in the player for each show, so its other episodes start with them. */
class TrackMemory(context: Context) {
    data class Choice(val audioLanguage: String?, val subtitleLanguage: String?, val subtitlesOff: Boolean) {
        fun encode(): String = listOf(audioLanguage.orEmpty(), subtitleLanguage.orEmpty(), if (subtitlesOff) "off" else "").joinToString("|")

        companion object {
            fun decode(value: String): Choice? {
                val parts = value.split('|')
                if (parts.size != 3) return null
                return Choice(parts[0].ifEmpty { null }, parts[1].ifEmpty { null }, parts[2] == "off")
            }
        }
    }

    private val prefs = context.getSharedPreferences("track_memory", Context.MODE_PRIVATE)

    operator fun get(show: String): Choice? = prefs.getString(show, null)?.let(Choice::decode)

    operator fun set(show: String, choice: Choice) {
        prefs.edit().putString(show, choice.encode()).apply()
    }
}
