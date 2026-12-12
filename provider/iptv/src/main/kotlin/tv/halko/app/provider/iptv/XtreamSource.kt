// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.ChannelGroup
import tv.halko.app.core.model.Programme
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.ConfigField
import tv.halko.app.provider.SetupHelp
import tv.halko.app.provider.ExtensionPoint
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.IptvCatalog
import tv.halko.app.provider.IptvSource
import tv.halko.app.provider.PlaylistAccount
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.ProviderFactory
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.StreamAllowance
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException
import java.time.ZoneId
import java.time.ZoneOffset

/** Xtream Codes panels return numbers and booleans as strings or numbers, inconsistently. */
internal val XtreamJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

@Serializable
internal data class XcLogin(
    @SerialName("user_info") val userInfo: XcUserInfo? = null,
    @SerialName("server_info") val serverInfo: XcServerInfo? = null,
)

@Serializable
internal data class XcUserInfo(
    val auth: String? = null,
    val status: String? = null,
    // Read loosely, as the counts below: seconds since 1970 as a string or a number, or null for no end.
    @SerialName("exp_date") val expDate: JsonElement? = null,
    @SerialName("is_trial") val trial: JsonElement? = null,
    // Read loosely: an odd value here must never stop an account from signing in.
    @SerialName("max_connections") val maxConnections: JsonElement? = null,
    @SerialName("active_cons") val activeConnections: JsonElement? = null,
) {
    /**
     * The account's stream limit; null when the panel doesn't give one (0 or missing) or the account isn't signed in
     * and active, as its counts then say nothing about streams in use.
     */
    fun allowance(): StreamAllowance? {
        if (auth != "1" || (status != null && !status.equals("Active", ignoreCase = true))) return null
        val max = maxConnections.number()?.takeIf { it > 0 } ?: return null
        return StreamAllowance(max, activeConnections.number()?.takeIf { it >= 0 })
    }

    /**
     * The account's end, its trial flag and its stream limit; null when the sign-in was refused. An end date is kept
     * only when it is a plain count of seconds between 2000 and 2100: anything else is no date, never a guess.
     */
    fun account(): PlaylistAccount? {
        if (auth != "1") return null
        val seconds = (expDate as? JsonPrimitive)?.contentOrNull?.trim()?.toLongOrNull()
        return PlaylistAccount(
            expiresEpochMs = seconds?.takeIf { it in EARLIEST_END..LATEST_END }?.times(1000),
            trial = trial.number() == 1 || (trial as? JsonPrimitive)?.contentOrNull?.trim().equals("true", ignoreCase = true),
            streams = allowance(),
            inactive = status?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "active" },
        )
    }

    private fun JsonElement?.number(): Int? = (this as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull()

    private companion object {
        /** 2000-01-01 and 2100-01-01, in seconds: an end date outside them is a panel's placeholder or a misreading. */
        const val EARLIEST_END = 946_684_800L
        const val LATEST_END = 4_102_444_800L
    }
}

@Serializable
internal data class XcServerInfo(val timezone: String? = null)

@Serializable
internal data class XcCategory(
    @SerialName("category_id") val categoryId: String,
    @SerialName("category_name") val categoryName: String = "",
)

@Serializable
internal data class XcStream(
    val num: String? = null,
    val name: String = "",
    @SerialName("stream_id") val streamId: String,
    @SerialName("stream_icon") val icon: String? = null,
    @SerialName("epg_channel_id") val epgChannelId: String? = null,
    @SerialName("category_id") val categoryId: String? = null,
    @SerialName("tv_archive") val tvArchive: String? = null,
    @SerialName("tv_archive_duration") val tvArchiveDuration: String? = null,
)

object XtreamKeys {
    const val SERVER = "server"
    const val USERNAME = "username"
    const val PASSWORD = "password"
    const val NAME = "name"
    /** "ts" (default) or "m3u8". */
    const val OUTPUT = "output"
    const val USER_AGENT = "userAgent"
    /** Server time zone from server_info; catch-up start times are written in it. */
    const val TIMEZONE = "timezone"
}

/** One Xtream Codes account: live channels, its XMLTV guide and timeshift catch-up. */
class XtreamSource internal constructor(
    config: SourceConfig,
    private val http: IptvHttp,
) : IptvSource {

    override val id: SourceId = config.id
    override val userAgent: String? = config.values[XtreamKeys.USER_AGENT]?.trim()?.takeIf { it.isNotEmpty() }
    private val server = config.values.getValue(XtreamKeys.SERVER).trimEnd('/')
    private val username = config.values.getValue(XtreamKeys.USERNAME)
    private val password = config.values.getValue(XtreamKeys.PASSWORD)
    private val output = config.values[XtreamKeys.OUTPUT]?.takeIf { it == "m3u8" } ?: "ts"
    private val zone: ZoneId = config.values[XtreamKeys.TIMEZONE]
        ?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneOffset.UTC

    private fun api(action: String) = XtreamApi.playerApi(server, username, password, action)

    override suspend fun load(): IptvCatalog = coroutineScope {
        val categories = async {
            http.open(api("get_live_categories")) { IptvHttp.decodeList(it.body, XcCategory.serializer(), XtreamJson) }
        }
        val streams = async {
            http.open(api("get_live_streams")) { IptvHttp.decodeList(it.body, XcStream.serializer(), XtreamJson) }
        }
        val groups = categories.await().map { ChannelGroup(id, it.categoryId, it.categoryName) }
        val channels = streams.await().map { s ->
            Channel(
                playlist = id,
                id = s.streamId,
                number = s.num?.toIntOrNull(),
                name = s.name.trim(),
                logo = s.icon?.takeIf { it.isNotBlank() },
                groupId = s.categoryId,
                epgId = s.epgChannelId?.takeIf { it.isNotBlank() },
                catchupDays = if (s.tvArchive == "1") s.tvArchiveDuration?.toIntOrNull() ?: 0 else 0,
            )
        }
        IptvCatalog(groups, channels, listOf(XtreamApi.xmltv(server, username, password)))
    }

    // One guide: if it fails, the whole import fails and the host keeps its last guide.
    override suspend fun loadEpg(
        onProgramme: (Programme) -> Unit,
        onGuideEnd: (Boolean) -> Unit,
        onChannelName: (String, String) -> Unit,
    ) {
        http.open(XtreamApi.xmltv(server, username, password)) { response ->
            XmltvParser.parse(response.body.byteStream(), onProgramme, onChannelName)
        }
        onGuideEnd(true)
    }

    override suspend fun streams(): StreamAllowance? =
        http.open(XtreamApi.playerApi(server, username, password)) { response ->
            XtreamJson.decodeFromString(XcLogin.serializer(), response.body.string()).userInfo?.allowance()
        }

    override suspend fun account(): PlaylistAccount? =
        http.open(XtreamApi.playerApi(server, username, password)) { response ->
            XtreamJson.decodeFromString(XcLogin.serializer(), response.body.string()).userInfo?.account()
        }

    override fun liveUrl(channel: Channel): String = XtreamApi.path(server, "live", username, password, "${channel.id}.$output")

    override fun catchupUrl(channel: Channel, programme: Programme, nowEpochMs: Long): String? {
        if (!Catchup.available(channel, programme, nowEpochMs)) return null
        return Catchup.xtream(server, username, password, channel.id, programme, zone)
    }
}

internal object XtreamApi {
    /** [server] with [segments] added to its path, each encoded, so a "#", "?" or "/" in a password stays in it. */
    fun path(server: String, vararg segments: String): String =
        server.toHttpUrlOrNull()?.newBuilder()?.apply { segments.forEach { addPathSegment(it) } }?.build()?.toString()
            ?: (listOf(server.trimEnd('/')) + segments).joinToString("/")

    fun playerApi(server: String, username: String, password: String, action: String? = null): String =
        server.toHttpUrlOrNull()!!.newBuilder()
            .addPathSegment("player_api.php")
            .addQueryParameter("username", username)
            .addQueryParameter("password", password)
            .apply { if (action != null) addQueryParameter("action", action) }
            .build().toString()

    fun xmltv(server: String, username: String, password: String): String =
        server.toHttpUrlOrNull()!!.newBuilder()
            .addPathSegment("xmltv.php")
            .addQueryParameter("username", username)
            .addQueryParameter("password", password)
            .build().toString()

    /** "example.com:8080" → "http://example.com:8080"; null when it isn't a URL. */
    fun normalizeServer(input: String): String? {
        val trimmed = input.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val withScheme = if ("://" in trimmed) trimmed else "http://$trimmed"
        val url = withScheme.toHttpUrlOrNull() ?: return null
        return url.toString().trimEnd('/')
    }
}

class XtreamSourceFactory(
    private val client: OkHttpClient,
    /** The app-wide User-Agent from settings, used when a playlist has none of its own. */
    private val defaultUserAgent: () -> String = { IptvUserAgents.DEFAULT },
) : ProviderFactory<IptvSource> {
    override val kind = KIND
    override val displayName = "Xtream Codes"
    override val extensionPoint = ExtensionPoint.IPTV_SOURCE
    override val configFields = listOf(
        ConfigField(XtreamKeys.NAME, "Playlist name", ConfigField.Kind.TEXT, required = false),
        ConfigField(
            XtreamKeys.SERVER,
            "Server URL (e.g. http://example.com:8080)",
            ConfigField.Kind.URL,
            hint = "The server address and port only, without /get.php or anything after it.",
        ),
        ConfigField(XtreamKeys.USERNAME, "Username", ConfigField.Kind.TEXT, hint = "From your provider; not your email address unless they say so."),
        ConfigField(XtreamKeys.PASSWORD, "Password", ConfigField.Kind.SECRET, hint = "From your provider."),
        ConfigField(XtreamKeys.USER_AGENT, "User-Agent — optional, overrides the one in Live TV settings", ConfigField.Kind.TEXT, required = false),
    )

    override val setupHelp = SetupHelp(
        steps = listOf(
            "Find the Xtream Codes details in your provider's welcome email: a server URL, a username and a password.",
            "Only have an M3U link? Its parts work too: in http://host:8080/get.php?username=U&password=P, the " +
                "server is http://host:8080.",
            "Live TV, the guide, films, series and catch-up all come from these details.",
        ),
    )

    override fun create(config: SourceConfig, host: HostContext): IptvSource =
        XtreamSource(config, IptvHttp(client, config.values[XtreamKeys.USER_AGENT], defaultUserAgent))

    override suspend fun configure(input: Map<String, String>, host: HostContext): List<SourceConfig> {
        val server = XtreamApi.normalizeServer(input[XtreamKeys.SERVER].orEmpty())
            ?: throw ProviderException("Enter the server URL from your provider, e.g. http://example.com:8080.")
        val username = input[XtreamKeys.USERNAME]?.trim().orEmpty()
        val password = input[XtreamKeys.PASSWORD].orEmpty()
        if (username.isEmpty() || password.isEmpty()) throw ProviderException("Enter your username and password.")

        val http = IptvHttp(client, input[XtreamKeys.USER_AGENT], defaultUserAgent)
        val login = try {
            XtreamJson.decodeFromString(XcLogin.serializer(), http.text(XtreamApi.playerApi(server, username, password)))
        } catch (e: IOException) {
            throw ProviderException("Couldn't reach $server. Check the server URL.", e)
        } catch (e: IllegalArgumentException) {
            throw ProviderException("$server didn't answer like an Xtream Codes server.", e)
        }
        val user = login.userInfo
        if (user == null || user.auth != "1") throw ProviderException("The username or password was rejected.")
        val status = user.status
        if (status != null && !status.equals("Active", ignoreCase = true)) {
            throw ProviderException("This account is ${status.lowercase()}.")
        }
        val name = input[XtreamKeys.NAME]?.trim()?.takeIf { it.isNotEmpty() } ?: "Xtream Codes"
        return listOf(
            SourceConfig(
                id = SourceId("$KIND:${server.toHttpUrlOrNull()?.host}:$username"),
                factoryKind = KIND,
                displayName = name,
                values = buildMap {
                    put(XtreamKeys.SERVER, server)
                    put(XtreamKeys.USERNAME, username)
                    put(XtreamKeys.PASSWORD, password)
                    input[XtreamKeys.OUTPUT]?.let { put(XtreamKeys.OUTPUT, it) }
                    input[XtreamKeys.USER_AGENT]?.let { put(XtreamKeys.USER_AGENT, it) }
                    login.serverInfo?.timezone?.let { put(XtreamKeys.TIMEZONE, it) }
                },
            ),
        )
    }

    companion object {
        const val KIND = "xtream"
    }
}
