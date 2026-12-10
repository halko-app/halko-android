// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.SourceKeys

/**
 * Servers with a second address, such as one for outside the home. Everything in Halko uses a server's first address;
 * as an interceptor on the shared client, this sends a request on to the second when the first can't be connected to,
 * and keeps using it until the first answers again. Pictures, sign-ins and sockets all follow, as they share the client.
 *
 * [isAt] asks whether the server itself is at an address, without its sign-in and without this interceptor: on another
 * network, a home address can belong to something else. It blocks. [background] runs it off the request's own thread.
 */
class SecondAddresses(
    /** The servers in use now. */
    private val configs: () -> List<SourceConfig>,
    private val isAt: (SourceConfig, HttpUrl) -> Boolean,
    private val background: (() -> Unit) -> Unit,
    private val now: () -> Long = System::nanoTime,
) : Interceptor {

    private class Server(val config: SourceConfig, val first: HttpUrl, val second: HttpUrl) {
        /** Whether the second address is the one in use. */
        @Volatile var onSecond = false
        @Volatile var firstAskedAt = 0L
        /** Whether the server was at each address, and when that was asked. */
        val answers = HashMap<HttpUrl, Pair<Boolean, Long>>()
        val asking = java.util.concurrent.atomic.AtomicBoolean(false)
    }

    private class Known(val configs: List<SourceConfig>, val servers: List<Server>)

    @Volatile private var known = Known(emptyList(), emptyList())

    /** The servers with two addresses. Asked for at each request, so the first one after a start is never too early. */
    private fun servers(): List<Server> {
        val now = configs()
        return (known.takeIf { it.configs === now } ?: learn(now)).servers
    }

    /** One whose addresses haven't changed stays on the address it was using. */
    @Synchronized
    private fun learn(configs: List<SourceConfig>): Known {
        val before = known.servers
        val servers = configs.mapNotNull { c ->
            val first = c.values["url"]?.toHttpUrlOrNull() ?: return@mapNotNull null
            val second = c.values[SourceKeys.SECOND_URL]?.toHttpUrlOrNull() ?: return@mapNotNull null
            before.firstOrNull { it.config.id == c.id && it.first == first && it.second == second } ?: Server(c, first, second)
        }
        return Known(configs, servers).also { known = it }
    }

    /** Where [url] is asked for now: on the second address while that is the one in use, else as it is. */
    fun inUse(url: HttpUrl): HttpUrl {
        val server = serverFor(url)?.takeIf { it.onSecond } ?: return url
        return moved(url, server)
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val server = serverFor(request.url) ?: return chain.proceed(request)
        val onSecond = request.newBuilder().url(moved(request.url, server)).build()
        if (server.onSecond) {
            askFirst(server)
            return try {
                chain.proceed(onSecond)
            } catch (e: IOException) {
                // Home again, perhaps: back to the first address, if the server is really there.
                if (!notConnected(e) || chain.call().isCanceled() || !found(server, server.first)) throw e
                chain.proceed(request).also { server.onSecond = false }
            }
        }
        return try {
            chain.withConnectTimeout(FIRST_WAIT_S, TimeUnit.SECONDS).proceed(request)
        } catch (e: IOException) {
            if (!notConnected(e) || chain.call().isCanceled()) throw e
            if (!server.onSecond && !found(server, server.second)) throw e
            val response = try {
                chain.proceed(onSecond)
            } catch (second: IOException) {
                // What went wrong with the server's own address says more.
                if (!chain.call().isCanceled()) e.addSuppressed(second)
                throw e
            }
            server.firstAskedAt = now()
            server.onSecond = true
            response
        }
    }

    /** Now and then, sees whether the first address is back, for the requests after this one. */
    private fun askFirst(server: Server) {
        if (now() - server.firstAskedAt < ASK_EVERY_NS || !server.asking.compareAndSet(false, true)) return
        background {
            try {
                if (found(server, server.first)) server.onSecond = false
            } finally {
                server.firstAskedAt = now()
                server.asking.set(false)
            }
        }
    }

    /** [isAt], asked once for requests that all want to know at the same time. */
    private fun found(server: Server, address: HttpUrl): Boolean = synchronized(server) {
        server.answers[address]?.takeIf { now() - it.second < ANSWER_LASTS_NS }?.first
            ?: isAt(server.config, address).also { server.answers[address] = it to now() }
    }

    /** The server whose first address [url] is under; the longest such address when one sits inside another. */
    private fun serverFor(url: HttpUrl): Server? = servers()
        .filter { covers(it.first, url) }
        .maxByOrNull { folder(it.first).length }

    companion object {
        /** How long the first address may take to connect when there is a second to try. */
        const val FIRST_WAIT_S = 3

        private val ANSWER_LASTS_NS = TimeUnit.SECONDS.toNanos(10)
        private val ASK_EVERY_NS = TimeUnit.SECONDS.toNanos(60)

        /** The folder a server sits in ("" at the root), without the `/emby` its API adds: streams leave that out. */
        private fun folder(base: HttpUrl): String = base.encodedPath.trimEnd('/').removeSuffix("/emby")

        private fun covers(base: HttpUrl, url: HttpUrl): Boolean {
            val folder = folder(base)
            return base.isHttps == url.isHttps && base.host == url.host && base.port == url.port &&
                (folder.isEmpty() || url.encodedPath == folder || url.encodedPath.startsWith("$folder/"))
        }

        private fun moved(url: HttpUrl, server: Server): HttpUrl = url.newBuilder()
            .scheme(server.second.scheme)
            .host(server.second.host)
            .port(server.second.port)
            .encodedPath(folder(server.second) + url.encodedPath.removePrefix(folder(server.first)).ifEmpty { "/" })
            .build()

        /** The connection was never made, so nothing was sent and asking elsewhere repeats nothing. */
        private fun notConnected(e: IOException): Boolean = ServerReach.why(e) == ServerReach.Why.OFFLINE
    }
}
