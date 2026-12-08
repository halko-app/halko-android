// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

/**
 * Measures how fast a server can send to this device: downloads of growing size (0.5, 1, then 3 MB), each timed, stopping
 * once one takes long enough to be a fair reading. The answer is the fastest rate seen, in kilobits per second; what
 * share of it to use is the caller's choice.
 */
object SpeedTest {
    val SIZES = listOf(500_000, 1_000_000, 3_000_000)

    /** A download this long is a fair reading; no larger one is needed. */
    const val ENOUGH_MS = 2_000L

    /**
     * [download] fetches the given number of bytes and returns how long it took in milliseconds, or null when it failed.
     * Null when every download failed.
     */
    suspend fun run(download: suspend (bytes: Int) -> Long?): Int? {
        var best: Int? = null
        for (size in SIZES) {
            val ms = download(size) ?: break
            val kbps = kbps(size, ms)
            if (best == null || kbps > best) best = kbps
            if (ms >= ENOUGH_MS) break
        }
        return best
    }

    /** [bytes] in [ms] as kilobits per second; a reading under a millisecond counts as one. */
    fun kbps(bytes: Int, ms: Long): Int = (bytes.toLong() * 8 / ms.coerceAtLeast(1)).toInt()

    /**
     * Whether [host] is on this network (a private, link-local or loopback address, or a `.local` name). Measuring
     * there tells nothing: the home network is never the limit.
     */
    fun isLocal(host: String): Boolean {
        val h = host.lowercase().trim('[', ']')
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home.arpa")) return true
        val parts = h.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size == 4 && h.count { it == '.' } == 3) {
            val (a, b) = parts
            return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254)
        }
        // IPv6: loopback, link-local and unique-local (fc00::/7). A VPN's 100.64/10 or a public name is never local.
        return ':' in h && (h == "::1" || h.startsWith("fe80:") || h.startsWith("fc") || h.startsWith("fd"))
    }
}
