// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The height of the phone's floating bottom bar (zero when it is hidden). The bar floats over the screens, so
 * content scrolls under it; a list adds this to its bottom padding so its last item can be scrolled clear.
 */
val LocalBottomBarInset = compositionLocalOf<Dp> { 0.dp }
