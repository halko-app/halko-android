// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme

/** Builds catch-up (timeshift) URLs for the common playlist conventions. */
object Catchup {

    /** Whether [programme] is inside the channel's archive window and already started. */
    fun available(channel: Channel, programme: Programme, nowEpochMs: Long): Boolean {
        if (channel.catchupDays <= 0) return false
        val windowStart = nowEpochMs - channel.catchupDays * DAY_MS
        return programme.startEpochMs in windowStart until nowEpochMs
    }

    /**
     * Xtream Codes timeshift: /timeshift/{user}/{pass}/{minutes}/{yyyy-MM-dd:HH-mm}/{id}.ts,
     * with the start written in the server's time zone.
     */
    fun xtream(
        server: String,
        username: String,
        password: String,
        streamId: String,
        programme: Programme,
        serverZone: ZoneId,
    ): String {
        val minutes = ((programme.endEpochMs - programme.startEpochMs + 59_999) / 60_000).coerceAtLeast(1)
        val start = XC_START.withZone(serverZone).format(Instant.ofEpochMilli(programme.startEpochMs))
        return XtreamApi.path(server, "timeshift", username, password, "$minutes", start, "$streamId.ts")
    }

    /**
     * M3U catch-up. Supports "default" (catchup-source is the full URL), "append" (appended
     * to the stream URL), "shift" (utc/lutc query) and "flussonic" (path rewrite).
     */
    fun m3u(channel: Channel, programme: Programme, nowEpochMs: Long): String? {
        val url = channel.url ?: return null
        val source = channel.catchupSource
        return when (channel.catchupMode) {
            "default" -> source?.let { fill(it, programme, nowEpochMs) }
            "append" -> source?.let { url + fill(it, programme, nowEpochMs) }
            "shift", "timeshift" -> {
                val separator = if ('?' in url) "&" else "?"
                url + separator + fill("utc={utc}&lutc={lutc}", programme, nowEpochMs)
            }
            "flussonic", "flussonic-hls", "flussonic-ts", "fs" -> flussonic(url, programme)
            else -> source?.let { if (it.startsWith("http")) fill(it, programme, nowEpochMs) else url + fill(it, programme, nowEpochMs) }
        }
    }

    private fun flussonic(url: String, programme: Programme): String? {
        val start = programme.startEpochMs / 1000
        val duration = (programme.endEpochMs - programme.startEpochMs) / 1000
        val match = Regex("""^(.*)/([^/]*)\.(m3u8|ts)(\?.*)?$""").find(url) ?: return null
        val (base, name, ext, query) = match.destructured
        return if (ext == "m3u8") {
            "$base/${name.ifEmpty { "index" }}-$start-$duration.m3u8$query"
        } else {
            "$base/timeshift_abs-$start.ts$query"
        }
    }

    /**
     * Replaces the placeholders providers use: {utc} {start} {lutc} {now} {end} {utcend}
     * {duration} {offset}, ${start}-style variants, {Y} {m} {d} {H} {M} {S}, and
     * {utc:FORMAT} / {start:FORMAT} / {end:FORMAT}, the format in single letters (Y-m-d) or as a Java date pattern with doubled letters (yyyy-MM-dd HH:mm:ss).
     */
    fun fill(template: String, programme: Programme, nowEpochMs: Long): String {
        val start = programme.startEpochMs / 1000
        val end = programme.endEpochMs / 1000
        val now = nowEpochMs / 1000
        val values = mapOf(
            "utc" to start, "start" to start, "timestamp" to start,
            "lutc" to now, "now" to now,
            "end" to end, "utcend" to end,
            "duration" to (end - start), "offset" to (now - start),
        )
        val startTime = Instant.ofEpochSecond(start).atZone(ZoneOffset.UTC)
        return Regex("""\$?\{(\w+)(?::([^}]+))?\}""").replace(template) { m ->
            val key = m.groupValues[1]
            val format = m.groupValues[2]
            when {
                format.isNotEmpty() && key in setOf("utc", "start", "end", "utcend", "lutc", "now") -> {
                    val epoch = values.getValue(key)
                    formatWith(format, Instant.ofEpochSecond(epoch))
                }
                key == "duration" && format.isNotEmpty() -> ((end - start) / (format.toLongOrNull() ?: 1)).toString()
                key in values -> values.getValue(key).toString()
                key == "Y" -> "%04d".format(startTime.year)
                key == "m" -> "%02d".format(startTime.monthValue)
                key == "d" -> "%02d".format(startTime.dayOfMonth)
                key == "H" -> "%02d".format(startTime.hour)
                key == "M" -> "%02d".format(startTime.minute)
                key == "S" -> "%02d".format(startTime.second)
                else -> m.value
            }
        }
    }

    /** Formats like "YmdHMS" or "Y-m-d:H-M" (single-letter tokens), or a Java pattern ("yyyy-MM-dd"), in UTC. */
    private fun formatWith(format: String, instant: Instant): String {
        val t = instant.atZone(ZoneOffset.UTC)
        if (JAVA_PATTERN.containsMatchIn(format)) {
            runCatching { return DateTimeFormatter.ofPattern(format).format(t) }
        }
        val sb = StringBuilder()
        for (c in format) {
            sb.append(
                when (c) {
                    'Y' -> "%04d".format(t.year)
                    'm' -> "%02d".format(t.monthValue)
                    'd' -> "%02d".format(t.dayOfMonth)
                    'H' -> "%02d".format(t.hour)
                    'M' -> "%02d".format(t.minute)
                    'S' -> "%02d".format(t.second)
                    else -> c.toString()
                },
            )
        }
        return sb.toString()
    }

    /** A doubled letter ("yyyy", "MM", "dd", "HH", "mm", "ss") marks a Java pattern; single-letter formats never double. */
    private val JAVA_PATTERN = Regex("yy|MM|dd|HH|mm|ss")
    private val XC_START = DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm")
    private const val DAY_MS = 24 * 60 * 60 * 1000L
}
