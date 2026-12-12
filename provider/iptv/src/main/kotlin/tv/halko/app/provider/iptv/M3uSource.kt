// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.ConfigField
import tv.halko.app.provider.SetupHelp
import tv.halko.app.provider.ExtensionPoint
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.IptvCatalog
import tv.halko.app.provider.IptvSource
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.ProviderFactory
import tv.halko.app.provider.SourceConfig
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.security.MessageDigest

object M3uKeys {
    const val URL = "url"
    const val NAME = "name"
    /** Optional XMLTV URL(s), comma-separated; overrides the playlist's url-tvg. */
    const val EPG_URL = "epgUrl"
    const val USER_AGENT = "userAgent"
}

/** An M3U playlist URL with optional XMLTV guide. */
class M3uSource internal constructor(
    config: SourceConfig,
    private val http: IptvHttp,
) : IptvSource {

    override val id: SourceId = config.id
    override val userAgent: String? = config.values[M3uKeys.USER_AGENT]?.trim()?.takeIf { it.isNotEmpty() }
    private val url = config.values.getValue(M3uKeys.URL)
    private val configuredEpg = config.values[M3uKeys.EPG_URL]
        ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

    @Volatile private var advertisedEpg: List<String> = emptyList()

    override suspend fun load(): IptvCatalog {
        val catalog = http.open(url) { response -> M3uParser.parse(response.body.charStream().buffered(), id) }
        advertisedEpg = catalog.epgUrls
        return catalog.copy(epgUrls = configuredEpg.ifEmpty { catalog.epgUrls })
    }

    override suspend fun loadEpg(
        onProgramme: (Programme) -> Unit,
        onGuideEnd: (Boolean) -> Unit,
        onChannelName: (String, String) -> Unit,
    ) {
        val urls = configuredEpg.ifEmpty { advertisedEpg.ifEmpty { load().epgUrls } }
        // A failure in the app's own handling (storing a programme) ends the import; only a guide's own fault is skipped.
        val programme = { p: Programme -> try { onProgramme(p) } catch (e: Exception) { throw HostFailure(e) } }
        val name = { id: String, n: String -> try { onChannelName(id, n) } catch (e: Exception) { throw HostFailure(e) } }
        val end = { kept: Boolean -> try { onGuideEnd(kept) } catch (e: Exception) { throw HostFailure(e) } }
        var lastError: Exception? = null
        var loaded = 0
        for (epg in urls) {
            try {
                http.open(epg) { response -> XmltvParser.parse(response.body.byteStream(), programme, name) }
                end(true)
                loaded++
            } catch (e: HostFailure) {
                throw e.cause
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e // one bad guide shouldn't stop the others, nor leave half of itself behind
                try { end(false) } catch (h: HostFailure) { throw h.cause }
            }
        }
        if (loaded == 0 && lastError != null) throw lastError
    }

    private class HostFailure(override val cause: Exception) : RuntimeException(cause)

    override fun liveUrl(channel: Channel): String = channel.url ?: channel.id

    override fun catchupUrl(channel: Channel, programme: Programme, nowEpochMs: Long): String? {
        if (!Catchup.available(channel, programme, nowEpochMs)) return null
        return Catchup.m3u(channel, programme, nowEpochMs)
    }
}

class M3uSourceFactory(
    private val client: OkHttpClient,
    /** The app-wide User-Agent from settings, used when a playlist has none of its own. */
    private val defaultUserAgent: () -> String = { IptvUserAgents.DEFAULT },
) : ProviderFactory<IptvSource> {
    override val kind = KIND
    override val displayName = "M3U playlist"
    override val extensionPoint = ExtensionPoint.IPTV_SOURCE
    override val configFields = listOf(
        ConfigField(M3uKeys.NAME, "Playlist name", ConfigField.Kind.TEXT, required = false),
        ConfigField(
            M3uKeys.URL,
            "Playlist URL",
            ConfigField.Kind.URL,
            hint = "The M3U link from your provider, usually ending in .m3u or .m3u8, or a get.php link with " +
                "type=m3u_plus.",
        ),
        ConfigField(
            M3uKeys.EPG_URL,
            "EPG (XMLTV) URL — optional",
            ConfigField.Kind.URL,
            required = false,
            hint = "The guide link, often ending in .xml, .xml.gz or xmltv.php. Leave empty if the playlist names one.",
        ),
        ConfigField(M3uKeys.USER_AGENT, "User-Agent — optional, overrides the one in Live TV settings", ConfigField.Kind.TEXT, required = false),
    )

    override val setupHelp = SetupHelp(
        steps = listOf(
            "Copy the M3U playlist link from your provider's welcome email or account page.",
            "If they also give a guide (EPG / XMLTV) link, add it; otherwise Halko uses the one in the playlist.",
            "If the provider gave Xtream Codes details (server, username, password), use Xtream Codes instead: it " +
                "also brings films, series and catch-up.",
        ),
    )

    override fun create(config: SourceConfig, host: HostContext): IptvSource =
        M3uSource(config, IptvHttp(client, config.values[M3uKeys.USER_AGENT], defaultUserAgent))

    override suspend fun configure(input: Map<String, String>, host: HostContext): List<SourceConfig> {
        val url = input[M3uKeys.URL]?.trim().orEmpty()
        url.toHttpUrlOrNull() ?: throw ProviderException("Enter the full playlist URL, starting with http:// or https://.")
        val values = buildMap {
            put(M3uKeys.URL, url)
            input[M3uKeys.EPG_URL]?.trim()?.takeIf { it.isNotEmpty() }?.let { put(M3uKeys.EPG_URL, it) }
            input[M3uKeys.USER_AGENT]?.let { put(M3uKeys.USER_AGENT, it) }
        }
        val config = SourceConfig(
            id = SourceId("$KIND:${sha1(url).take(12)}"),
            factoryKind = KIND,
            displayName = input[M3uKeys.NAME]?.trim()?.takeIf { it.isNotEmpty() } ?: "M3U playlist",
            values = values,
        )
        val catalog = try {
            create(config, host).load()
        } catch (e: IOException) {
            throw ProviderException("Couldn't download the playlist. Check the URL.", e)
        }
        if (catalog.channels.isEmpty()) throw ProviderException("The playlist downloaded but has no channels.")
        return listOf(config)
    }

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        const val KIND = "m3u"
    }
}
