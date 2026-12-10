// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle

/**
 * A person's name with their role straight under it. Room is kept for a two-line name and the role whatever the name's
 * length, so a row of people stays one height as it scrolls, without a hole between a short name and its role.
 */
@Composable
fun NameAndRole(nameStyle: TextStyle, roleStyle: TextStyle, name: @Composable () -> Unit, role: (@Composable () -> Unit)?) {
    Box(contentAlignment = Alignment.TopCenter) {
        Column(Modifier.alpha(0f).clearAndSetSemantics {}) {
            BasicText("", style = nameStyle, minLines = 2, maxLines = 2)
            BasicText("", style = roleStyle, minLines = 1, maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            name()
            role?.invoke()
        }
    }
}
