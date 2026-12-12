// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import tv.halko.app.provider.CodeExpiredException
import tv.halko.app.provider.CodeSignIn
import tv.halko.app.provider.DeviceCode
import tv.halko.app.provider.DeviceCodeAuth
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SourceConfig

/**
 * Jellyfin's Quick Connect: the server gives Halko a short code, someone already signed in to the server on another
 * device approves it, and Halko signs in as that user without a password.
 */
internal class JfQuickConnect(
    private val factory: JellyfinSourceFactory,
    private val host: HostContext,
    private val now: () -> Long = System::currentTimeMillis,
) : CodeSignIn {

    override val offNote = "Quick Connect is off on this server, so sign in with your username and password."

    override suspend fun enabled(input: Map<String, String>): Boolean? {
        if (input[JfKeys.URL].isNullOrBlank()) return null
        return try {
            isOn(factory.findServer(input, host) { host.clientId }.http)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    override fun auth(input: Map<String, String>): DeviceCodeAuth = Auth(input)

    private suspend fun isOn(http: JellyfinHttp): Boolean = try {
        http.get("QuickConnect/Enabled").trim().equals("true", ignoreCase = true)
    } catch (e: JfHttpException) {
        // A server too old to have Quick Connect doesn't know the address.
        if (e.code == 404) false else throw e
    }

    private inner class Auth(private val input: Map<String, String>) : DeviceCodeAuth {
        override val renewsExpiredCode = false

        override suspend fun start(): DeviceCode {
            // One device id per install, server and Halko profile for code sign-ins: signing in again replaces this
            // profile's earlier session there instead of adding another device, and two profiles signed in as different
            // users don't end each other's sessions. The server's user isn't known until the code is approved, so it
            // can't be the per-user id a password sign-in uses; the marker can't be a username, so it never is one.
            val profile = input[CodeSignIn.PROFILE].orEmpty()
            val server = factory.findServer(input, host) { base -> JellyfinSourceFactory.deviceId(host.clientId, base, "$CODE_DEVICE$profile") }
            if (!isOn(server.http)) throw ProviderException(OFF)
            val result = try {
                initiate(server.http)
            } catch (e: JfHttpException) {
                throw ProviderException(if (e.code == 401 || e.code == 403) OFF else "Jellyfin couldn't make a code (HTTP ${e.code}). Try again.", e)
            }
            val code = result.code?.takeIf { it.isNotBlank() }
            val secret = result.secret?.takeIf { it.isNotBlank() }
            if (code == null || secret == null) throw ProviderException("Jellyfin didn't send a code. Try again.")
            return DeviceCode(
                userCode = code,
                verificationUrl = server.base.toString(),
                expiresAtEpochMs = now() + CODE_LIFE_MS,
                pollIntervalMs = POLL_MS,
                state = mapOf(
                    SECRET to secret,
                    JfKeys.URL to server.base.toString(),
                    JfKeys.DEVICE_ID to server.http.deviceId,
                    SERVER_NAME to server.info.serverName.orEmpty(),
                    SERVER_ID to server.info.id.orEmpty(),
                ),
                instructions = "On a phone or computer already signed in to this server, open Settings › Quick Connect " +
                    "and enter this code.",
            )
        }

        /** Newer servers make a code with POST; older ones only with GET. */
        private suspend fun initiate(http: JellyfinHttp): JfQuickConnectResult {
            val body = try {
                http.post("QuickConnect/Initiate")
            } catch (e: JfHttpException) {
                if (e.code != 404 && e.code != 405) throw e
                http.get("QuickConnect/Initiate")
            }
            return JfJson.decodeFromString(JfQuickConnectResult.serializer(), body)
        }

        override suspend fun poll(code: DeviceCode): List<SourceConfig>? {
            val secret = code.state.getValue(SECRET)
            val base = code.state.getValue(JfKeys.URL).toHttpUrl()
            val http = JellyfinHttp(factory.client, host, JfFlavour.JELLYFIN, base, deviceId = code.state.getValue(JfKeys.DEVICE_ID))
            val status = try {
                JfJson.decodeFromString(JfQuickConnectResult.serializer(), http.get("QuickConnect/Connect", mapOf("secret" to secret)))
            } catch (e: JfHttpException) {
                // The server forgets a code once it runs out.
                if (e.code == 404) throw CodeExpiredException(EXPIRED)
                // A refusal is an answer, not a dropped connection: end the sign-in now.
                // Any other refusal (4xx) too; a busy server (408, 429, 5xx) is waited out like a dropped connection.
                if (e.code in 400..499 && e.code != 408 && e.code != 429) throw ProviderException(REFUSED, e)
                throw e
            }
            if (!status.authenticated) return null

            val auth = try {
                val body = JfJson.encodeToString(JfQuickConnectSecret.serializer(), JfQuickConnectSecret(secret))
                JfJson.decodeFromString(JfAuthResult.serializer(), http.post("Users/AuthenticateWithQuickConnect", json = body))
            } catch (e: JfHttpException) {
                throw ProviderException(
                    if (e.code == 404) EXPIRED else "Jellyfin didn't accept the code. Get a new code and try again.",
                    e,
                )
            }
            val info = JfPublicInfo(
                serverName = code.state[SERVER_NAME]?.takeIf { it.isNotBlank() },
                id = code.state[SERVER_ID]?.takeIf { it.isNotBlank() },
            )
            return listOf(factory.sourceConfig(base, info, auth, username = "", deviceId = http.deviceId))
        }
    }

    companion object {
        /** Jellyfin forgets a code ten minutes after it was made. */
        const val CODE_LIFE_MS = 10 * 60_000L
        const val POLL_MS = 5_000L
        private const val SECRET = "secret"
        /** In place of a username in the device id; a "|" can't be in a Jellyfin username. */
        private const val CODE_DEVICE = "|quick-connect|"
        private const val SERVER_NAME = "serverName"
        private const val SERVER_ID = "serverId"
        private const val OFF = "Quick Connect is off on this server. Sign in with your username and password instead."
        private const val EXPIRED = "This code has expired."
        private const val REFUSED = "Jellyfin refused this sign-in. Get a new code and try again."
    }
}

@Serializable
internal data class JfQuickConnectResult(
    @SerialName("Secret") val secret: String? = null,
    @SerialName("Code") val code: String? = null,
    @SerialName("Authenticated") val authenticated: Boolean = false,
)

@Serializable
internal data class JfQuickConnectSecret(@SerialName("Secret") val secret: String)
