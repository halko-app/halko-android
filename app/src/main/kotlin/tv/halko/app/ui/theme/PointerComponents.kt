// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.theme

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.tv.material3.ButtonColors
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ButtonScale
import androidx.tv.material3.ClickableSurfaceBorder
import androidx.tv.material3.ClickableSurfaceColors
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ClickableSurfaceScale
import androidx.tv.material3.ClickableSurfaceShape
import androidx.tv.material3.OutlinedButtonDefaults
import tv.halko.app.isTelevision

// tv-material's clickable components answer the remote's OK and accessibility only: a mouse, a pointer remote or a touch
// screen does nothing on them. These are the same components with a pointer added; screens use these, and
// PointerComponentsTest checks that they do.

/**
 * Mouse, pointer remote and touch for a tv-material component that shares [interactions]. A click moves focus here and acts,
 * as reaching it with the remote and pressing OK would; a long press or the right button does what holding OK does; and the
 * component under the pointer looks focused, without taking focus, so nothing scrolls or changes page as the pointer passes.
 */
fun Modifier.pointerClicks(
    interactions: MutableInteractionSource,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
): Modifier = if (!enabled) this else composed {
    val click by rememberUpdatedState(onClick)
    val longClick by rememberUpdatedState(onLongClick)
    val hasLongClick = onLongClick != null
    val focus = remember { FocusRequester() }
    val context = LocalContext.current
    // Only on a TV, where the remote carries on from here; a phone's rows don't show focus after a tap.
    fun takeFocus() {
        if (context.isTelevision()) runCatching { focus.requestFocus() }
    }
    HoverLooksFocused(interactions)
    this
        .focusRequester(focus)
        .hoverable(interactions)
        .pointerInput(Unit) {
            // The right button never counts as a click, so it can't start something by accident.
            awaitEachGesture {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                    event.changes.forEach { it.consume() }
                    longClick?.let { act ->
                        takeFocus()
                        act()
                    }
                }
            }
        }
        .pointerInput(hasLongClick) {
            detectTapGestures(
                onTap = {
                    takeFocus()
                    click()
                },
                onLongPress = if (hasLongClick) {
                    {
                        takeFocus()
                        longClick?.invoke()
                    }
                } else {
                    null
                },
            )
        }
}

/** While a mouse is over the component, it draws as it does with focus: tv-material has no look of its own for hover. */
@Composable
internal fun HoverLooksFocused(interactions: MutableInteractionSource) {
    val hovered by interactions.collectIsHoveredAsState()
    if (hovered) {
        DisposableEffect(interactions) {
            val focus = FocusInteraction.Focus()
            interactions.tryEmit(focus)
            onDispose { interactions.tryEmit(FocusInteraction.Unfocus(focus)) }
        }
    }
}

/** The mouse wheel, before any list below sees it: [onWheel] gets the movement (down is positive), true uses it up. */
fun Modifier.onWheel(onWheel: (Offset) -> Boolean): Modifier = composed {
    val act by rememberUpdatedState(onWheel)
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type != PointerEventType.Scroll) continue
                if (act(event.changes.first().scrollDelta)) event.changes.forEach { it.consume() }
            }
        }
    }
}

/**
 * A mouse moving over this, for controls that show while the viewer is doing something; with [presses], its buttons and
 * wheel too. Touch doesn't count.
 */
fun Modifier.onMouseMove(presses: Boolean = false, onMove: () -> Unit): Modifier = composed {
    val act by rememberUpdatedState(onMove)
    pointerInput(Unit) {
        awaitPointerEventScope {
            // A layout change under a resting pointer also sends events, and a hovering pointer's change has no previous
            // position: only a place that differs from the last one seen is a movement.
            var last: Offset? = null
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val mouse = event.changes.firstOrNull { it.type == PointerType.Mouse } ?: continue
                val moved = last != null && mouse.position != last
                last = mouse.position
                val used = when (event.type) {
                    PointerEventType.Move -> moved
                    PointerEventType.Press, PointerEventType.Scroll -> presses
                    else -> false
                }
                if (used) act()
            }
        }
    }
}

/** tv-material's clickable Surface, for the pointer too. */
@Composable
fun TvSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    shape: ClickableSurfaceShape = ClickableSurfaceDefaults.shape(),
    colors: ClickableSurfaceColors = ClickableSurfaceDefaults.colors(),
    scale: ClickableSurfaceScale = ClickableSurfaceDefaults.scale(),
    border: ClickableSurfaceBorder = ClickableSurfaceDefaults.border(),
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    content: @Composable BoxScope.() -> Unit,
) = androidx.tv.material3.Surface(
    onClick = onClick,
    modifier = modifier.pointerClicks(interactionSource, enabled, onClick, onLongClick),
    onLongClick = onLongClick,
    enabled = enabled,
    shape = shape,
    colors = colors,
    scale = scale,
    border = border,
    interactionSource = interactionSource,
    content = content,
)

/** tv-material's Button, for the pointer too. */
@Composable
fun TvButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.colors(),
    content: @Composable RowScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    androidx.tv.material3.Button(
        onClick = onClick,
        modifier = modifier.pointerClicks(interactions, enabled, onClick),
        enabled = enabled,
        colors = colors,
        interactionSource = interactions,
        content = content,
    )
}

/** tv-material's OutlinedButton, for the pointer too. */
@Composable
fun TvOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    scale: ButtonScale = OutlinedButtonDefaults.scale(),
    colors: ButtonColors = OutlinedButtonDefaults.colors(),
    content: @Composable RowScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    androidx.tv.material3.OutlinedButton(
        onClick = onClick,
        modifier = modifier.pointerClicks(interactions, enabled, onClick),
        enabled = enabled,
        scale = scale,
        colors = colors,
        interactionSource = interactions,
        content = content,
    )
}
