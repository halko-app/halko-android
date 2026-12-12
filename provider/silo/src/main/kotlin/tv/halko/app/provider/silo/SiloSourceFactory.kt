// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import tv.halko.app.provider.ConfigField
import tv.halko.app.provider.SetupHelp
import tv.halko.app.provider.DeviceCodeAuth
import tv.halko.app.provider.ExtensionPoint
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.ProviderFactory
import tv.halko.app.provider.RemoteProfile
import tv.halko.app.provider.SourceConfig
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

class SiloSourceFactory(
    private val client: OkHttpClient,
    private val history: SiloHistoryStore? = null,
) : ProviderFactory<MediaSource> {
    override val kind: String = KIND
    override val displayName: String = "Silo"
    override val extensionPoint: ExtensionPoint = ExtensionPoint.MEDIA_SOURCE

    override val configFields: List<ConfigField> = listOf(
        ConfigField(
            SiloKeys.URL,
            "Server address (e.g. 192.168.1.20:8090)",
            ConfigField.Kind.URL,
            hint = "The address you open Silo at in a browser: its IP address or name and port (8090 unless changed). " +
                "Add https:// if the server uses it.",
        ),
    )

    override val setupHelp = SetupHelp(
        steps = listOf(
            "Enter the server's address, as you'd open it in a browser.",
            "Halko shows a code and an address: open it on a phone or computer signed in to Silo, and approve.",
            "Pick the household profile to use; profiles can be switched later.",
        ),
    )

    override fun create(config: SourceConfig, host: HostContext): MediaSource {
        val values = config.values
        val credentials = SiloCredentials(
            accessToken = values.getValue(SiloKeys.ACCESS_TOKEN),
            refreshToken = values.getValue(SiloKeys.REFRESH_TOKEN),
            profileId = values[SiloKeys.PROFILE_ID],
            profileToken = values[SiloKeys.PROFILE_TOKEN],
            onRotate = { tokens ->
                host.updateSecrets(
                    config.id,
                    mapOf(SiloKeys.ACCESS_TOKEN to tokens.accessToken, SiloKeys.REFRESH_TOKEN to tokens.refreshToken),
                )
            },
        )
        return SiloSource(config, SiloHttp(client, host, values.getValue(SiloKeys.URL).toHttpUrl(), credentials), host, history)
    }

    override fun deviceAuth(host: HostContext, input: Map<String, String>): DeviceCodeAuth {
        val url = SiloAuth.parseServerUrl(input[SiloKeys.URL].orEmpty())
            ?: throw ProviderException("Enter the address of your Silo server, e.g. 192.168.1.20:8090.")
        return SiloAuth(client, host, url)
    }

    private fun accountHttp(config: SourceConfig, host: HostContext, credentials: SiloCredentials = accountCredentials(config, host)): SiloHttp =
        SiloHttp(client, host, config.values.getValue(SiloKeys.URL).toHttpUrl(), credentials)

    private fun accountCredentials(config: SourceConfig, host: HostContext): SiloCredentials {
        val values = config.values
        return SiloCredentials(
            accessToken = values.getValue(SiloKeys.ACCESS_TOKEN),
            refreshToken = values.getValue(SiloKeys.REFRESH_TOKEN),
            profileId = null,
            onRotate = { tokens ->
                host.updateSecrets(config.id, mapOf(SiloKeys.ACCESS_TOKEN to tokens.accessToken, SiloKeys.REFRESH_TOKEN to tokens.refreshToken))
            },
        )
    }

    override val takesSecondAddress: Boolean = true

    override suspend fun secondAddress(config: SourceConfig, entered: String, host: HostContext): String {
        val base = SiloAuth.findServer(client, host, entered).base
        // Silo doesn't say which server it is, so the sign-in does: only its own server knows the profile in use.
        val credentials = SiloCredentials(config.values.getValue(SiloKeys.ACCESS_TOKEN), "", profileId = null, onRotate = {})
        val profiles = try {
            SiloHttp(client, host, base, credentials, renews = false).get("/api/v2/profiles", emptyMap(), ProfileList.serializer()).items
        } catch (e: SiloHttpException) {
            // A busy or restarting server (429, 5xx) says nothing about whose server it is; a refusal or no such page does.
            if (e.code !in setOf(401, 403, 404)) throw e
            throw ProviderException("The server at that address doesn't know your sign-in, so it may be a different one.", e)
        }
        if (profiles.none { it.id == config.values[SiloKeys.PROFILE_ID] }) throw ProviderException("That's a different Silo server.")
        return base.toString()
    }

    override fun isAt(config: SourceConfig, address: String, host: HostContext): Boolean = try {
        val url = SiloHttp(client, host, address.toHttpUrl()).url("/api/v2/system/info")
        SiloJson.decodeFromString(SystemInfo.serializer(), SiloHttp.quickRead(client, url)).apiMajor > 0
    } catch (e: Exception) {
        false
    }

    override suspend fun remoteProfiles(config: SourceConfig, host: HostContext): List<RemoteProfile> {
        val current = config.values[SiloKeys.PROFILE_ID]
        return accountHttp(config, host).get("/api/v2/profiles", emptyMap(), ProfileList.serializer()).items.map {
            RemoteProfile(id = it.id, name = it.name, hasPin = it.hasPin, isCurrent = it.id == current)
        }
    }

    override suspend fun switchProfile(config: SourceConfig, profileId: String, pin: String?, host: HostContext): List<SourceConfig> {
        // A refresh during the switch rotates the tokens: the new config takes the ones in use at the end, not the old ones.
        val credentials = accountCredentials(config, host)
        val http = accountHttp(config, host, credentials)
        val profile = http.get("/api/v2/profiles", emptyMap(), ProfileList.serializer()).items.firstOrNull { it.id == profileId }
            ?: throw ProviderException("That profile no longer exists on the server.")
        var token: String? = null
        if (profile.hasPin) {
            if (pin.isNullOrBlank()) throw ProviderException("Enter the PIN for ${profile.name}.")
            val check = http.post(
                "/api/v2/profiles/${profile.id}/verify-pin",
                SiloJson.encodeToString(PinCheck.serializer(), PinCheck(pin)),
                PinVerification.serializer(),
            )
            if (!check.valid) throw ProviderException("That PIN isn't right.")
            token = check.profileToken
        }
        val url = config.values.getValue(SiloKeys.URL).toHttpUrl()
        return listOf(
            config.copy(
                id = tv.halko.app.core.model.SourceId("$KIND:${url.host}:${url.port}:${profile.id}"),
                values = (config.values - SiloKeys.PROFILE_TOKEN) + mapOf(
                    SiloKeys.PROFILE_ID to profile.id,
                    SiloKeys.ACCESS_TOKEN to credentials.accessToken,
                    SiloKeys.REFRESH_TOKEN to credentials.refreshToken,
                ) +
                    (token?.let { mapOf(SiloKeys.PROFILE_TOKEN to it) } ?: emptyMap()),
            ),
        )
    }

    companion object {
        const val KIND = "silo"
    }
}

object SiloKeys {
    const val URL = "url"
    const val ACCESS_TOKEN = "accessToken"
    const val REFRESH_TOKEN = "refreshToken"
    const val PROFILE_ID = "profileId"
    const val PROFILE_TOKEN = "profileToken"
}
