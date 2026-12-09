// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import tv.halko.app.data.CryptoBox
import tv.halko.app.data.ProfileManager
import tv.halko.app.discover.SeerrLogins
import tv.halko.app.discover.SeerrSession
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.jellyfin.JellyfinSourceFactory
import tv.halko.app.provider.jellyfin.JfKeys
import tv.halko.app.provider.plex.PlexKeys

/** How a profile signs in to Seerr. */
sealed interface SeerrSignIn {
    /** With the Plex token the profile already holds: nothing to type. */
    data class Plex(val token: String) : SeerrSignIn

    /** With a password the viewer types once; [user] fills the name in when the profile's server gives one. */
    data class Password(val user: String?, val email: Boolean) : SeerrSignIn

    /** Seerr takes no sign-in this profile can make; [why] says so. */
    data class Unavailable(val why: String) : SeerrSignIn
}

/** What the sign-in dialog asks for. */
data class SeerrPrompt(val user: String, val email: Boolean, val error: String? = null)

/** Asked of the viewer before a Seerr request can go: sign in first. */
class SeerrSignInNeeded(val prompt: SeerrPrompt) : ProviderException("Sign in to Seerr to request.")

/**
 * Each profile's own Seerr sign-in, kept encrypted on this device. Nothing here can act for another profile, and nothing
 * acts as Seerr's admin.
 */
class SeerrAccounts(internal val dataStore: DataStore<Preferences>, private val activeProfile: Flow<String>) {

    /** The active profile's Seerr sign-in, or null. */
    val active: Flow<SeerrSession?> = combine(dataStore.data, activeProfile) { p, id -> decode(p[key(id)]) }

    /** Whether Seerr ended the active profile's sign-in and it hasn't signed in again: requests and their news have stopped. */
    val ended: Flow<Boolean> = combine(dataStore.data, activeProfile) { p, id -> p[endedKey(id)] != null }

    suspend fun session(profileId: String): SeerrSession? = decode(dataStore.data.first()[key(profileId)])

    suspend fun save(profileId: String, session: SeerrSession) {
        dataStore.edit {
            it[key(profileId)] = CryptoBox.encrypt(encode(session))
            it.remove(endedKey(profileId))
        }
    }

    /**
     * Deletes the sign-ins of profiles not in [keep]: those left by a removal whose clean-up didn't finish. The default
     * profile's keys carry no scope and are never touched; nothing is deleted when [keep] is empty.
     */
    suspend fun keepOnly(keep: () -> Set<String>) {
        dataStore.edit { p ->
            val ids = keep()
            if (ids.isEmpty()) return@edit
            p.asMap().keys.map { it.name }
                .filter { n -> (n.startsWith(BASE) || n.startsWith(ENDED)) && '@' in n && n.substringAfterLast('@') !in ids }
                .forEach { p.remove(stringPreferencesKey(it)) }
        }
    }

    /** Deletes the profile's sign-in from this device (profile removal, or signing out). */
    suspend fun forget(profileId: String) {
        dataStore.edit {
            it.remove(key(profileId))
            it.remove(endedKey(profileId))
        }
    }

    /**
     * Seerr no longer takes the profile's sign-in: it is deleted, and the profile is told until it signs in again. With
     * [refused] (the refused sign-in's cookie), nothing changes if the profile has signed in again since. Returns whether
     * it ended.
     */
    suspend fun end(profileId: String, refused: String? = null): Boolean {
        var ended = false
        dataStore.edit {
            if (refused != null && it[key(profileId)] != null && decode(it[key(profileId)])?.cookie != refused) return@edit
            it.remove(key(profileId))
            it[endedKey(profileId)] = "1"
            ended = true
        }
        return ended
    }


    private fun decode(stored: String?): SeerrSession? {
        val o = stored?.let { runCatching { CryptoBox.decrypt(it) }.getOrNull() }
            ?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() } as? JsonObject ?: return null
        fun text(name: String) = (o[name] as? JsonPrimitive)?.content
        val cookie = text("cookie")?.takeIf { it.isNotEmpty() } ?: return null
        return SeerrSession(cookie, text("id")?.toLongOrNull() ?: return null, text("name").orEmpty())
    }

    companion object {
        private const val BASE = "discover_seerr_session"
        private const val ENDED = "discover_seerr_ended"

        private fun key(profileId: String) = stringPreferencesKey(BASE + ProfileManager.scope(profileId))
        private fun endedKey(profileId: String) = stringPreferencesKey(ENDED + ProfileManager.scope(profileId))

        /** Deletes every profile's sign-in, inside the edit that changes the Seerr they were made on. */
        fun clearAll(p: androidx.datastore.preferences.core.MutablePreferences) {
            p.asMap().keys.map { it.name }
                .filter { n -> listOf(BASE, ENDED).any { n == it || n.startsWith("$it@") } }
                .forEach { p.remove(stringPreferencesKey(it)) }
        }

        private fun encode(s: SeerrSession) = buildJsonObject {
            put("cookie", s.cookie)
            put("id", s.userId.toString())
            put("name", s.name)
        }.toString()

        /**
         * How a profile with [servers] signs in to a Seerr that allows [logins]: with its Plex token when Seerr uses Plex,
         * otherwise with a password, its Jellyfin or Emby user name filled in when it has that server.
         */
        fun signInFor(logins: SeerrLogins, servers: List<SourceConfig>): SeerrSignIn {
            if (logins.mediaServer !in SeerrLogins.PLEX..SeerrLogins.EMBY) {
                return SeerrSignIn.Unavailable("Seerr isn't set up yet. Finish its set-up, then try again.")
            }
            if (logins.mediaServerLogin && logins.mediaServer == SeerrLogins.PLEX) {
                val token = servers.filter { it.factoryKind == tv.halko.app.provider.plex.PlexSourceFactory.KIND }
                    .firstNotNullOfOrNull { c -> (c.values[PlexKeys.USER_TOKEN] ?: c.values[PlexKeys.ACCOUNT_TOKEN])?.takeIf { it.isNotBlank() } }
                if (token != null) return SeerrSignIn.Plex(token)
            }
            if (logins.mediaServerLogin && logins.mediaServer != SeerrLogins.PLEX) {
                val kind = if (logins.mediaServer == SeerrLogins.EMBY) JellyfinSourceFactory.EMBY else JellyfinSourceFactory.JELLYFIN
                val user = servers.filter { it.factoryKind == kind }
                    .firstNotNullOfOrNull { c -> (c.values[JfKeys.USERNAME] ?: c.values[JfKeys.USER_NAME])?.takeIf { it.isNotBlank() } }
                return SeerrSignIn.Password(user, email = false)
            }
            if (logins.localLogin) return SeerrSignIn.Password(null, email = true)
            return SeerrSignIn.Unavailable(
                if (logins.mediaServerLogin) "Seerr signs in with Plex. Add your Plex server to this profile first."
                else "Signing in is turned off in Seerr.",
            )
        }
    }
}
