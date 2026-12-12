// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import java.net.URI

/**
 * The artwork address for the system's "now playing": the first of [candidates] that carries no credential. Other apps
 * with media access can read it, so an address with a token, key or password in it (a Plex image, a playlist logo) is
 * left out rather than shared.
 */
internal fun sessionArtwork(vararg candidates: String?): String? = candidates.firstOrNull { it != null && !carriesCredential(it) }

private val secretWords = listOf("token", "key", "pass", "secret", "auth", "session")
private val secretNames = setOf("sig", "signature", "user", "username")

private fun carriesCredential(address: String): Boolean {
    val uri = runCatching { URI(address) }.getOrNull() ?: return true
    if (!uri.rawUserInfo.isNullOrEmpty()) return true
    return uri.rawQuery.orEmpty().split('&').any { pair ->
        val name = pair.substringBefore('=').lowercase()
        name in secretNames || secretWords.any { it in name }
    }
}
