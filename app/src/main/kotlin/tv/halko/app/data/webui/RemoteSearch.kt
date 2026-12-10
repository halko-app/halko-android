// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.webui

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Words typed on the web set-up page, for this device's Search. They go only to a screen that is showing: Halko listens
 * while it is in front with no player on screen (RemoteSearchListener), and nothing waits to pop up later. They stay on
 * the local network, as everything on that page does.
 */
class RemoteSearch {
    enum class Sent { YES, NOT_SHOWING, EMPTY }

    private val flow = MutableSharedFlow<String>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Collected by RemoteSearchListener while Halko is in front. */
    val words: SharedFlow<String> = flow.asSharedFlow()

    fun send(typed: String): Sent {
        val words = clean(typed)
        if (words.isEmpty()) return Sent.EMPTY
        if (flow.subscriptionCount.value == 0) return Sent.NOT_SHOWING
        flow.tryEmit(words)
        return Sent.YES
    }

    companion object {
        const val MAX_LENGTH = 100

        /** One line of plain words: control characters become spaces, runs of spaces one, and it is cut to [MAX_LENGTH], never through a character. */
        fun clean(typed: String): String =
            typed.map { if (it.isISOControl()) ' ' else it }.joinToString("")
                .replace(Regex("\\s+"), " ").trim().take(MAX_LENGTH)
                .let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }.trim()
    }
}
