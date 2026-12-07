// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.diagnostics

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Takes anything private out of a crash report before a person can copy it: addresses, host names, e-mail
 * addresses and values that look like keys, tokens or passwords. The report is only ever shown or copied by the
 * person who owns the device; nothing is sent anywhere.
 */
object CrashScrubber {
    private val url = Regex("""[a-zA-Z][a-zA-Z0-9+.-]*://[^\s"'<>)\]]+""")
    private val ipv4 = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}(?::\d{1,5})?\b""")
    private val email = Regex("""[\w.+-]+@[\w-]+(?:\.[\w-]+)+""")
    private val localHost = Regex("""\b[\w-]+(?:\.[\w-]+)*\.(?:local|lan|home|internal|localdomain)(?::\d{1,5})?\b""", RegexOption.IGNORE_CASE)
    private val quotedHost = Regex("""(?i)(host\s*)"[^"]+"""")
    private val secret = Regex("""(?i)\b(token|api[_-]?key|key|password|passwd|secret|pin|authorization|bearer|cookie|code)\b(\s*[=:]\s*|\s+)[^\s,;&"']+""")
    private val bearer = Regex("""(?i)\b(authorization\s*[=:]?\s*)?bearer\s+[^\s,;&"']+""")
    private val longToken = Regex("""\b[A-Za-z0-9_\-]{32,}\b""")

    // Written out in full, or shortened with "::". The look-behind leaves Kotlin's Type::member alone.
    private val ipv6 = Regex(
        """(?<![\w:])(?:(?:[0-9a-fA-F]{1,4}:){7}[0-9a-fA-F]{1,4}""" +
            """|(?:[0-9a-fA-F]{1,4}:){1,7}:(?:[0-9a-fA-F]{1,4}(?::[0-9a-fA-F]{1,4}){0,6})?""" +
            """|::(?:[0-9a-fA-F]{1,4}:){0,6}[0-9a-fA-F]{1,4})(?:%\w+)?(?![\w:])""",
    )

    // A public host name can't be told from a class name, so it is taken out where network errors put it.
    private val hostBeforeAddress = Regex("""\b[\w-]+(?:\.[\w-]+)*/(?=\[?(?:x\.x\.x\.x|<ipv6>))""")
    // A one-word name needs its port, so "connect to the server" is left alone.
    private val connectTo = Regex("""(?i)(connect to\s+)(?:[\w-]+(?:\.[\w-]+)+(?::\d{1,5})?|[\w-]+:\d{1,5})""")
    private val unverified = Regex("""(?i)(hostname\s+)[^\s"']+(?=\s+not verified)""")
    private val certificateName = Regex("""\bCN=[^,\n]+""")
    private val certificateNames = Regex("""(subjectAltNames:\s*)\[[^\]\n]*\]""")

    fun scrub(text: String): String = text
        .replace(url, "<address>")
        .replace(ipv4, "x.x.x.x")
        .replace(ipv6, "<ipv6>")
        .replace(email, "<email>")
        .replace(localHost, "<host>")
        .replace(quotedHost) { "${it.groupValues[1]}\"<host>\"" }
        .replace(hostBeforeAddress, "<host>/")
        .replace(connectTo) { "${it.groupValues[1]}<host>" }
        .replace(unverified) { "${it.groupValues[1]}<host>" }
        .replace(certificateName, "CN=<host>")
        .replace(certificateNames) { "${it.groupValues[1]}[<host>]" }
        .replace(bearer, "Bearer <removed>")
        .replace(secret) { "${it.groupValues[1]}${it.groupValues[2]}<removed>" }
        .replace(longToken, "<removed>")
}

/** What a crash report says, kept to one small text file so it can be read, copied or cleared. */
class CrashReporter(private val file: File) {

    /** The recorded report, or null when there is none. */
    fun last(): String? = file.takeIf { it.isFile }?.readText()?.takeIf { it.isNotBlank() }

    fun clear() {
        file.delete()
    }

    fun record(info: String, thread: String, error: Throwable, nowMs: Long = System.currentTimeMillis()) {
        file.parentFile?.mkdirs()
        file.writeText(format(info, thread, error, nowMs))
    }

    companion object {
        private const val MAX_CHARS = 6000

        fun format(info: String, thread: String, error: Throwable, nowMs: Long): String {
            val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
            val whenText = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(nowMs))
            val body = "Halko crash report\n$whenText\n$info\nThread: $thread\n\n$trace"
            return CrashScrubber.scrub(body).take(MAX_CHARS)
        }

        fun of(context: Context): CrashReporter = CrashReporter(File(context.applicationContext.filesDir, "diagnostics/last-crash.txt"))

        /** Records an uncaught crash, then lets Android handle it as usual. Call once from Application.onCreate. */
        fun install(context: Context, guard: StartGuard, info: String) {
            val reporter = of(context)
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                // First, so the room it frees is there for the report.
                runCatching { guard.crashed(error) }
                runCatching { reporter.record(info, thread.name, error) }
                previous?.uncaughtException(thread, error)
            }
        }
    }
}
