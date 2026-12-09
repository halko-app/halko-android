// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.discover.SeerrLogins
import tv.halko.app.provider.SourceConfig

class SeerrSignInForTest {
    private fun server(kind: String, vararg values: Pair<String, String>) = SourceConfig(SourceId("$kind-1"), kind, "Den", mapOf(*values))

    private val plexSeerr = SeerrLogins(SeerrLogins.PLEX, mediaServerLogin = true, localLogin = false)
    private val jellyfinSeerr = SeerrLogins(SeerrLogins.JELLYFIN, mediaServerLogin = true, localLogin = false)

    @Test
    fun `a Plex profile signs in with its own Plex user's token`() {
        val home = server("plex", "accountToken" to "account", "userToken" to "home-user")
        assertEquals(SeerrSignIn.Plex("home-user"), SeerrAccounts.signInFor(plexSeerr, listOf(home)))
        val owner = server("plex", "accountToken" to "account")
        assertEquals(SeerrSignIn.Plex("account"), SeerrAccounts.signInFor(plexSeerr, listOf(owner)))
    }

    @Test
    fun `a Jellyfin profile is asked its password, with its user name filled in`() {
        val jf = server("jellyfin", "username" to "sam")
        assertEquals(SeerrSignIn.Password("sam", email = false), SeerrAccounts.signInFor(jellyfinSeerr, listOf(jf)))
        assertEquals(SeerrSignIn.Password(null, email = false), SeerrAccounts.signInFor(jellyfinSeerr, emptyList()))
    }

    @Test
    fun `an Emby Seerr fills in the Emby user, not a Jellyfin one`() {
        val emby = SeerrLogins(SeerrLogins.EMBY, mediaServerLogin = true, localLogin = false)
        val servers = listOf(server("jellyfin", "username" to "jf-user"), server("emby", "username" to "emby-user"))
        assertEquals(SeerrSignIn.Password("emby-user", email = false), SeerrAccounts.signInFor(emby, servers))
    }

    @Test
    fun `without a Plex server, a Plex Seerr's own accounts are used when it allows them`() {
        val both = plexSeerr.copy(localLogin = true)
        assertEquals(SeerrSignIn.Password(null, email = true), SeerrAccounts.signInFor(both, emptyList()))
        assertTrue(SeerrAccounts.signInFor(plexSeerr, emptyList()) is SeerrSignIn.Unavailable)
    }

    @Test
    fun `a Seerr not yet set up says so, whatever the profile has`() {
        val fresh = SeerrLogins(mediaServer = 4, mediaServerLogin = true, localLogin = true)
        val how = SeerrAccounts.signInFor(fresh, listOf(server("plex", "accountToken" to "account")))
        assertEquals(SeerrSignIn.Unavailable("Seerr isn't set up yet. Finish its set-up, then try again."), how)
    }

    @Test
    fun `a Seerr with sign-in turned off says so`() {
        val off = SeerrLogins(SeerrLogins.JELLYFIN, mediaServerLogin = false, localLogin = false)
        assertEquals(SeerrSignIn.Unavailable("Signing in is turned off in Seerr."), SeerrAccounts.signInFor(off, emptyList()))
    }
}
