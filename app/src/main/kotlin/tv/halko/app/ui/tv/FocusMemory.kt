// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Where focus was on one TV screen (one back-stack entry). Cards register with [rememberFocus]. Coming back to the
 * screen puts focus on the card that last had it, and focus arriving from the rail goes there too, or to the
 * screen's first card when nothing has been focused yet.
 */
class FocusMemory : ViewModel() {
    internal var lastKey: String? = null
    internal var restorePending = false
    private val requesters = LinkedHashMap<String, FocusRequester>()
    private var watching = false

    internal fun register(key: String, requester: FocusRequester) {
        requesters[key] = requester
    }

    internal fun unregister(key: String, requester: FocusRequester) {
        if (requesters[key] === requester) requesters.remove(key)
    }

    /** The card to focus when focus enters the screen: the last one used, else the first on screen. */
    fun target(): FocusRequester? = lastKey?.let(requesters::get) ?: requesters.values.firstOrNull()

    /** Leaving the screen (opening a title, the player…) arms a restore for when it's shown again. */
    internal fun watch(lifecycle: Lifecycle) {
        if (watching) return
        watching = true
        lifecycle.addObserver(LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) restorePending = true })
    }
}

/** The [FocusMemory] of the screen this is drawn in, or null outside a back-stack entry. */
@Composable
internal fun currentFocusMemory(): FocusMemory? {
    val owner = LocalViewModelStoreOwner.current ?: return null
    return viewModel(viewModelStoreOwner = owner)
}

/**
 * For a screen's own first-focus effect. When the screen is being returned to and a card was focused on it, waits a
 * few frames for that card to take focus back, and returns true if it did: the screen then leaves focus and scroll
 * alone. Returns false on a first visit, or when the card has gone, and the screen gives its usual first focus.
 */
internal suspend fun FocusMemory?.awaitRestore(): Boolean {
    if (this == null || !restorePending || lastKey == null) return false
    repeat(RESTORE_WAIT_FRAMES) {
        withFrameNanos { }
        if (!restorePending) return true
    }
    // The card never came back: don't let it pull focus later, when it is drawn again.
    restorePending = false
    return false
}

/** Frames a returning screen waits for its remembered card, which asks for focus two frames after it is drawn. */
private const val RESTORE_WAIT_FRAMES = 6

/** Remembers when this card is focused, and takes focus back when its screen is returned to. */
fun Modifier.rememberFocus(key: String): Modifier = composed {
    val owner = LocalViewModelStoreOwner.current ?: return@composed this
    val memory: FocusMemory = viewModel(viewModelStoreOwner = owner)
    val requester = remember { FocusRequester() }
    (owner as? LifecycleOwner)?.let { memory.watch(it.lifecycle) }
    DisposableEffect(key, memory) {
        memory.register(key, requester)
        onDispose { memory.unregister(key, requester) }
    }
    LaunchedEffect(key, memory) {
        if (memory.restorePending && memory.lastKey == key) {
            // After the screen's own first-frame focus requests, so the remembered card wins.
            withFrameNanos { }
            withFrameNanos { }
            if (runCatching { requester.requestFocus() }.getOrDefault(false)) memory.restorePending = false
        }
    }
    focusRequester(requester).onFocusChanged { if (it.isFocused) memory.lastKey = key }
}
