// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.sources

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import tv.halko.app.provider.CodeSignIn

/**
 * What a sign-in form needs to offer signing in with a code beside the username and password
 * ([tv.halko.app.provider.CodeSignIn]). [onStart] is given the address entered.
 */
class CodeSignInOffer(
    private val signIn: CodeSignIn,
    val onStart: (address: String) -> Unit,
) {
    val offNote: String get() = signIn.offNote

    suspend fun enabled(values: Map<String, String>): Boolean? = try {
        signIn.enabled(values)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    companion object {
        const val LABEL = "Sign in with a code"
        const val DETAIL = "No password needed: approve the code on a phone or computer already signed in to this server."

        /** Asked this long after the address stops changing, so typing doesn't ask the server at each letter. */
        const val CHECK_AFTER_MS = 800L
    }
}

/**
 * Whether the server at [address] allows signing in with a code: null while unknown (no address yet, still asking, or
 * no answer), so the form shows nothing. Asked again whenever the address changes.
 */
@Composable
fun codeSignInAllowed(offer: CodeSignInOffer?, address: String, values: () -> Map<String, String>): Boolean? {
    var allowed by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(offer, address) {
        allowed = null
        if (offer == null || address.isBlank()) return@LaunchedEffect
        delay(CodeSignInOffer.CHECK_AFTER_MS)
        allowed = offer.enabled(values())
    }
    return allowed
}
