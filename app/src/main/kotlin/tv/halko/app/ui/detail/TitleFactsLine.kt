// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import tv.halko.app.ui.common.AgeRatingBadge

/** The line as a screen reader says it: "2019, rated MA 15+, 2h 11m". */
internal fun titleFactsDescription(facts: List<TitleFact>): String =
    facts.joinToString(", ") { if (it is TitleFact.Rated) "rated ${it.text}" else it.text }

/** A title's facts on one line, as plain text with the age rating in its badge. Wraps rather than cutting a fact short. */
@Composable
fun TitleFactsLine(facts: List<TitleFact>, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    if (facts.isEmpty()) return
    // As tall as a line with a badge even when there is none, so a page doesn't shift as titles change.
    val height = if (style.lineHeight.isSp) with(LocalDensity.current) { style.lineHeight.toDp() } + 4.dp else 0.dp
    FlowRow(
        modifier
            .heightIn(min = height)
            // One stop for a screen reader, as the line reads.
            .clearAndSetSemantics { contentDescription = titleFactsDescription(facts) },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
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
