// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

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
import okhttp3.OkHttpClient

class PlexSourceFactory(private val client: OkHttpClient) : ProviderFactory<MediaSource> {
    override val kind: String = KIND
    override val displayName: String = "Plex"
    override val extensionPoint: ExtensionPoint = ExtensionPoint.MEDIA_SOURCE

    /** Plex is added through PIN sign-in, not a form. */
    override val configFields: List<ConfigField> = emptyList()

    override val setupHelp = SetupHelp(
        steps = listOf(
            "Halko shows a four-character code.",
            "On a phone or computer, open plex.tv/link, sign in to your Plex account and enter the code.",
            "If your account can use several servers, choose which to add. Plex Home users can be switched later.",
        ),
        link = "https://plex.tv/link",
        linkLabel = "plex.tv/link",
    )

    override fun create(config: SourceConfig, host: HostContext): MediaSource =
        PlexSource(config, PlexHttp(client, host), host)

    override fun deviceAuth(host: HostContext, input: Map<String, String>): DeviceCodeAuth = PlexAuth(PlexHttp(client, host))

    override suspend fun remoteProfiles(config: SourceConfig, host: HostContext): List<RemoteProfile> {
        val token = config.values[PlexKeys.ACCOUNT_TOKEN] ?: return emptyList()
        val home = PlexHome(PlexHttp(client, host))
        return home.profiles(home.users(token), config)
    }

    override suspend fun switchProfile(config: SourceConfig, profileId: String, pin: String?, host: HostContext): List<SourceConfig> {
        val accountToken = config.values[PlexKeys.ACCOUNT_TOKEN] ?: throw ProviderException("Sign in to Plex again to switch users.")
        val http = PlexHttp(client, host)
        val userToken = PlexHome(http).switchTo(accountToken, profileId, pin)
        val machine = config.values.getValue(PlexKeys.MACHINE_ID)
        val server = http.resources(userToken).firstOrNull { it.clientIdentifier == machine }
            ?: throw ProviderException("That user doesn't have access to ${config.displayName}.")
        // The server token must be the user's own: their plex.tv token only for a server they own.
        val serverToken = PlexAuth.serverToken(server, userToken)
            ?: throw ProviderException("That user doesn't have access to ${config.displayName}.")
        val fresh = PlexAuth.configFor(server.copy(accessToken = serverToken), accountToken)
        return listOf(
            fresh.copy(
                displayName = config.displayName,
                values = fresh.values + mapOf(PlexKeys.HOME_USER to profileId, PlexKeys.USER_TOKEN to userToken),
            ),
        )
    }

    companion object {
        const val KIND = "plex"
    }
}
