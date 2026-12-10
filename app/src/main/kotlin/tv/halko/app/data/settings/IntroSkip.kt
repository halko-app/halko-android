// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

/** What the player does at an intro or a recap the server has marked. In the order the web set-up page lists them. */
enum class IntroSkip(val label: String) {
    NEVER("Never"),
    ASK("Show a button"),
    ALWAYS("Automatically"),
    ;

    /** Jump past the marked part now: only [ALWAYS], and only the first time it is reached. */
    fun jumpsPast(skippedAlready: Boolean): Boolean = this == ALWAYS && !skippedAlready

    /** Offer the Skip intro (or Skip recap) button: only [ASK], until it is used. */
    fun offersButton(skippedAlready: Boolean): Boolean = this == ASK && !skippedAlready

    /** The next choice for a tap that steps through them: Show a button, Automatically, Never, and round again. */
    fun next(): IntroSkip = when (this) {
        ASK -> ALWAYS
        ALWAYS -> NEVER
        NEVER -> ASK
    }

    companion object {
        /** The saved choice by name; before it existed, an on-off setting said whether to skip automatically. */
        fun read(saved: String?, earlierAutomatic: Boolean?): IntroSkip =
            entries.firstOrNull { it.name == saved } ?: if (earlierAutomatic == true) ALWAYS else ASK
    }
}
