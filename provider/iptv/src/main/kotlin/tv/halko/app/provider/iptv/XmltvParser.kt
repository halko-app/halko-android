// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

import tv.halko.app.core.model.Programme
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPInputStream

/**
 * Streaming XMLTV parser. Guides can be hundreds of megabytes, so nothing is kept
 * in memory: each <programme> is handed to the caller as soon as it closes.
 *
 * Guides are often written carelessly (a bare "&" in a title, an HTML entity, markup in a description), so the
 * parser is lenient where it can be, and a channel or programme that still can't be read is skipped on its own.
 */
object XmltvParser {

    fun parse(
        input: InputStream,
        onProgramme: (Programme) -> Unit,
        onChannelName: (epgId: String, name: String) -> Unit = { _, _ -> },
    ) {
        val parser = newParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        val tail = Tail(maybeGunzip(input))
        parser.setInput(tail, null)

        var event = parser.eventType
        var root: String? = null
        // Per channel, the last programme without a stop time: it ends at the next one listed for that channel (guides
        // list each channel in time order), an hour at most.
        val open = HashMap<String, Programme>()
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                if (root == null) {
                    root = parser.name
                    // An error page sent as a success ("<html>…") is not a guide, and must not replace one.
                    if (root != "tv") throw IOException("The guide address didn't send a guide.")
                }
                when (parser.name) {
                    "channel" -> skipIfBroken { readChannel(parser, onChannelName) }
                    "programme" -> skipIfBroken { readProgramme(parser) }?.let { (p, hasStop) ->
                        open.remove(p.channelEpgId)?.let { before ->
                            onProgramme(if (p.startEpochMs > before.startEpochMs) before.endingBy(p.startEpochMs) else before)
                        }
                        if (hasStop) onProgramme(p) else open[p.channelEpgId] = p
                    }
                }
            }
            event = parser.next()
        }
        // The lenient parser closes what is open at the end of a file that stopped early; that guide is not complete.
        if (root == null || !tail.endsNear("</$root>")) throw IOException("The guide ended before it was complete.")
        open.values.forEach(onProgramme)
    }

    private fun Programme.endingBy(next: Long) = if (endEpochMs > next) copy(endEpochMs = next) else this

    /** Keeps the last bytes read, to tell a whole guide from one that stopped early. */
    private class Tail(input: InputStream) : FilterInputStream(input) {
        private val last = ByteArray(TAIL_BYTES)
        private var filled = 0

        override fun read(): Int = super.read().also { if (it >= 0) keep(byteArrayOf(it.toByte()), 0, 1) }

        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) keep(b, off, it) }

        private fun keep(b: ByteArray, off: Int, len: Int) {
            val old = minOf(filled, TAIL_BYTES - minOf(len, TAIL_BYTES))
            System.arraycopy(last, filled - old, last, 0, old)
            val new = minOf(len, TAIL_BYTES)
            System.arraycopy(b, off + len - new, last, old, new)
            filled = old + new
        }

        /** Whether [text] is among the last bytes; zero bytes are dropped, so a UTF-16 guide is checked too. */
        fun endsNear(text: String): Boolean =
            String(last.copyOf(filled).filter { it != 0.toByte() }.toByteArray(), Charsets.ISO_8859_1).contains(text)
    }

    /** One element that can't be parsed is left out; the parser carries on from where it stopped. */
    private inline fun <T> skipIfBroken(read: () -> T): T? = try {
        read()
    } catch (e: XmlPullParserException) {
        null
    }

    /** Android provides the factory; plain JVMs (tests) fall back to kXML2 directly. */
    private fun newParser(): XmlPullParser =
        runCatching { XmlPullParserFactory.newInstance().newPullParser() }.getOrElse {
            Class.forName("org.kxml2.io.KXmlParser").getDeclaredConstructor().newInstance() as XmlPullParser
        }.apply {
            // Lenient about bare "&" and unknown entities; not every parser offers it, and the strict one still works.
            runCatching { setFeature(FEATURE_RELAXED, true) }
        }

    private const val FEATURE_RELAXED = "http://xmlpull.org/v1/doc/features.html#relaxed"

    private fun readChannel(parser: XmlPullParser, onChannelName: (String, String) -> Unit) {
        val id = parser.getAttributeValue(null, "id").orEmpty()
        val depth = parser.depth
        while (!(parser.next() == XmlPullParser.END_TAG && parser.depth == depth)) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "display-name" && id.isNotEmpty()) {
                val name = parser.nextText().trim()
                if (name.isNotEmpty()) onChannelName(id, name)
            }
            if (parser.eventType == XmlPullParser.END_DOCUMENT) return
        }
    }

    /** The programme, and whether the guide gave its stop time. */
    private fun readProgramme(parser: XmlPullParser): Pair<Programme, Boolean>? {
        val channel = parser.getAttributeValue(null, "channel")
        val start = parser.getAttributeValue(null, "start")?.let(::parseTime)
        val stopText = parser.getAttributeValue(null, "stop")
        val stop = stopText?.let(::parseTime)
        var title: String? = null
        var description: String? = null
        var category: String? = null
        var episode: String? = null
        var icon: String? = null

        val depth = parser.depth
        while (!(parser.next() == XmlPullParser.END_TAG && parser.depth == depth)) {
            if (parser.eventType == XmlPullParser.END_DOCUMENT) break
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "title" -> if (title == null) title = parser.nextText().trim()
                "desc" -> if (description == null) description = parser.nextText().trim()
                "category" -> if (category == null) category = parser.nextText().trim()
                "episode-num" -> {
                    val system = parser.getAttributeValue(null, "system")
                    val text = parser.nextText().trim()
                    if (system == "onscreen" || episode == null) episode = episodeLabel(system, text)
                }
                "icon" -> if (icon == null) icon = parser.getAttributeValue(null, "src")
            }
        }
        // A stop time that can't be read is a broken programme, not a missing stop.
        if (channel.isNullOrEmpty() || start == null || title.isNullOrEmpty() || (stopText != null && stop == null)) return null
        // A missing stop time is common in sloppy feeds: an hour, cut short by the channel's next programme ([parse]).
        val end = stop ?: (start + DEFAULT_DURATION_MS)
        if (end <= start) return null
        return Programme(
            channelEpgId = channel,
            startEpochMs = start,
            endEpochMs = end,
            title = title,
            description = description?.takeIf { it.isNotEmpty() },
            category = category?.takeIf { it.isNotEmpty() },
            episodeLabel = episode?.takeIf { it.isNotEmpty() },
            icon = icon,
        ) to (stop != null)
    }

    private val BASE_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")

    /** XMLTV times: "20261203183000 +1100"; the offset may be missing (UTC) or written "+11:00". */
    fun parseTime(value: String): Long? {
        val trimmed = value.trim()
        if (trimmed.length < 14) return null
        val local = runCatching { LocalDateTime.parse(trimmed.substring(0, 14), BASE_TIME) }.getOrNull() ?: return null
        val offsetText = trimmed.substring(14).trim().replace(":", "")
        val offset = if (offsetText.length == 5 && (offsetText[0] == '+' || offsetText[0] == '-')) {
            val sign = if (offsetText[0] == '-') -1 else 1
            val hours = offsetText.substring(1, 3).toIntOrNull() ?: return null
            val minutes = offsetText.substring(3, 5).toIntOrNull() ?: return null
            // "+2500" is no offset: that programme is skipped, not the whole guide.
            runCatching { ZoneOffset.ofTotalSeconds(sign * (hours * 3600 + minutes * 60)) }.getOrNull() ?: return null
        } else {
            ZoneOffset.UTC
        }
        return local.toInstant(offset).toEpochMilli()
    }

    /** "xmltv_ns" is zero-based "season.episode.part"; render it as S1 E5. */
    fun episodeLabel(system: String?, text: String): String {
        if (system != "xmltv_ns") return text
        val parts = text.split('.')
        val season = parts.getOrNull(0)?.trim()?.substringBefore('/')?.toIntOrNull()?.plus(1)
        val episode = parts.getOrNull(1)?.trim()?.substringBefore('/')?.toIntOrNull()?.plus(1)
        return listOfNotNull(season?.let { "S$it" }, episode?.let { "E$it" }).joinToString(" ").ifEmpty { text }
    }

    /** Accepts both plain and gzipped XMLTV (many providers serve .xml.gz). */
    private fun maybeGunzip(input: InputStream): InputStream {
        val buffered = if (input.markSupported()) input else BufferedInputStream(input)
        buffered.mark(2)
        val b1 = buffered.read()
        val b2 = buffered.read()
        buffered.reset()
        return if (b1 == 0x1f && b2 == 0x8b) GZIPInputStream(buffered) else buffered
    }

    private const val DEFAULT_DURATION_MS = 60 * 60 * 1000L
    private const val TAIL_BYTES = 256
}
