// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.setup

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeoutOrNull
import tv.halko.app.data.ServerReach
import tv.halko.app.data.iptv.PlaylistStatus
import tv.halko.app.player.AudioPassthrough
import tv.halko.app.provider.HdrFormats
import tv.halko.app.provider.HdrSupport
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.ProviderException

/** How a server answered when it was checked. */
sealed interface ServerCheck {
    data object Checking : ServerCheck
    data class Working(val libraries: Int) : ServerCheck

    /** The connection was refused or never made. */
    data object Offline : ServerCheck

    /** Connected, then nothing came back in time. */
    data object NotAnswering : ServerCheck

    /** It answered with a refusal; [message] is in Halko's words. */
    data class Refused(val message: String) : ServerCheck

    val failed: Boolean get() = this !is Checking && this !is Working
}

/** A check's answer: a word or two, and a sentence under it with what to do. */
data class CheckWords(val value: String, val detail: String? = null, val failed: Boolean = false)

/** What this device says it can play. */
data class DeviceFacts(
    /** The largest picture the screen takes, long side first, and its fastest rate at that size; null when it doesn't say. */
    val screen: Screen?,
    /** Null when the screen doesn't say. */
    val hdr: HdrSupport?,
    val video: Set<String>,
    val eightBitOnly: Set<String>,
    /** Sound formats the TV or receiver takes as they are. */
    val passthrough: Set<String>,
    val passthroughMode: AudioPassthrough,
) {
    data class Screen(val width: Int, val height: Int, val hz: Int)
}

/** Settings › Set up Halko › Check my set-up: asks each server, and puts the answers in words. */
object SetupCheck {
    private const val WAIT_MS = 12_000L

    /** Asks [source] for its libraries, which needs both the server and the sign-in to be working. */
    suspend fun ask(source: MediaSource, reach: ServerReach, waitMs: Long = WAIT_MS): ServerCheck = try {
        val libraries = withTimeoutOrNull(waitMs) { source.libraries() }
        if (libraries == null) {
            ServerCheck.NotAnswering
        } else {
            reach.answered(source.id)
            ServerCheck.Working(libraries.size)
        }
    } catch (_: TimeoutCancellationException) {
        // A server's own wait ran out before this one's.
        ServerCheck.NotAnswering
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        when (reach.failed(source.id, e)) {
            ServerReach.Why.OFFLINE -> ServerCheck.Offline
            ServerReach.Why.NOT_ANSWERING -> ServerCheck.NotAnswering
            // Only Halko's own failures have words fit to show.
            null -> ServerCheck.Refused((e as? ProviderException)?.message?.takeIf { it.isNotBlank() } ?: "The server answered with an error.")
        }
    }

    fun words(check: ServerCheck): CheckWords = when (check) {
        ServerCheck.Checking -> CheckWords("Checking…")
        is ServerCheck.Working -> CheckWords(
            "Working",
            when (check.libraries) {
                0 -> "Signed in, but it has no film or TV libraries for this user."
                1 -> "1 library"
                else -> "${check.libraries} libraries"
            },
        )
        ServerCheck.Offline -> CheckWords("Offline", "Check that it's switched on and that this device is on the right network.", failed = true)
        ServerCheck.NotAnswering -> CheckWords("Not answering", "It's there but slow to answer. Try again in a minute.", failed = true)
        is ServerCheck.Refused -> CheckWords("Needs a look", check.message, failed = true)
    }

    /** [updated] says when, as "2 hours ago". */
    fun words(status: PlaylistStatus?, updated: (Long) -> String): CheckWords {
        val last = status?.lastRefreshEpochMs
        val at = last?.let { "Channels and guide updated ${updated(it).replaceFirstChar(Char::lowercase)}" }
        return when {
            status?.refreshing == true -> CheckWords("Updating…")
            status?.error != null -> CheckWords("Needs a look", listOfNotNull(status.error.trimEnd('.') + ".", at?.let { "$it." }).joinToString(" "), failed = true)
            last == null -> CheckWords("Not updated yet", "Select it to update it now.".takeIf { status != null })
            // Not "Working": nothing is asked until it is updated.
            else -> CheckWords("Updated", at)
        }
    }

    /** The line for the whole page. */
    fun summary(servers: Collection<ServerCheck>, playlists: Collection<CheckWords>): String {
        val failed = servers.count { it.failed } + playlists.count { it.failed }
        return when {
            servers.isEmpty() && playlists.isEmpty() -> "No servers or playlists yet"
            servers.any { it is ServerCheck.Checking } -> "Checking…"
            failed == 0 -> "Nothing wrong found"
            failed == 1 -> "1 thing needs a look"
            else -> "$failed things need a look"
        }
    }

    fun screen(facts: DeviceFacts): CheckWords {
        val s = facts.screen ?: return CheckWords("Doesn't say")
        return CheckWords("${s.width} × ${s.height}" + if (s.hz > 0) ", up to ${s.hz} Hz" else "")
    }

    fun hdr(facts: DeviceFacts): CheckWords {
        val hdr = facts.hdr ?: return CheckWords("Doesn't say")
        val names = names(hdr.output)
        if (names.isNotEmpty()) return CheckWords(names.joinToString())
        val detail = when {
            names(hdr.display).isNotEmpty() -> "The screen shows HDR, but this device doesn't decode it."
            names(hdr.decoders).isNotEmpty() -> "This device decodes HDR, but the screen doesn't show it, so it's turned into ordinary colour."
            else -> null
        }
        return CheckWords("None", detail)
    }

    private fun names(f: HdrFormats): List<String> = listOfNotNull(
        "Dolby Vision".takeIf { f.dolbyVision.isNotEmpty() }, "HDR10+".takeIf { f.hdr10Plus }, "HDR10".takeIf { f.hdr10 }, "HLG".takeIf { f.hlg },
    )

    fun video(facts: DeviceFacts): CheckWords = CheckWords(
        VIDEO.filterKeys { it in facts.video }.map { (codec, name) -> if (codec in facts.eightBitOnly) "$name (8-bit only)" else name }.joinToString(),
        "A server that can convert video does so for anything else.",
    )

    fun passthrough(facts: DeviceFacts): CheckWords {
        val names = SOUND.filterKeys { it in facts.passthrough }.values
        return when {
            facts.passthroughMode == AudioPassthrough.OFF -> CheckWords("Off", "Turned off in Settings › Playback, so this device decodes all sound.")
            names.isEmpty() -> CheckWords("None", "Nothing connected reports any, so this device decodes all sound.")
            facts.passthroughMode == AudioPassthrough.ON -> CheckWords(names.joinToString(), "Turned on for all in Settings › Playback, whatever is connected.")
            else -> CheckWords(names.joinToString(), "What's connected takes these as they are.")
        }
    }

    private val VIDEO = linkedMapOf("h264" to "H.264", "hevc" to "HEVC", "av1" to "AV1", "vp9" to "VP9", "vp8" to "VP8", "mpeg2video" to "MPEG-2")
    private val SOUND = linkedMapOf("ac3" to "Dolby Digital", "eac3" to "Dolby Digital Plus", "truehd" to "Dolby TrueHD", "dca" to "DTS")
}
