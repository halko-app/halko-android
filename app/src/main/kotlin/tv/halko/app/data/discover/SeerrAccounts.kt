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

/**
 * What the sign-in dialog asks for, and which Seerr ([seerrId]) it signs in to. [serves] names the server it serves, whose
 * account it signs in with; [emailToo] when Seerr also takes accounts made in Seerr itself, offered as the other way in.
 */
data class SeerrPrompt(
    val user: String,
    val email: Boolean,
    val error: String? = null,
    val seerrId: String = "",
    val serves: String? = null,
    val emailToo: Boolean = false,
    /** After a failed try: the way it was tried (email or not) and the name typed, so the dialog comes back as it was left. */
    val triedEmail: Boolean? = null,
    val triedUser: String? = null,
    /** Where the password goes ([SeerrClient.place]), shown so an address nobody expected can be seen before typing it. */
    val address: String? = null,
)

/** Asked of the viewer before a Seerr request can go: sign in first. */
class SeerrSignInNeeded(val prompt: SeerrPrompt) : ProviderException("Sign in to Seerr to request.")

/**
 * Each profile's own sign-in to each Seerr, kept encrypted on this device. Nothing here can act for another profile, and
 * nothing acts as Seerr's admin.
 */
class SeerrAccounts(internal val dataStore: DataStore<Preferences>, private val activeProfile: Flow<String>) {

    /** The active profile's sign-ins, by Seerr. */
    val active: Flow<Map<String, SeerrSession>> = combine(dataStore.data, activeProfile) { p, id ->
        val scope = ProfileManager.scope(id)
        p.asMap().keys.mapNotNull { k -> seerrOf(k.name, BASE, scope)?.let { seerr -> decode(p[stringPreferencesKey(k.name)])?.let { seerr to it } } }.toMap()
    }

    /** The Seerr servers that ended the active profile's sign-in, which it hasn't signed in to again: requests and their news have stopped there. */
    val ended: Flow<Set<String>> = combine(dataStore.data, activeProfile) { p, id ->
        val scope = ProfileManager.scope(id)
        p.asMap().keys.mapNotNull { k -> seerrOf(k.name, ENDED, scope) }.toSet()
    }

    suspend fun session(seerrId: String, profileId: String): SeerrSession? = decode(dataStore.data.first()[key(seerrId, profileId)])

    suspend fun save(seerrId: String, profileId: String, session: SeerrSession) {
        dataStore.edit {
            it[key(seerrId, profileId)] = CryptoBox.encrypt(encode(session))
            it.remove(endedKey(seerrId, profileId))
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

    /** Deletes the profile's sign-in to one Seerr from this device (signing out). */
    suspend fun forget(seerrId: String, profileId: String) {
        dataStore.edit {
            it.remove(key(seerrId, profileId))
            it.remove(endedKey(seerrId, profileId))
        }
    }

    /** Deletes the profile's sign-ins to every Seerr (the profile is removed). */
    suspend fun forget(profileId: String) {
        val scope = ProfileManager.scope(profileId)
        dataStore.edit { p ->
            p.asMap().keys.map { it.name }
                .filter { n -> seerrOf(n, BASE, scope) != null || seerrOf(n, ENDED, scope) != null }
                .forEach { p.remove(stringPreferencesKey(it)) }
        }
    }

    /**
     * Seerr no longer takes the profile's sign-in: it is deleted, and the profile is told until it signs in again. With
     * [refused] (the refused sign-in's cookie), nothing changes if the profile has signed in again since. Returns whether
     * it ended.
     */
    suspend fun end(seerrId: String, profileId: String, refused: String? = null): Boolean {
        var ended = false
        dataStore.edit {
            val k = key(seerrId, profileId)
            if (refused != null && it[k] != null && decode(it[k])?.cookie != refused) return@edit
            it.remove(k)
            it[endedKey(seerrId, profileId)] = "1"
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

        // "discover_seerr_session.<seerr>@<profile>"; the default profile has no "@" part.
        private fun key(seerrId: String, profileId: String) = stringPreferencesKey("$BASE.$seerrId" + ProfileManager.scope(profileId))
        private fun endedKey(seerrId: String, profileId: String) = stringPreferencesKey("$ENDED.$seerrId" + ProfileManager.scope(profileId))

        /** The Seerr a stored key [name] is for, when it is a [base] key of the profile with [scope]; null otherwise. */
        private fun seerrOf(name: String, base: String, scope: String): String? {
            if (!name.startsWith("$base.")) return null
            val rest = name.removePrefix("$base.")
            val seerr = rest.substringBefore('@')
            val keyScope = if ('@' in rest) "@" + rest.substringAfter('@') else ""
            return seerr.takeIf { keyScope == scope && it.isNotEmpty() }
        }

        /** Deletes every profile's sign-in to one Seerr, inside the edit that removes it. */
        fun clearAll(p: androidx.datastore.preferences.core.MutablePreferences, seerrId: String) {
            p.asMap().keys.map { it.name }
                .filter { n -> listOf(BASE, ENDED).any { n == "$it.$seerrId" || n.startsWith("$it.$seerrId@") } }
                .forEach { p.remove(stringPreferencesKey(it)) }
        }

        /**
         * Moves the sign-ins kept from when the household had one Seerr to [seerrId], the entry it becomes, inside the
         * edit that makes that entry.
         */
        fun adoptOld(p: androidx.datastore.preferences.core.MutablePreferences, seerrId: String) {
            p.asMap().keys.map { it.name }
                .filter { n -> listOf(BASE, ENDED).any { n == it || n.startsWith("$it@") } }
                .forEach { n ->
                    val base = n.substringBefore('@')
                    val moved = stringPreferencesKey("$base.$seerrId" + n.removePrefix(base))
                    val k = stringPreferencesKey(n)
                    p[k]?.let { p[moved] = it }
                    p.remove(k)
                }
        }

        private fun encode(s: SeerrSession) = buildJsonObject {
            put("cookie", s.cookie)
            put("id", s.userId.toString())
            put("name", s.name)
        }.toString()

        /**
         * How a profile with [all] its servers signs in to a Seerr that allows [logins]: with its Plex token when Seerr uses
         * Plex, otherwise with a password, its Jellyfin or Emby user name filled in when it has that server. A Seerr tied to
         * one server ([tie]) signs in with the profile's account on that server.
         */
        fun signInFor(logins: SeerrLogins, all: List<SourceConfig>, tie: String? = null): SeerrSignIn {
            val servers = if (tie == null) all else all.filter { SeerrTies.keyOf(it) == tie }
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
