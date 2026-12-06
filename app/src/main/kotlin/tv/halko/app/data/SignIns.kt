// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import tv.halko.app.provider.SourceConfig

/** Whether a server being removed shares its sign-in with one that stays. */
object SignIns {
    private const val REFRESH_TOKEN = "refreshToken"

    fun shared(removed: SourceConfig, remaining: List<SourceConfig>): Boolean {
        val token = removed.values[REFRESH_TOKEN] ?: return false
        return remaining.any { it.values[REFRESH_TOKEN] == token }
    }
}
