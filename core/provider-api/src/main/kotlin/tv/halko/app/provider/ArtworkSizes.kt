// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

/**
 * Pixel sizes to request artwork at, so images are sharp on the panel without wasting bandwidth. Tuned for a
 * 1920-pixel-wide interface; a 4K interface doubles them.
 */
class ArtworkSizes(screenWidthPx: Int = 1920) {
    private val scale = screenWidthPx.coerceIn(1280, 3840) / 1920f
    private fun px(base: Int) = (base * scale).toInt()

    /** 2:3 posters (cards, collections, playlists). */
    val posterWidth = px(300)
    val posterHeight = posterWidth * 3 / 2

    /** Full-screen backdrops (title pages, Home and focus backdrops). */
    val backdropWidth = px(1920)
    val backdropHeight = backdropWidth * 9 / 16

    /** 16:9 stills on episode, Continue Watching and extra cards. */
    val thumbWidth = px(560)
    val thumbHeight = thumbWidth * 9 / 16

    /** Clear logos over the hero. */
    val logoWidth = px(800)
    val logoHeight = logoWidth * 31 / 80

    /** Cast and crew headshots. */
    val photoWidth = px(200)

    /** Chapter pictures in the player. */
    val chapterWidth = px(320)
    val chapterHeight = chapterWidth * 9 / 16
}
