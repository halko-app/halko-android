// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

/**
 * User-Agents for IPTV traffic. Halko identifies itself; some providers only answer identities they know, so users
 * can type another, and each playlist can override it.
 */
object IptvUserAgents {
    data class Preset(val label: String, val value: String)

    val HALKO = Preset("Halko", "Halko/1.0")

    val PRESETS: List<Preset> = listOf(HALKO)

    /** What's sent when neither the playlist nor the settings say otherwise. */
    val DEFAULT: String = HALKO.value

    /** The preset's label for [value], or null when it's a custom string. */
    fun labelFor(value: String): String? = PRESETS.firstOrNull { it.value == value }?.label

    /** [playlist]'s own User-Agent when set, otherwise [fallback]. */
    fun resolve(playlist: String?, fallback: String): String =
        playlist?.trim()?.takeIf { it.isNotEmpty() } ?: fallback.trim().ifEmpty { DEFAULT }

    /** Longest User-Agent accepted from settings. */
    const val MAX_LENGTH = 512

    /**
     * A User-Agent safe to send as an HTTP header: trimmed, printable ASCII only (no CR/LF, so no header injection),
     * at most [MAX_LENGTH] characters. Null when [value] is blank or unusable.
     */
    fun sanitize(value: String): String? {
        val v = value.trim()
        if (v.isEmpty() || v.length > MAX_LENGTH) return null
        return v.takeIf { s -> s.all { it in ' '..'~' } }
    }
}
