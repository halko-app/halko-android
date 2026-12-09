// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Seerr calls never follow a redirect, so the sign-in and its cookie stay with the address the viewer gave. */
class SeerrRedirectTest {

    @Test
    fun `a redirect is reported, not followed`() = runBlocking {
        val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        val paths = java.util.Collections.synchronizedList(mutableListOf<String>())
        val worker = thread(isDaemon = true) {
            runCatching {
                while (true) {
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        val first = reader.readLine() ?: return@use
                        paths += first.split(' ')[1]
                        while (reader.readLine()?.isNotEmpty() == true) Unit
                        val out = socket.getOutputStream()
                        out.write("HTTP/1.1 307 Temporary Redirect\r\nLocation: /elsewhere\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        out.flush()
                    }
                }
            }
        }
        try {
            val seerr = SeerrClient(OkHttpClient(), "http://127.0.0.1:${server.localPort}")
            val error = runCatching { seerr.signInWithPlex("token") }.exceptionOrNull()
            assertTrue("got $error", error is tv.halko.app.provider.ProviderException && error.message!!.contains("another address"))
            assertEquals(listOf("/api/v1/auth/plex"), paths.toList())
        } finally {
            server.close()
            worker.join(1_000)
        }
    }
}
