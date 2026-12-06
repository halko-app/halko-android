// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

/**
 * The episode a show's Play button should start. When the server says when episodes were last watched, it follows the
 * most recent one: resume it if it's part-watched, otherwise the episode after it. Without dates, it's the first
 * episode after the last one watched. When every episode is watched it starts again from the first. Specials
 * (season 0) only count when there's nothing else.
 */
fun upNextEpisode(episodes: List<MediaItem>): MediaItem? {
    val regular = episodes.filter { it.seasonNumber != 0 }.ifEmpty { episodes }
    val ordered = regular.sortedWith(compareBy({ it.seasonNumber ?: 0 }, { it.episodeNumber ?: 0 }))
    if (ordered.isEmpty()) return null
    val recent = ordered.withIndex()
        .filter { (_, e) -> e.watchState.lastWatchedAtEpochMs != null && (e.watchState.watched || e.watchState.positionMs > 0) }
        .maxByOrNull { (_, e) -> e.watchState.lastWatchedAtEpochMs!! }
    if (recent != null) {
        val (index, episode) = recent
        if (!episode.watchState.watched) return episode
        return ordered.getOrNull(index + 1) ?: ordered.first()
    }
    val lastWatched = ordered.indexOfLast { it.watchState.watched }
    return ordered.drop(lastWatched + 1).firstOrNull() ?: ordered.first()
}

/** "Resume S2 E3", "Play S2 E3", or plain "Play" when the numbers are unknown. */
fun MediaItem.episodePlayLabel(): String {
    val resume = watchState.positionMs > 0 && !watchState.watched
    val code = if (seasonNumber != null && episodeNumber != null) " S$seasonNumber E$episodeNumber" else ""
    return (if (resume) "Resume" else "Play") + code
}
