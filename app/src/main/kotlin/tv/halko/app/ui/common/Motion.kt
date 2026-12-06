// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut

/**
 * Motion shared by every screen: short, consistent durations, so the app keeps up with a remote's key repeat
 * and feels the same everywhere.
 */
object Motion {
    /** Small state changes: focus, a row folding, a label appearing. */
    const val QUICK = 120

    /** The focus backdrop changing as focus moves across cards: soft, but short enough for a quick scroll. */
    const val BACKDROP = 400

    /** One pulse of a loading placeholder's shimmer. */
    const val SHIMMER = 900

    /** Moving between screens. */
    const val SCREEN_IN = 150
    const val SCREEN_OUT = 100
}

/** A screen fading in as it opens (and as it comes back on Back). */
val ScreenEnter: EnterTransition = fadeIn(tween(Motion.SCREEN_IN))

/** The previous screen fading out underneath. */
val ScreenExit: ExitTransition = fadeOut(tween(Motion.SCREEN_OUT))
