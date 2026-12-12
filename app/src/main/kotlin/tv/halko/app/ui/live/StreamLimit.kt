// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import tv.halko.app.provider.StreamAllowance

/**
 * Counts the connections a player's streams hold open, so a channel change can wait for the old one to close before
 * asking for the next: an account that allows one stream at a time refuses a second, even for a moment.
 */
@OptIn(UnstableApi::class)
class OpenStreams : TransferListener {
    private val open = MutableStateFlow(0)

    val count: Int get() = open.value

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (isNetwork) opened()
    }

    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) = Unit

    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (isNetwork) closed()
    }

    internal fun opened() = open.update { it + 1 }

    internal fun closed() = open.update { (it - 1).coerceAtLeast(0) }

    /** Waits until every connection has closed, or [timeoutMs] has passed, so a channel change is never held up long. */
    suspend fun awaitClosed(timeoutMs: Long = CLOSE_WAIT_MS) {
        withTimeoutOrNull(timeoutMs) { open.first { it == 0 } }
    }

    companion object {
        const val CLOSE_WAIT_MS = 300L
    }
}

/** What Live TV does when a playlist account refuses a channel, and the words it uses. */
object StreamLimit {
    /** The wait before the one retry: a provider may take a moment to free the stream just closed. */
    const val RETRY_MS = 3_000L

    /** Answers providers give when an account has no stream free; which one depends on the panel. */
    private val REFUSALS = setOf(401, 403, 456, 458, 509)

    /** Whether [httpStatus] may mean the account's streams are all in use (it may also be a plain refusal). */
    fun mayBeFull(httpStatus: Int?): Boolean = httpStatus in REFUSALS

    /** Whether [allowance] shows every stream in use. */
    fun full(allowance: StreamAllowance?): Boolean {
        val active = allowance?.active ?: return false
        return active >= allowance.max
    }

    /**
     * The failure when [playlist] has all its [limit] streams in use. A provider can be slow to free the stream Halko
     * has just closed, so it doesn't say the stream is on another device.
     */
    fun message(playlist: String, limit: Int): String =
        if (limit == 1) "$playlist allows one stream at a time, and it's in use. Stop it on any other device, or wait a minute, then try again."
        else "$playlist allows $limit streams at a time, and all of them are in use. Stop one on another device, or wait a minute, then try again."
}
