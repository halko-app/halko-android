// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A poster's name and the line under it: what a scrolled library shows of the row above. */
private val PosterText = 54.dp

/** Where a grid's focused row stops: the row above shows its names, not a strip of its posters. */
internal fun gridPivot(rowGap: Dp): Dp = PosterText + rowGap

/** The same for titled rows, which have their title in between as well. */
internal val ShelfPivot = PosterText + RowGap + 28.dp

/** How far to scroll so a card at [offset], [size] long, starts [pivot] into a view [container] long, or fits its end. */
internal fun pivotScroll(offset: Float, size: Float, container: Float, pivot: Float): Float {
    val start = if (size <= container) minOf(pivot, container - size) else 0f
    return offset - start
}

/**
 * Below some fixed tabs, a list scrolls so the focused card starts [pivot] from its top. [content] is given what to wrap
 * the rows' own sideways lists in, so those scroll as usual.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvRowPivot(pivot: Dp, content: @Composable (sideways: @Composable (@Composable () -> Unit) -> Unit) -> Unit) {
    val usual = LocalBringIntoViewSpec.current
    val px = with(LocalDensity.current) { pivot.toPx() }
    val spec = remember(px) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                pivotScroll(offset, size, containerSize, px)
        }
    }
    val sideways: @Composable (@Composable () -> Unit) -> Unit = remember(usual) {
        { row -> CompositionLocalProvider(LocalBringIntoViewSpec provides usual) { row() } }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec) { content(sideways) }
}
