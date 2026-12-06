// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

/** How a server's profile wants subtitles drawn. Colours are ARGB; [textSize] is a fraction of the video height. */
data class SubtitleAppearance(
    val textSize: Float,
    /** A font family name ("serif", "monospace" or a real family); null for the default. */
    val fontFamily: String?,
    val textColour: Int,
    /** Transparent when there's no box behind the text. */
    val backgroundColour: Int,
    val edge: Edge,
    val edgeColour: Int,
    val position: Position,
) {
    enum class Edge { NONE, OUTLINE, DROP_SHADOW }
    enum class Position { BOTTOM, LOWER_THIRD, TOP }
}
