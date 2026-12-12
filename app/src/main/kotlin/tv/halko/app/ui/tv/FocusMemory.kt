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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Where focus was on one TV screen (one back-stack entry). Cards register with [rememberFocus]. Coming back to the
 * screen puts focus on the card that last had it, and focus arriving from the rail goes there too. When that card has
 * gone (a title removed from a row, a service taken off the page), the card now nearest the place it was takes focus
 * instead, so the viewer stays where they were and focus never falls to the side menu. With nothing focused yet, the
 * screen's first card.
 */
class FocusMemory : ViewModel() {
    internal var lastKey: String? = null
    internal var restorePending = false
    /** The middle of the last focused card, in the screen's coordinates. */
    internal var lastPlace: Offset? = null
    private val requesters = LinkedHashMap<String, FocusRequester>()
    private val places = HashMap<String, () -> Offset?>()
    /**
     * The lifecycle being watched. A section restored from the side menu keeps this memory but comes back as a new
     * entry with a new lifecycle, so the watch moves to it: still on the old one, leaving would never arm a restore.
     */
    private var watched: Lifecycle? = null
    private val leaving = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_STOP) {
            restorePending = true
            // Where the card is now, after any scrolling that focus caused.
            lastKey?.let { places[it]?.invoke() }?.let { lastPlace = it }
        }
    }

    internal fun register(key: String, requester: FocusRequester, place: () -> Offset?) {
        requesters[key] = requester
        places[key] = place
    }

    internal fun unregister(key: String, requester: FocusRequester) {
        if (requesters[key] === requester) {
            requesters.remove(key)
            places.remove(key)
        }
    }

    /**
     * The card to focus when focus enters the screen: the last one used; if it has gone, the one nearest where it was;
     * else the first on screen.
     */
    fun target(): FocusRequester? = lastKey?.let(requesters::get) ?: nearest() ?: requesters.values.firstOrNull()

    /** The card drawn nearest the last focused card's place, keeping to its row before moving to another. */
    private fun nearest(): FocusRequester? {
        val from = lastPlace ?: return null
        val key = requesters.keys.minByOrNull { k ->
            val at = places[k]?.invoke() ?: return@minByOrNull Float.MAX_VALUE
            nearness(from, at)
        } ?: return null
        return requesters[key].takeIf { places[key]?.invoke() != null }
    }

    /** Hands focus on once the remembered card can't take it back: to the card nearest its place. */
    internal fun restoreNearest(): Boolean {
        restorePending = false
        val requester = nearest() ?: return false
        return runCatching { requester.requestFocus() }.getOrDefault(false)
    }

    /** Leaving the screen (opening a title, the player…) arms a restore for when it's shown again. */
    internal fun watch(lifecycle: Lifecycle) {
        if (watched === lifecycle) return
        watched?.removeObserver(leaving)
        watched = lifecycle
        lifecycle.addObserver(leaving)
    }

    override fun onCleared() {
        watched?.removeObserver(leaving)
        watched = null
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
    // The card never came back (it was removed meanwhile): the one now in its place takes focus. Either way it mustn't
    // pull focus later, when it is drawn again.
    return restoreNearest()
}

/**
 * For the shell, on any screen being returned to: if its remembered card hasn't taken focus back, and the screen
 * didn't settle it itself ([awaitRestore]), the card nearest its place does.
 */
internal suspend fun FocusMemory.settleReturn() {
    if (!restorePending || lastKey == null) return
    repeat(RESTORE_WAIT_FRAMES + SETTLE_EXTRA_FRAMES) {
        withFrameNanos { }
        if (!restorePending) return
    }
    restoreNearest()
}

/** Frames the shell allows a returning screen beyond its own wait before it settles focus itself. */
private const val SETTLE_EXTRA_FRAMES = 4

/** Frames a returning screen waits for its remembered card, which asks for focus two frames after it is drawn. */
private const val RESTORE_WAIT_FRAMES = 6

/** Remembers when this card is focused, and takes focus back when its screen is returned to. */
fun Modifier.rememberFocus(key: String): Modifier = composed {
    val owner = LocalViewModelStoreOwner.current ?: return@composed this
    val memory: FocusMemory = viewModel(viewModelStoreOwner = owner)
    val requester = remember { FocusRequester() }
    // Where the card is drawn, read only when focus has to find the nearest card.
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    (owner as? LifecycleOwner)?.let { memory.watch(it.lifecycle) }
    DisposableEffect(key, memory) {
        memory.register(key, requester) { placed[0]?.takeIf { it.isAttached }?.boundsInRoot()?.center }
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
    onPlaced { placed[0] = it }
        .focusRequester(requester)
        .onFocusChanged {
            if (it.isFocused) {
                memory.lastKey = key
                memory.lastPlace = placed[0]?.takeIf { c -> c.isAttached }?.boundsInRoot()?.center
            }
        }
}

/**
 * How far [to] is from [from] for finding the card in a removed one's place: a row's height counts for more than the
 * same distance along the row, so a neighbour in the same row wins over a card above or below.
 */
internal fun nearness(from: Offset, to: Offset): Float = kotlin.math.abs(to.y - from.y) * ROW_WEIGHT + kotlin.math.abs(to.x - from.x)

private const val ROW_WEIGHT = 3f
