// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.halko.app.data.ProfileManager
import tv.halko.app.provider.SignInExpiredException
import java.io.File
import java.security.KeyStoreException
import javax.crypto.AEADBadTagException

class TrackerTokensTest {
    @get:Rule val folder = TemporaryFolder()

    /** Whether Trakt shows as signed in before and after a token is asked for, when opening the sign-in fails with [failure]. */
    private fun signedInBeforeAndAfter(failure: Exception): Pair<Boolean, Boolean> = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "sync.preferences_pb") }
            store.edit {
                it[stringPreferencesKey("trakt_client_id")] = "client-1"
                it[stringPreferencesKey("trakt_tokens")] = "enc1:c2VhbGVk"
                it[stringPreferencesKey("trakt_account")] = "Den"
            }
            val accounts = TrackerAccounts(store, MutableStateFlow(ProfileManager.DEFAULT_ID), OkHttpClient(), scope, open = { throw failure }) { _, _ -> }
            fun signedIn() = runBlocking { accounts.read(store.data.first(), ProfileManager.DEFAULT_ID).getValue(Tracker.TRAKT).signedIn }
            val before = signedIn()
            val token = accounts.tokenSource(Tracker.TRAKT, ProfileManager.DEFAULT_ID) ?: error("no token source")
            try {
                token()
                fail("a sign-in that can't be opened must not give a token")
            } catch (e: SignInExpiredException) {
                // expected
            }
            before to signedIn()
        } finally {
            scope.cancel()
        }
    }

    /**
     * Settings restored onto another device keep the sealed sign-in, but not the device key that opens it. Using it
     * signs the service out, so Settings stops showing it as signed in.
     */
    @Test
    fun aSignInSealedWithAnotherDevicesKeyIsSignedOut() {
        assertEquals(true to false, signedInBeforeAndAfter(AEADBadTagException("wrong key")))
    }

    @Test
    fun aSignInThatFailsToOpenForAnotherReasonIsKept() {
        assertEquals(true to true, signedInBeforeAndAfter(KeyStoreException("busy")))
    }
}
