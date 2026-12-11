// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.CodeSignIn
import tv.halko.app.provider.ConfigField
import tv.halko.app.provider.SetupHelp
import tv.halko.app.provider.ExtensionPoint
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.ProviderFactory
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.ServerAddress
import okhttp3.HttpUrl
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.IOException
import java.security.MessageDigest

/** Jellyfin and Emby are added from a form: the server's address, a username and a password. */
class JellyfinSourceFactory(internal val client: OkHttpClient, private val flavour: JfFlavour) : ProviderFactory<MediaSource> {
    override val kind: String = when (flavour) {
        JfFlavour.JELLYFIN -> JELLYFIN
        JfFlavour.EMBY -> EMBY
    }
    override val displayName: String = flavour.label
    override val extensionPoint: ExtensionPoint = ExtensionPoint.MEDIA_SOURCE

    override val configFields: List<ConfigField> = listOf(
        ConfigField(
            JfKeys.URL,
            "Server address",
            ConfigField.Kind.URL,
            hint = "As you open ${flavour.label} in a browser, such as 192.168.1.20:8096 (8096 is the usual port; " +
                "8920 for https).",
        ),
        ConfigField(JfKeys.USERNAME, "Username", ConfigField.Kind.TEXT, hint = "Your ${flavour.label} user, not an admin account unless it's yours."),
        // Optional: users without a password are common on home servers.
        ConfigField(JfKeys.PASSWORD, "Password", ConfigField.Kind.SECRET, required = false, hint = "Leave empty if the user has none."),
    )

    override val setupHelp = SetupHelp(
        steps = listOf(
            "Enter the server's address and port, as you'd open it in a browser.",
            "Sign in with the ${flavour.label} user whose libraries and watched state Halko should use.",
        ) + (if (flavour == JfFlavour.JELLYFIN) listOf(CODE_HELP) else emptyList()) + listOf(
            "Halko stores a sign-in token, not the password.",
        ),
    )

    override fun create(config: SourceConfig, host: HostContext): MediaSource {
        val v = config.values
        val http = JellyfinHttp(
            client = client,
            host = host,
            flavour = flavour,
            base = v.getValue(JfKeys.URL).toHttpUrl(),
            token = v.getValue(JfKeys.TOKEN),
            userId = v.getValue(JfKeys.USER_ID),
            deviceId = v[JfKeys.DEVICE_ID] ?: host.clientId,
            name = config.displayName,
        )
        return JellyfinSource(config, http, host)
    }

    override suspend fun configure(input: Map<String, String>, host: HostContext): List<SourceConfig> {
        val username = input[JfKeys.USERNAME]?.trim().orEmpty()
        if (username.isEmpty()) throw ProviderException("Enter your ${flavour.label} username.")
        val server = findServer(input, host) { base -> deviceId(host.clientId, base, username) }

        val auth = try {
            val body = JfJson.encodeToString(JfAuthRequest.serializer(), JfAuthRequest(username, input[JfKeys.PASSWORD].orEmpty()))
            JfJson.decodeFromString(JfAuthResult.serializer(), server.http.post("Users/AuthenticateByName", json = body))
        } catch (e: JfHttpException) {
            throw ProviderException(
                if (e.code == 401 || e.code == 403) "Wrong username or password." else "${flavour.label} refused the sign-in (HTTP ${e.code}).",
                e,
            )
        }
        return listOf(sourceConfig(server.base, server.info, auth, username, server.http.deviceId))
    }

    override fun codeSignIn(host: HostContext): CodeSignIn? =
        if (flavour == JfFlavour.JELLYFIN) JfQuickConnect(this, host) else null

    override fun findServers(have: List<SourceConfig>): Flow<tv.halko.app.provider.FoundServer> {
        val known = have.mapNotNullTo(HashSet()) { it.values[JfKeys.SERVER_ID] }
        return JfDiscovery(flavour).find().filter { it.id !in known }.map { it.server }
    }

    override val takesSecondAddress: Boolean = true

    override suspend fun secondAddress(config: SourceConfig, entered: String, host: HostContext): String {
        val found = findServer(mapOf(JfKeys.URL to entered), host) { config.values[JfKeys.DEVICE_ID] ?: host.clientId }
        if (!same(config, found.info)) throw ProviderException("That's a different ${flavour.label} server.")
        return found.base.toString()
    }

    override fun isAt(config: SourceConfig, address: String, host: HostContext): Boolean = try {
        val http = JellyfinHttp(client, host, flavour, address.toHttpUrl())
        same(config, JfJson.decodeFromString(JfPublicInfo.serializer(), JellyfinHttp.quickRead(client, http.url("System/Info/Public"))))
    } catch (e: Exception) {
        false
    }

    /** The server says who it is; one that doesn't (none known does) can't be told from another. */
    private fun same(config: SourceConfig, info: JfPublicInfo): Boolean =
        info.id != null && info.id == config.values[JfKeys.SERVER_ID]

    /** A server found at what was entered: its address, HTTP signed in as nobody yet, and what it says about itself. */
    internal class FoundServer(val base: HttpUrl, val http: JellyfinHttp, val info: JfPublicInfo)

    /**
     * Finds the server at [input]'s address: the pasted address first, then shorter ones, as a copied browser address
     * often has extra on the end. [deviceIdFor] gives the device id to sign in with, from the address found.
     */
    internal suspend fun findServer(input: Map<String, String>, host: HostContext, deviceIdFor: (String) -> String): FoundServer {
        val candidates = JellyfinHttp.serverUrlCandidates(input[JfKeys.URL].orEmpty(), flavour)
        var found: Pair<HttpUrl, JfPublicInfo>? = null
        var failure: ProviderException? = null
        for (candidate in candidates) {
            val candidateHttp = JellyfinHttp(client, host, flavour, candidate, deviceId = deviceIdFor(candidate.toString()))
            try {
                found = candidate to JfJson.decodeFromString(JfPublicInfo.serializer(), candidateHttp.get("System/Info/Public"))
                break
            } catch (e: JfHttpException) {
                failure = failure ?: ProviderException("No ${flavour.label} server answered at $candidate.", e)
            } catch (e: IOException) {
                if (ServerAddress.isUnreachable(e)) {
                    throw ProviderException("Can't reach $candidate. Check the address and that the server is running.", e)
                }
                failure = failure ?: ProviderException("Can't reach $candidate. Check the address and that the server is running.", e)
            } catch (e: Exception) {
                failure = failure ?: ProviderException("No ${flavour.label} server answered at $candidate.", e)
            }
        }
        val (base, info) = found ?: throw (failure ?: ProviderException("Enter the server's address."))
        val isEmby = info.productName?.contains("Emby", ignoreCase = true) == true
        if (flavour == JfFlavour.JELLYFIN && isEmby) throw ProviderException("That's an Emby server. Add it as Emby instead.")
        if (flavour == JfFlavour.EMBY && info.productName?.contains("Jellyfin", ignoreCase = true) == true) {
            throw ProviderException("That's a Jellyfin server. Add it as Jellyfin instead.")
        }
        return FoundServer(base, JellyfinHttp(client, host, flavour, base, deviceId = deviceIdFor(base.toString())), info)
    }

    /** The server to save once signed in, however the sign-in was made. */
    internal fun sourceConfig(base: HttpUrl, info: JfPublicInfo, auth: JfAuthResult, username: String, deviceId: String): SourceConfig {
        val serverId = auth.serverId ?: info.id ?: base.host
        // The server's own name, never its address; the app numbers a second one.
        val serverName = info.serverName?.takeIf { it.isNotBlank() }
        return SourceConfig(
            id = SourceId("$kind:$serverId:${auth.user.id}"),
            factoryKind = kind,
            displayName = serverName ?: flavour.label,
            values = mapOf(
                JfKeys.URL to base.toString(),
                JfKeys.TOKEN to auth.accessToken,
                JfKeys.USER_ID to auth.user.id,
                JfKeys.USER_NAME to (auth.user.name ?: username),
                JfKeys.SERVER_ID to serverId,
                JfKeys.DEVICE_ID to deviceId,
            ) + (serverName?.let { mapOf(tv.halko.app.provider.SourceKeys.SERVER_NAME to it) } ?: emptyMap()),
        )
    }

    companion object {
        const val JELLYFIN = "jellyfin"
        const val EMBY = "emby"

        private const val CODE_HELP =
            "If the server has Quick Connect turned on, you can sign in with a code on the TV or phone instead of a password."

        /** Stable per install, server and user, so each signed-in user keeps their own session. */
        internal fun deviceId(clientId: String, server: String, username: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest("$clientId|$server|${username.lowercase()}".toByteArray())
            return "halko-" + digest.take(12).joinToString("") { "%02x".format(it) }
        }
    }
}

/** Keys of [SourceConfig.values] for Jellyfin and Emby sources. The password is never kept. */
object JfKeys {
    const val URL = "url"
    const val USERNAME = "username"
    const val PASSWORD = "password"
    const val TOKEN = "token"
    const val USER_ID = "userId"
    const val USER_NAME = "userName"
    const val SERVER_ID = "serverId"
    const val DEVICE_ID = "deviceId"
}
