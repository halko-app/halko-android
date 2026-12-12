// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.DeviceCode
import tv.halko.app.provider.DeviceCodeAuth
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.ServerAddress
import tv.halko.app.provider.SourceConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException

/**
 * Silo TV sign-in: the server issues an eight-digit code that the user approves on
 * the server's /activate page (or by scanning the QR code in the Silo app).
 */
internal class SiloAuth(
    private val client: OkHttpClient,
    private val host: HostContext,
    pasted: HttpUrl,
) : DeviceCodeAuth {

    // The address in use: the pasted one, or a shorter one once the server has answered there (see start).
    private var base: HttpUrl = pasted
    private var http = SiloHttp(client, host, pasted)

    override suspend fun start(): DeviceCode {
        http = findServer(client, host, base)
        base = http.base
        val body = SiloJson.encodeToString(
            DeviceStartBody.serializer(),
            // The approval page shows only this name, so it says which app is asking as well as where from.
            DeviceStartBody(
                deviceName = "${SiloHttp.CLIENT_NAME} ${host.appVersion} on ${host.deviceName}".take(128),
                devicePlatform = SiloHttp.platform(host),
            ),
        )
        val start = http.post("/api/v2/auth/device/start", body, DeviceStart.serializer())
        return DeviceCode(
            userCode = formatUserCode(start.userCode),
            verificationUrl = start.verificationUri,
            expiresAtEpochMs = System.currentTimeMillis() + start.expiresIn * 1000L,
            pollIntervalMs = start.interval.coerceAtLeast(2) * 1000L,
            state = mapOf(STATE_DEVICE_CODE to start.deviceCode),
        )
    }

    override suspend fun poll(code: DeviceCode): List<SourceConfig>? {
        val body = SiloJson.encodeToString(DevicePollBody.serializer(), DevicePollBody(code.state.getValue(STATE_DEVICE_CODE)))
        val poll = http.post("/api/v2/auth/device/poll", body, DevicePoll.serializer())
        return when (poll.status) {
            "pending" -> null
            "approved" -> {
                val tokens = poll.tokens ?: throw ProviderException("Silo approved the sign-in but sent no credentials.")
                listOf(configFor(tokens))
            }
            "denied" -> throw ProviderException("The sign-in was declined on the Silo server.")
            else -> throw ProviderException("The code expired. Try again for a new one.")
        }
    }

    /**
     * A full account login can act as any household profile. Until Halko profiles can
     * be linked to Silo profiles, use the primary profile, or the first without a PIN.
     */
    private suspend fun configFor(tokens: Tokens): SourceConfig {
        val authed = SiloHttp(client, host, base, SiloCredentials(tokens.accessToken, tokens.refreshToken, null, onRotate = {}))
        val profiles = authed.get("/api/v2/profiles", emptyMap(), ProfileList.serializer()).items
        val profile = pickProfile(profiles)
            ?: throw ProviderException("Every profile on this Silo account is PIN-protected. PIN support is coming soon.")
        val serverName = SiloSource.serverName(authed)
        return SourceConfig(
            id = SourceId("${SiloSourceFactory.KIND}:${base.host}:${base.port}:${profile.id}"),
            factoryKind = SiloSourceFactory.KIND,
            // The server's own name, never its address; the app numbers a second one.
            displayName = serverName ?: "Silo",
            values = mapOf(
                SiloKeys.URL to base.toString(),
                SiloKeys.ACCESS_TOKEN to tokens.accessToken,
                SiloKeys.REFRESH_TOKEN to tokens.refreshToken,
                SiloKeys.PROFILE_ID to profile.id,
            ) + (serverName?.let { mapOf(tv.halko.app.provider.SourceKeys.SERVER_NAME to it) } ?: emptyMap()),
        )
    }

    companion object {
        private const val STATE_DEVICE_CODE = "deviceCode"

        fun pickProfile(profiles: List<SiloProfile>): SiloProfile? =
            profiles.filterNot { it.hasPin }.let { open -> open.firstOrNull { it.isPrimary } ?: open.firstOrNull() }

        /** Silo shows its eight-digit codes as 4+4. */
        fun formatUserCode(code: String): String {
            val digits = code.filter { it.isLetterOrDigit() }
            return if (digits.length == 8) "${digits.take(4)} ${digits.drop(4)}" else code
        }

        /** The Silo server at what was [entered]. Throws [ProviderException] when none answers. */
        suspend fun findServer(client: OkHttpClient, host: HostContext, entered: String): SiloHttp =
            findServer(client, host, parseServerUrl(entered) ?: throw ProviderException("Enter the server's address."))

        /** A copied browser address often has extra on the end: tries it, then each shorter path down to the host. */
        suspend fun findServer(client: OkHttpClient, host: HostContext, pasted: HttpUrl): SiloHttp {
            var failure: ProviderException? = null
            for (path in ServerAddress.pathsToTry(pasted.encodedPath)) {
                val candidate = pasted.newBuilder().encodedPath(path).build()
                val http = SiloHttp(client, host, candidate)
                try {
                    http.get("/api/v2/system/info", emptyMap(), SystemInfo.serializer())
                    return http
                } catch (e: IOException) {
                    val error = ProviderException("Couldn't reach a Silo server at ${candidate.toString().trimEnd('/')}.", e)
                    if (ServerAddress.isUnreachable(e)) throw error
                    failure = failure ?: error
                }
            }
            throw failure ?: ProviderException("Couldn't reach a Silo server.")
        }

        /** Accepts "nas.local", "192.168.1.5:8090" or a full URL; defaults to http and port 8090. */
        fun parseServerUrl(input: String): HttpUrl? {
            val trimmed = input.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            val withScheme = if ("://" in trimmed) trimmed else "http://$trimmed"
            val url = withScheme.toHttpUrlOrNull()?.newBuilder()?.query(null)?.fragment(null)?.build() ?: return null
            val explicitPort = Regex("^[a-zA-Z]+://([^/?#@]*@)?(\\[[^\\]/?#]*\\]|[^/?#@\\[:]*):\\d+(?=[/?#]|$)").containsMatchIn(withScheme)
            return if (!explicitPort && url.scheme == "http") url.newBuilder().port(DEFAULT_PORT).build() else url
        }

        private const val DEFAULT_PORT = 8090
    }
}
