// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.webui

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import tv.halko.app.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** What the TV shows on Settings › Web configuration. */
data class WebUiStatus(
    val enabled: Boolean = false,
    val running: Boolean = false,
    val addresses: List<String> = emptyList(),
    val code: String = "",
    val sessions: Int = 0,
    val error: String? = null,
) {
    /**
     * The first address with the pairing code, for the QR code on the TV: scanning it opens the page and pairs. The
     * code goes after '#', which a browser keeps to itself and never sends, so it stays out of requests and any log;
     * the page sends it once through the usual pairing call and then takes it out of the address bar.
     */
    val pairingLink: String?
        get() = addresses.firstOrNull()?.takeIf { running && code.isNotEmpty() }?.let { "$it/#pair=$code" }
}

/**
 * The browser-based configuration tool.
 *
 * Off by default. When on, Halko serves a web app on the local network. A browser gets in by
 * entering the one-time code shown on the TV, which then hands it a session cookie. The code
 * changes after every successful pairing and after [MAX_FAILURES] wrong guesses, so it can't be
 * brute-forced. Sessions last [SESSION_MS] and can all be revoked from the TV.
 */
class WebUiManager(
    private val context: Context,
    private val dataStore: DataStore<Preferences>,
    internal val container: AppContainer,
    private val scope: CoroutineScope,
) {
    private val random = SecureRandom()
    private val prefs = context.getSharedPreferences("webui_sessions", Context.MODE_PRIVATE)
    private var server: WebUiServer? = null
    private val guard = PairingGuard(maxFailures = MAX_FAILURES)

    /** Words typed on the page's Search box, for this device's Search while Halko is in front. */
    val remoteSearch = RemoteSearch()

    val enabled: StateFlow<Boolean> = dataStore.data.map { it[ENABLED] ?: false }
        .stateIn(scope, SharingStarted.Eagerly, false)

    private val _status = MutableStateFlow(WebUiStatus())
    val status: StateFlow<WebUiStatus> = _status.asStateFlow()

    fun start() {
        scope.launch {
            enabled.collect { on -> if (on) startServer() else stopServer() }
        }
    }

    /** Turning it off also signs every browser out, so turning it on again later needs the code on the TV. */
    suspend fun setEnabled(on: Boolean) {
        dataStore.edit { it[ENABLED] = on }
        if (!on) revokeAll()
    }

    @Synchronized
    private fun startServer() {
        if (server != null) return
        pruneSessions()
        val s = WebUiServer(PORT, this, context.assets)
        try {
            s.start(SOCKET_TIMEOUT_MS, true)
            server = s
            _status.value = WebUiStatus(enabled = true, running = true, addresses = addresses(), code = newCode(), sessions = sessionCount())
        } catch (e: Exception) {
            Log.w(TAG, "Web configuration server failed to start", e)
            _status.value = WebUiStatus(enabled = true, error = "Couldn't start on port $PORT: ${e.message}")
        }
    }

    @Synchronized
    private fun stopServer() {
        server?.stop()
        server = null
        _status.value = WebUiStatus()
    }

    /** Re-reads the network addresses (e.g. after Wi-Fi changes) and counts the browsers still signed in. */
    fun refreshAddresses() {
        _status.value = _status.value.copy(addresses = addresses(), sessions = sessionCount())
    }

    /** Signs every browser out. */
    fun revokeAll() {
        prefs.edit().clear().apply()
        _status.value = _status.value.copy(sessions = 0)
    }

    // ---- pairing -------------------------------------------------------------------------------

    private fun newCode(): String = (0 until CODE_LENGTH).joinToString("") { random.nextInt(10).toString() }

    /** Checks [attempt] against the code on screen; on success returns a new session token. */
    @Synchronized
    internal fun pair(attempt: String): PairResult {
        val code = _status.value.code
        if (code.isEmpty()) return PairResult.Failed("Pairing isn't available.")
        guard.waitMs().takeIf { it > 0 }?.let { wait ->
            return PairResult.Failed("Too many wrong codes. Try again in ${minutes(wait)}.")
        }
        val ok = MessageDigest.isEqual(attempt.filter(Char::isDigit).toByteArray(), code.toByteArray())
        if (!ok) {
            if (guard.failed()) {
                _status.value = _status.value.copy(code = newCode())
                return PairResult.Failed("Too many wrong codes. Try again in ${minutes(guard.waitMs())} with the new code on the TV.")
            }
            return PairResult.Failed("That code isn't right. Check the code on the TV.")
        }
        guard.succeeded()
        val token = ByteArray(32).also(random::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        prefs.edit().putLong(hash(token), System.currentTimeMillis() + SESSION_MS).apply()
        _status.value = _status.value.copy(code = newCode(), sessions = sessionCount())
        return PairResult.Paired(token)
    }

    private fun minutes(ms: Long): String {
        val m = ((ms + 59_999) / 60_000).coerceAtLeast(1)
        return if (m == 1L) "a minute" else "$m minutes"
    }

    internal fun isValidSession(token: String?): Boolean {
        if (token.isNullOrBlank()) return false
        val key = hash(token)
        val expires = prefs.getLong(key, 0L)
        if (expires > System.currentTimeMillis()) return true
        if (prefs.contains(key)) {
            // Ended while nobody looked: forget it, so the TV stops counting it as signed in.
            prefs.edit().remove(key).apply()
            _status.value = _status.value.copy(sessions = sessionCount())
        }
        return false
    }

    internal fun endSession(token: String?) {
        if (token.isNullOrBlank()) return
        prefs.edit().remove(hash(token)).apply()
        _status.value = _status.value.copy(sessions = sessionCount())
    }

    private fun pruneSessions() {
        val now = System.currentTimeMillis()
        val editor = prefs.edit()
        prefs.all.forEach { (k, v) -> if ((v as? Long ?: 0L) <= now) editor.remove(k) }
        editor.apply()
    }

    private fun sessionCount(): Int {
        val now = System.currentTimeMillis()
        return prefs.all.values.count { (it as? Long ?: 0L) > now }
    }

    private fun hash(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun addresses(): List<String> = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filter { it.isSiteLocalAddress }
            .map { "http://${it.hostAddress}:$PORT" }
            .distinct()
    } catch (_: Exception) {
        emptyList()
    }

    internal sealed interface PairResult {
        data class Paired(val token: String) : PairResult
        data class Failed(val message: String) : PairResult
    }

    companion object {
        const val PORT = 8642
        const val CODE_LENGTH = 8
        const val MAX_FAILURES = 5
        const val SESSION_MS = 12 * 60 * 60 * 1000L
        private const val SOCKET_TIMEOUT_MS = 15_000
        private const val TAG = "WebUi"
        private val ENABLED = booleanPreferencesKey("webui_enabled")
    }
}
