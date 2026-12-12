// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import okhttp3.HttpUrl.Companion.toHttpUrl
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.DeviceCode
import tv.halko.app.provider.DeviceCodeAuth
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.decodeReply

/**
 * plex.tv PIN sign-in. The user enters a 4-character code at plex.tv/link; once
 * linked, each Plex Media Server on the account can be added as its own source.
 */
internal class PlexAuth(private val http: PlexHttp) : DeviceCodeAuth {

    override suspend fun start(): DeviceCode {
        val pin = PlexJson.decodeReply(PlexPin.serializer(), http.post(PINS_URL.toHttpUrl(), token = null), "Plex")
        return DeviceCode(
            userCode = pin.code,
            verificationUrl = LINK_URL,
            expiresAtEpochMs = System.currentTimeMillis() + (pin.expiresIn ?: DEFAULT_EXPIRY_S) * 1000L,
            pollIntervalMs = POLL_INTERVAL_MS,
            state = mapOf(STATE_PIN_ID to pin.id.toString()),
        )
    }

    override suspend fun poll(code: DeviceCode): List<SourceConfig>? {
        val pinId = code.state.getValue(STATE_PIN_ID)
        val pin = PlexJson.decodeReply(PlexPin.serializer(), http.get("$PINS_URL/$pinId".toHttpUrl(), token = null), "Plex")
        val accountToken = pin.authToken?.takeIf { it.isNotBlank() } ?: return null
        return http.resources(accountToken)
            .filter { it.isServer && serverToken(it, accountToken) != null }
            .map { configFor(it, accountToken) }
    }

    override val offersChoice: Boolean = true

    override fun about(config: SourceConfig): String = describe(config)

    companion object {
        fun describe(config: SourceConfig): String =
            if (config.values[PlexKeys.OWNED] == "true") "Your server" else "Shared with you"

        private const val PINS_URL = "https://plex.tv/api/v2/pins"
        private const val LINK_URL = "https://plex.tv/link"
        private const val STATE_PIN_ID = "pinId"
        private const val DEFAULT_EXPIRY_S = 900
        private const val POLL_INTERVAL_MS = 2_000L

        /**
         * The token [server] is used with: its own, or for a server the account owns, the account's. A server shared by
         * someone else never gets the account's plex.tv token, which would let its owner act as this account: without its
         * own token it is left out (null).
         */
        internal fun serverToken(server: PlexResource, accountToken: String): String? =
            server.accessToken?.takeIf { it.isNotBlank() } ?: accountToken.takeIf { server.owned && it.isNotBlank() }

        internal fun configFor(server: PlexResource, accountToken: String) = SourceConfig(
            id = SourceId("${PlexSourceFactory.KIND}:${server.clientIdentifier}"),
            factoryKind = PlexSourceFactory.KIND,
            displayName = server.name,
            values = mapOf(
                PlexKeys.MACHINE_ID to server.clientIdentifier,
                PlexKeys.OWNED to server.owned.toString(),
                PlexKeys.ACCOUNT_TOKEN to accountToken,
                PlexKeys.SERVER_TOKEN to requireNotNull(serverToken(server, accountToken)) { "No token for a shared server" },
                PlexKeys.CONNECTIONS to PlexJson.encodeToString(
                    kotlinx.serialization.builtins.ListSerializer(PlexConnection.serializer()),
                    server.connections,
                ),
            ),
        )
    }
}
