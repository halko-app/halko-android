// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import tv.halko.app.provider.SourceConfig

/** Whether a server being removed shares its sign-in with one that stays. */
object SignIns {
    /** The values that each identify one sign-in: a refresh token, or an access token. */
    private val SIGN_IN_KEYS = listOf("refreshToken", "token")

    fun shared(removed: SourceConfig, remaining: List<SourceConfig>): Boolean =
        SIGN_IN_KEYS.any { key ->
            val token = removed.values[key] ?: return@any false
            remaining.any { it.values[key] == token }
        }
}
