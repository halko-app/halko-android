// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.launch

/**
 * Back on a long page goes to its top first; Back again, at the top, opens the side menu. Put the result on the page's
 * list. [first] takes focus at the top; without one it is the first thing in the list. For the side menu's own pages
 * only: elsewhere Back leaves the page.
 */
@Composable
internal fun backToTop(list: LazyListState, first: FocusRequester? = null, enabled: Boolean = true): Modifier =
    backToTop(enabled, scrolled = { list.firstVisibleItemIndex > 0 }, scroll = { list.scrollToItem(0) }, first = first)

/** The same for a grid. */
@Composable
internal fun backToTop(grid: LazyGridState): Modifier =
    backToTop(true, scrolled = { grid.firstVisibleItemIndex > 0 }, scroll = { grid.scrollToItem(0) }, first = null)

/** Whether this page is the one in front: one fading out under the next stays on screen a moment, and mustn't take Back. */
@Composable
internal fun pageInFront(): Boolean {
    val state by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    return state.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
}

@Composable
private fun backToTop(enabled: Boolean, scrolled: () -> Boolean, scroll: suspend () -> Unit, first: FocusRequester?): Modifier {
    val scope = rememberCoroutineScope()
    val own = remember { FocusRequester() }
    var inList by remember { mutableStateOf(false) }
    val down by remember { derivedStateOf { scrolled() } }
    // With focus elsewhere (the side menu, a page's tabs) Back keeps its own meaning.
    BackHandler(enabled = enabled && down && inList && pageInFront()) {
        scope.launch {
            scroll()
            // The top's cards are attached a frame or two after the scroll.
            androidx.compose.runtime.withFrameNanos { }
            // A first row scrolled sideways doesn't have its first card on screen: then what is there takes focus.
            if (first == null || !focusSoon(first)) focusSoon(own)
        }
    }
    return Modifier.onFocusChanged { inList = it.hasFocus }.focusRequester(own)
}
