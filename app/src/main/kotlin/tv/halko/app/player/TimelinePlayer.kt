// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/**
 * The player as the screen sees it: on the title's timeline rather than the stream's.
 *
 * A server stream can start part-way into a file (a Silo remux from the resume point). The stream's position 0 is then
 * [offsetMs] into the title, so positions and the duration are shifted to match, and the seek bar, markers, previews
 * and resume points all agree. When the stream can't seek everywhere itself, a seek beyond what it holds goes to
 * [onReanchor] so the server can start a new stream there; until it arrives the target is what's reported.
 */
@OptIn(UnstableApi::class)
class TimelinePlayer(val exo: ExoPlayer) : ForwardingPlayer(exo) {
    @Volatile var offsetMs: Long = 0
    /** The title's full runtime when the server knows it; otherwise the stream's own length (plus the offset). */
    @Volatile var titleDurationMs: Long? = null
    @Volatile var canSeekAnywhere: Boolean = true
    /** Asked to move the stream to a title position it doesn't hold. */
    var onReanchor: ((Long) -> Unit)? = null
    /** Told when a seek lands inside the stream: a new stream asked for by an earlier seek is no longer wanted. */
    var onSeekWithinStream: (() -> Unit)? = null
    /** Told of every seek, on the title's timeline. */
    var onSeek: ((Long) -> Unit)? = null
    /** A reanchor in progress: the title position the user asked for. */
    @Volatile var pendingSeekMs: Long? = null

    override fun getCurrentPosition(): Long = pendingSeekMs ?: (super.getCurrentPosition() + offsetMs)

    override fun getContentPosition(): Long = pendingSeekMs ?: (super.getContentPosition() + offsetMs)

    override fun getBufferedPosition(): Long = pendingSeekMs ?: (super.getBufferedPosition() + offsetMs)

    override fun getContentBufferedPosition(): Long = pendingSeekMs ?: (super.getContentBufferedPosition() + offsetMs)

    override fun getDuration(): Long = titleDurationMs ?: super.getDuration().let { if (it == C.TIME_UNSET) it else it + offsetMs }

    override fun getContentDuration(): Long = titleDurationMs ?: super.getContentDuration().let { if (it == C.TIME_UNSET) it else it + offsetMs }

    override fun seekTo(positionMs: Long) = route(positionMs)

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) = route(positionMs)

    override fun seekBack() = route((currentPosition - seekBackIncrement).coerceAtLeast(0))

    override fun seekForward() = route(currentPosition + seekForwardIncrement)

    /** Seeks the stream when it holds [titleMs]; otherwise asks for a new stream from there. */
    private fun route(titleMs: Long) {
        val target = titleDurationMs?.let { titleMs.coerceIn(0, it) } ?: titleMs.coerceAtLeast(0)
        val local = target - offsetMs
        onSeek?.invoke(target)
        val reanchor = onReanchor
        if (canSeekAnywhere || reanchor == null || local in 0..available()) {
            pendingSeekMs = null
            onSeekWithinStream?.invoke()
            super.seekTo(local.coerceAtLeast(0))
        } else {
            pendingSeekMs = target
            reanchor(target)
        }
    }

    /** How far into the stream a seek can land: what the server has produced so far. */
    private fun available(): Long {
        val length = super.getDuration()
        return if (length != C.TIME_UNSET && length > 0) length else super.getBufferedPosition()
    }

    /** Points the wrapper at a new stream (after a replan). */
    fun retarget(offsetMs: Long, titleDurationMs: Long?, canSeekAnywhere: Boolean) {
        this.offsetMs = offsetMs
        this.titleDurationMs = titleDurationMs
        this.canSeekAnywhere = canSeekAnywhere
    }
}

/** The ExoPlayer behind a player, for details only it has (the video format). */
@OptIn(UnstableApi::class)
fun Player.exoPlayer(): ExoPlayer? = (this as? ExoPlayer) ?: (this as? TimelinePlayer)?.exo
