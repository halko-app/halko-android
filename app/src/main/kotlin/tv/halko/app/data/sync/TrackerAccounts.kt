// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import tv.halko.app.BuildConfig
import tv.halko.app.data.CryptoBox
import tv.halko.app.data.IntegrationHelp
import tv.halko.app.data.ProfileManager
import tv.halko.app.data.discover.DiscoverRepository
import tv.halko.app.discover.TmdbAccountService
import tv.halko.app.discover.TmdbSignIn
import tv.halko.app.provider.DeviceSignIn
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.ServiceCode
import tv.halko.app.provider.ServiceTokens
import tv.halko.app.provider.SetupHelp
import tv.halko.app.provider.SignInExpiredException
import tv.halko.app.provider.SyncService
import tv.halko.app.provider.awaitApproval
import tv.halko.app.sync.simkl.SimklApp
import tv.halko.app.sync.simkl.SimklSignIn
import tv.halko.app.sync.simkl.SimklSyncService
import tv.halko.app.sync.trakt.TraktSignIn
import tv.halko.app.sync.trakt.TraktSyncService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.AEADBadTagException

/** A tracking service signed in to with a code. [registerAt] is where an app's client ID comes from. */
enum class Tracker(
    val id: String,
    val label: String,
    val registerAt: String,
    val help: SetupHelp,
    /** The viewer enters an app's client ID for it; otherwise it uses the TMDB key of Settings › Discover. */
    val ownClientId: Boolean = true,
    /** Keeps watched history; otherwise only its watchlist is used. */
    val tracksWatched: Boolean = true,
) {
    TRAKT(TraktSyncService.KIND, "Trakt", "trakt.tv/oauth/applications", IntegrationHelp.TRAKT),
    SIMKL(SimklSyncService.KIND, "Simkl", "simkl.com/settings/developer", IntegrationHelp.SIMKL),
    TMDB(TmdbAccountService.KIND, "TMDB", "themoviedb.org/settings/api", IntegrationHelp.TMDB_ACCOUNT, ownClientId = false, tracksWatched = false),
    ;

    companion object {
        fun of(id: String): Tracker? = entries.firstOrNull { it.id == id }
    }
}

data class TrackerState(
    /** The client ID entered on this device, if any. */
    val ownClientId: String? = null,
    /** The one this build came with, if any. */
    val builtInClientId: String? = null,
    val signedIn: Boolean = false,
    val account: String? = null,
    val lastSyncEpochMs: Long? = null,
) {
    val clientId: String? get() = ownClientId ?: builtInClientId

    /** For TMDB the built-in ID is the viewer's own key: never printed. */
    override fun toString() = "TrackerState(signedIn=$signedIn, account=${account != null}, lastSync=$lastSyncEpochMs)"
}

sealed interface SignInState {
    data object Starting : SignInState
    data class Waiting(val code: ServiceCode) : SignInState
    data class Failed(val message: String) : SignInState
}

@Serializable
private data class StoredTokens(val access: String, val refresh: String? = null, val expiresAt: Long? = null)

/** Sign-ins to Trakt, Simkl and TMDB: one per Halko profile, stored encrypted. The client ID is shared by the profiles. */
class TrackerAccounts(
    private val dataStore: DataStore<Preferences>,
    private val profile: StateFlow<String>,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    /** Opens a sealed sign-in; replaced in tests. */
    private val open: (String) -> String = CryptoBox::decrypt,
    private val onSignedIn: suspend (Tracker, String) -> Unit,
) {
    private class Keys(tracker: Tracker, profileId: String) {
        private val suffix = ProfileManager.scope(profileId)
        val clientId = stringPreferencesKey("${tracker.id}_client_id")
        val tokens = stringPreferencesKey("${tracker.id}_tokens$suffix")
        val account = stringPreferencesKey("${tracker.id}_account$suffix")
        val lastSync = longPreferencesKey("sync_last_${tracker.id}$suffix")
    }

    private val _signIns = MutableStateFlow<Map<Tracker, SignInState>>(emptyMap())
    val signIns: StateFlow<Map<Tracker, SignInState>> = _signIns.asStateFlow()

    private val jobs = ConcurrentHashMap<Tracker, Job>()
    private val refreshing = Mutex()
    private val services = ConcurrentHashMap<String, SyncService>()

    fun read(p: Preferences, profileId: String): Map<Tracker, TrackerState> = Tracker.entries.associateWith { t ->
        val k = Keys(t, profileId)
        TrackerState(
            ownClientId = p[k.clientId].takeIf { t.ownClientId },
            builtInClientId = if (t.ownClientId) builtIn(t) else tmdbKey(p),
            signedIn = p[k.tokens] != null && (t.ownClientId || tmdbKey(p) != null),
            account = p[k.account],
            lastSyncEpochMs = p[k.lastSync],
        )
    }

    suspend fun synced(tracker: Tracker, profileId: String, atEpochMs: Long) {
        val k = Keys(tracker, profileId)
        dataStore.edit { if (it[k.tokens] != null) it[k.lastSync] = atEpochMs }
    }

    /** The signed-in service, or null when [tracker] isn't set up for [profileId]. */
    suspend fun service(tracker: Tracker, profileId: String): SyncService? {
        val state = read(dataStore.data.first(), profileId).getValue(tracker)
        val clientId = state.clientId ?: return null
        if (!state.signedIn) return null
        // Kept, so a service can remember what it has already read.
        return services.getOrPut("${tracker.id}|$profileId|$clientId|${state.account}") {
            service(tracker, clientId) { accessToken(tracker, profileId) }
        }
    }

    /** The viewer's access token for [tracker], refreshed as needed; null when they aren't signed in. */
    suspend fun tokenSource(tracker: Tracker, profileId: String): (suspend () -> String)? {
        val state = read(dataStore.data.first(), profileId).getValue(tracker)
        if (!state.signedIn || state.clientId == null) return null
        return { accessToken(tracker, profileId) }
    }

    /** Changing the client ID signs out: a session belongs to the app it was made for. Returns why an ID was refused, or null. */
    suspend fun setClientId(tracker: Tracker, value: String): String? {
        if (!tracker.ownClientId) return null
        val id = value.trim().takeIf { it.isNotEmpty() }
        if (id != null && !CLIENT_ID.matches(id)) {
            val why = "That doesn't look like a client ID."
            show(tracker, SignInState.Failed(why))
            return why
        }
        val k = Keys(tracker, profile.value)
        if (dataStore.data.first()[k.clientId] == id) return null
        if (id != null) {
            show(tracker, SignInState.Starting)
            check(tracker, id)?.let {
                show(tracker, SignInState.Failed(it))
                return it
            }
            show(tracker, null)
        }
        signOut(tracker)
        dataStore.edit { p ->
            if (id == null) p.remove(k.clientId) else p[k.clientId] = id
            // Other profiles' sessions belong to the old app too.
            p.asMap().keys.filter { it.name.startsWith("${tracker.id}_tokens") }
                .forEach { p.remove(stringPreferencesKey(it.name)) }
        }
        services.clear()
        return null
    }

    /**
     * Null when [tracker] accepts [clientId]; otherwise what's wrong, naming the other service when it's that one's
     * ID. Asking for a sign-in code is the check: an unused code just expires.
     */
    private suspend fun check(tracker: Tracker, clientId: String): String? {
        suspend fun accepts(t: Tracker): Boolean? = try {
            signIn(t, clientId).requestCode()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: ProviderException) {
            false
        } catch (e: Exception) {
            null // couldn't tell
        }
        return when (accepts(tracker)) {
            true, null -> null
            false -> {
                val other = Tracker.entries.first { it != tracker && it.ownClientId }
                if (accepts(other) == true) "That's a ${other.label} client ID. Enter it under ${other.label}."
                else "${tracker.label} didn't accept that client ID. Copy the Client ID (not a secret) from your " +
                    "${tracker.label} app at ${tracker.registerAt}."
            }
        }
    }

    /** Asks for a code and waits for it to be approved; progress is in [signIns]. */
    fun beginSignIn(tracker: Tracker) {
        jobs.remove(tracker)?.cancel()
        val profileId = profile.value
        show(tracker, SignInState.Starting)
        jobs[tracker] = scope.launch {
            try {
                val clientId = read(dataStore.data.first(), profileId).getValue(tracker).clientId
                    ?: throw ProviderException(if (tracker.ownClientId) "Enter the app's client ID first." else "Add your TMDB key in Settings › Discover first.")
                val flow = signIn(tracker, clientId)
                val code = flow.requestCode()
                show(tracker, SignInState.Waiting(code))
                val tokens = flow.awaitApproval(code)
                val account = try {
                    service(tracker, clientId) { tokens.access }.accountName()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    tracker.label
                }
                // The key may have changed while the viewer was approving: a sign-in made with the old one won't work.
                if (read(dataStore.data.first(), profileId).getValue(tracker).clientId != clientId) {
                    throw ProviderException("The ${tracker.label} key changed while you were signing in. Sign in again.")
                }
                val k = Keys(tracker, profileId)
                val sealed = seal(tokens)
                dataStore.edit {
                    it[k.tokens] = sealed
                    it[k.account] = account
                    it.remove(k.lastSync)
                }
                services.clear()
                show(tracker, null)
                onSignedIn(tracker, profileId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProviderException) {
                show(tracker, SignInState.Failed(e.message ?: "Couldn't sign in."))
            } catch (e: Exception) {
                show(tracker, SignInState.Failed("Couldn't reach ${tracker.label}. Check your connection."))
            }
        }
    }

    fun cancelSignIn(tracker: Tracker) {
        jobs.remove(tracker)?.cancel()
        show(tracker, null)
    }

    suspend fun signOut(tracker: Tracker) {
        cancelSignIn(tracker)
        signOut(tracker, profile.value)
    }

    /** Signs a removed profile out of every service and deletes its sign-ins; the shared client IDs stay. */
    suspend fun forget(profileId: String) {
        Tracker.entries.forEach { signOut(it, profileId) }
    }

    private suspend fun signOut(tracker: Tracker, profileId: String) {
        val p = dataStore.data.first()
        val tokens = tokens(p, tracker, profileId)
        val clientId = read(p, profileId).getValue(tracker).clientId
        forget(tracker, profileId)
        if (tokens != null && clientId != null) {
            // Best effort: the session is gone from this device either way.
            try {
                signIn(tracker, clientId).signOut(tokens)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Nothing to tell: it's signed out here.
            }
        }
    }

    /** The service turned the session down before its time: refresh it before the next use. */
    suspend fun markStale(tracker: Tracker, profileId: String) {
        refreshing.withLock {
            val tokens = tokens(dataStore.data.first(), tracker, profileId) ?: return
            val sealed = seal(tokens.copy(expiresAtEpochMs = 0))
            dataStore.edit { it[Keys(tracker, profileId).tokens] = sealed }
        }
    }

    private suspend fun accessToken(tracker: Tracker, profileId: String): String = refreshing.withLock {
        val p = dataStore.data.first()
        val signedOut = "Sign in to ${tracker.label} again."
        val stored = storedTokens(p, tracker, profileId)
        val tokens = stored.getOrNull() ?: run {
            // Settings restored onto another device keep the sealed sign-in but not the device key that opens it:
            // sign out, so the service no longer shows as signed in and isn't tried again. Any other failure to
            // open it may pass, so the sign-in is kept.
            if (stored.exceptionOrNull() is AEADBadTagException) {
                forget(tracker, profileId)
                show(tracker, SignInState.Failed(signedOut))
            }
            throw SignInExpiredException(signedOut)
        }
        val expires = tokens.expiresAtEpochMs ?: return@withLock tokens.access
        if (expires - System.currentTimeMillis() > REFRESH_EARLY_MS) return@withLock tokens.access
        val clientId = read(p, profileId).getValue(tracker).clientId ?: throw SignInExpiredException(signedOut)
        try {
            // A refresh token may work only once, so the new one is stored even if the caller has gone.
            withContext(NonCancellable) {
                val fresh = signIn(tracker, clientId).refresh(tokens)
                val sealed = seal(fresh)
                dataStore.edit { it[Keys(tracker, profileId).tokens] = sealed }
                fresh.access
            }
        } catch (e: SignInExpiredException) {
            forget(tracker, profileId)
            show(tracker, SignInState.Failed(signedOut))
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A reply that couldn't be read may quote itself in its message, tokens and all: never pass that on.
            if (expires > System.currentTimeMillis()) tokens.access
            else throw (e as? java.io.IOException) ?: ProviderException("Couldn't renew the ${tracker.label} sign-in. Try again later.")
        }
    }

    private suspend fun forget(tracker: Tracker, profileId: String) {
        val k = Keys(tracker, profileId)
        dataStore.edit {
            it.remove(k.tokens)
            it.remove(k.account)
            it.remove(k.lastSync)
        }
        services.clear()
    }

    private fun tokens(p: Preferences, tracker: Tracker, profileId: String): ServiceTokens? =
        storedTokens(p, tracker, profileId).getOrNull()

    /** The stored sign-in (null inside when there is none), or why it couldn't be opened. */
    private fun storedTokens(p: Preferences, tracker: Tracker, profileId: String): Result<ServiceTokens?> {
        val sealed = p[Keys(tracker, profileId).tokens] ?: return Result.success(null)
        return runCatching {
            val stored = json.decodeFromString(StoredTokens.serializer(), open(sealed))
            ServiceTokens(stored.access, stored.refresh, stored.expiresAt)
        }
    }

    private fun seal(tokens: ServiceTokens): String =
        CryptoBox.encrypt(json.encodeToString(StoredTokens.serializer(), StoredTokens(tokens.access, tokens.refresh, tokens.expiresAtEpochMs)))

    private fun show(tracker: Tracker, state: SignInState?) {
        _signIns.update { if (state == null) it - tracker else it + (tracker to state) }
    }

    private fun signIn(tracker: Tracker, clientId: String): DeviceSignIn = when (tracker) {
        Tracker.TRAKT -> TraktSignIn(client, clientId, USER_AGENT)
        Tracker.SIMKL -> SimklSignIn(client, SimklApp(clientId, BuildConfig.VERSION_NAME))
        Tracker.TMDB -> TmdbSignIn(client, clientId)
    }

    private fun service(tracker: Tracker, clientId: String, token: suspend () -> String): SyncService = when (tracker) {
        Tracker.TRAKT -> TraktSyncService(client, clientId, USER_AGENT, token)
        Tracker.SIMKL -> SimklSyncService(client, SimklApp(clientId, BuildConfig.VERSION_NAME), token)
        Tracker.TMDB -> TmdbAccountService(client, clientId, session = token)
    }

    private fun builtIn(tracker: Tracker): String? = when (tracker) {
        Tracker.TRAKT -> BuildConfig.TRAKT_CLIENT_ID
        Tracker.SIMKL -> BuildConfig.SIMKL_CLIENT_ID
        Tracker.TMDB -> ""
    }.takeIf { it.isNotEmpty() }

    /** The device's TMDB key, which signs in to TMDB accounts too. */
    private fun tmdbKey(p: Preferences): String? =
        p[DiscoverRepository.TMDB_KEY]?.let { sealed -> runCatching { open(sealed) }.getOrNull() }?.takeIf { it.isNotBlank() }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        val CLIENT_ID = Regex("[A-Za-z0-9_-]{8,128}")
        val USER_AGENT = "Halko/${BuildConfig.VERSION_NAME}"
        const val REFRESH_EARLY_MS = 24 * 60 * 60_000L
    }
}
