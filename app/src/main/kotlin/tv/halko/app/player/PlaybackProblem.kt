// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource

/** Says in plain words why something wouldn't play, keeping the server's number or the player's code for reports. */
object PlaybackProblem {

    /** [start] is how the sentence begins, such as "Playback failed". */
    fun message(start: String, error: PlaybackException): String =
        message(start, error.errorCode, error.errorCodeName, httpStatus(error))

    /**
     * Why [server]'s copy didn't play, as the first sentence of a notice ("Den is offline. Playing from Media box.") or
     * a failure. [why] is null when the server was reached; then it doesn't say whose fault it was.
     */
    fun because(server: String, why: tv.halko.app.data.ServerReach.Why?): String = when (why) {
        tv.halko.app.data.ServerReach.Why.OFFLINE -> "$server is offline."
        tv.halko.app.data.ServerReach.Why.NOT_ANSWERING -> "$server isn't answering."
        null -> "Couldn't play this from $server."
    }

    /** Why playback didn't start: [server] couldn't be reached ([why]), or [error] says what went wrong. */
    fun startFailed(server: String, why: tv.halko.app.data.ServerReach.Why?, error: Exception): String {
        val because = because(server, why)
        return when {
            why == tv.halko.app.data.ServerReach.Why.OFFLINE -> "$because Check it's switched on and on the same network."
            why != null -> "$because Try again in a moment."
            error is tv.halko.app.provider.ServerRefusal -> refused(server, error)
            error is tv.halko.app.provider.ProviderException -> error.message ?: "Couldn't start playback."
            else -> "Couldn't start playback. Check the server is online."
        }
    }

    /** [server] was reached and said no: a refusal is never about the server being offline. */
    private fun refused(server: String, refusal: tv.halko.app.provider.ServerRefusal): String = when {
        refusal.kind == tv.halko.app.provider.ServerRefusal.Kind.PROFILE_PIN -> "$server wants this profile's PIN before it will play."
        refusal.kind == tv.halko.app.provider.ServerRefusal.Kind.UPDATE_NEEDED ->
            "$server needs a newer version of Halko. Check for one in Settings › About & updates."
        refusal.temporary -> "$server is busy. Try again in a moment."
        else -> refusal.detail?.trim()?.takeIf { it.isNotEmpty() }?.let { "$server: " + if (it.endsWith('.') || it.endsWith('!') || it.endsWith('?')) it else "$it." } ?: "$server wouldn't play this."
    }

    /** The notice when playback moves to [next] because of [because]. */
    fun movedTo(because: String?, next: String): String = listOfNotNull(because, "Playing from $next.").joinToString(" ")

    /**
     * What to show when [server] ended this playback for good. After a long pause it is the server's own rule, not a
     * fault, so it says so and offers to resume; nothing about signing in or failing.
     */
    fun ended(server: String, kind: tv.halko.app.provider.ServerRefusal.Kind): PlayerUiState.Failed =
        if (kind == tv.halko.app.provider.ServerRefusal.Kind.PAUSED_TOO_LONG) {
            PlayerUiState.Failed("$server stopped this after a long pause.", retry = "Resume", checkSetUp = false)
        } else {
            PlayerUiState.Failed("$server ended this playback.", checkSetUp = false)
        }

    /** Why a server didn't make subtitles: its own words when it refused (a limit reached, say). */
    fun subtitlesNotMade(error: Exception): String = when (error) {
        is tv.halko.app.provider.ServerRefusal -> error.detail ?: "The server couldn't make them."
        is tv.halko.app.provider.ProviderException -> error.message ?: "The server couldn't make them."
        else -> "The server couldn't be reached."
    }

    fun httpStatus(error: PlaybackException): Int? =
        (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode

    fun message(start: String, errorCode: Int, codeName: String, httpStatus: Int?): String {
        if (errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && httpStatus != null) {
            return "$start: ${answer(httpStatus)} ($httpStatus)."
        }
        val why = reason(errorCode) ?: return "$start ($codeName)."
        return "$start: $why ($codeName)."
    }

    private fun answer(status: Int): String = when {
        status == 404 || status == 410 -> "the server couldn't find it"
        status == 401 || status == 403 -> "the server wouldn't allow it"
        status == 429 -> "the server is too busy"
        status >= 500 -> "the server had an error"
        else -> "the server answered with an error"
    }

    private fun reason(errorCode: Int): String? = when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        -> "the server couldn't be reached"
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "the file couldn't be found"
        // Before the decoder range, which it falls inside: the file is fine, Android took the decoder back.
        PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED -> "the device needed the decoder for something else"
        in PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED..PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ->
            "the stream couldn't be read"
        in PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED ->
            "this device can't decode the video or sound"
        in PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED..PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED ->
            "this device couldn't play the sound"
        in PlaybackException.ERROR_CODE_DRM_UNSPECIFIED..PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED ->
            "it is protected and can't be played here"
        else -> null
    }
}
