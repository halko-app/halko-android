// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import tv.halko.app.ui.common.AgeRatingBadge

/** A title's facts on one line, as plain text with the age rating in its badge. Wraps rather than cutting a fact short. */
@Composable
fun TitleFactsLine(facts: List<TitleFact>, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    if (facts.isEmpty()) return
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        facts.forEach { fact ->
            when (fact) {
                is TitleFact.Plain -> BasicText(fact.text, style = style.copy(color = color))
                is TitleFact.Rated -> AgeRatingBadge(fact.rating, style, color)
            }
        }
    }
}
