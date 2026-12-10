// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

/** [text] as a person should read it: a synopsis sometimes comes from a server with HTML entities ("&amp;") still in it. */
fun plainText(text: String?): String? {
    if (text == null || '&' !in text) return text
    return ENTITY.replace(text) { m ->
        val name = m.groupValues[1]
        val code = when {
            name.startsWith("#x", ignoreCase = true) -> name.drop(2).toIntOrNull(16)
            name.startsWith("#") -> name.drop(1).toIntOrNull()
            else -> NAMED[name]
        }
        if (code == null || !readable(code)) m.value else String(Character.toChars(code))
    }
}

/** A real character, not a control code or half of a pair. */
private fun readable(code: Int) = Character.isValidCodePoint(code) && !Character.isISOControl(code) && code !in 0xD800..0xDFFF

private val ENTITY = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-z]{2,6});")

private val NAMED = mapOf(
    "amp" to 0x26, "lt" to 0x3C, "gt" to 0x3E, "quot" to 0x22, "apos" to 0x27, "nbsp" to 0xA0,
    "hellip" to 0x2026, "ndash" to 0x2013, "mdash" to 0x2014,
    "lsquo" to 0x2018, "rsquo" to 0x2019, "ldquo" to 0x201C, "rdquo" to 0x201D,
)
