// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.SourceId

/**
 * Which server's copy of a title to play, and what to try next if it fails: a resume stays on the
 * server holding the progress; a fresh play takes the best version, with ties going to the higher server priority.
 */
object CopyChoice {
    /** Best first: resolution, then HDR, then audio, then server priority. Without [allow4k], 4K copies go last. */
    fun rank(copies: List<MediaItem>, priority: List<SourceId>, allow4k: Boolean = true): List<MediaItem> {
        val rankOf = priority.withIndex().associate { (i, id) -> id to i }
        return copies.sortedWith(
            compareByDescending<MediaItem> { resolutionScore(it.resolution, allow4k) }
                .thenByDescending { hdrScore(it.hdr) }
                .thenByDescending { audioScore(it.audio) }
                .thenBy { rankOf[it.ref.source] ?: Int.MAX_VALUE },
        )
    }

    /** The copies in the order to try them: the one to play first, then the fallbacks. */
    fun forPlay(copies: List<MediaItem>, priority: List<SourceId>, fromStart: Boolean, allow4k: Boolean = true): List<MediaItem> {
        val ranked = rank(copies, priority, allow4k)
        if (fromStart) return ranked
        val rankOf = priority.withIndex().associate { (i, id) -> id to i }
        val resume = copies.filter { it.watchState.positionMs > 0 && !it.watchState.watched }
            .sortedWith(compareByDescending<MediaItem> { it.watchState.lastWatchedAtEpochMs ?: 0L }.thenBy { rankOf[it.ref.source] ?: Int.MAX_VALUE })
            .firstOrNull() ?: return ranked
        return listOf(resume) + (ranked - resume)
    }

    /**
     * The refs to try for Play on a title page opened at [opened]: the chosen copy, then the fallbacks. The opened copy
     * stands in for its catalogue entry (its progress is fresher); [keepOpened] (choices made on the page, which belong
     * to that copy's files) keeps it first. So does the opened copy's own resume point: the page shows that copy chosen,
     * with "Resume from" its own position, so Resume plays it from there rather than from another server's progress.
     * Another server's progress is used only when the opened copy has none.
     */
    fun refsFor(
        opened: MediaItem,
        copies: List<MediaItem>,
        priority: List<SourceId>,
        fromStart: Boolean,
        keepOpened: Boolean,
        allow4k: Boolean = true,
    ): List<tv.halko.app.core.model.MediaRef> {
        val all = listOf(opened) + copies.filter { it.ref != opened.ref }
        if (all.size == 1) return listOf(opened.ref)
        val order = forPlay(all, priority, fromStart, allow4k).map { it.ref }
        val ownResume = !fromStart && opened.watchState.positionMs > 0 && !opened.watchState.watched
        return if (keepOpened || ownResume) listOf(opened.ref) + (order - opened.ref) else order
    }

    internal fun resolutionScore(label: String?, allow4k: Boolean): Int {
        val l = label?.lowercase() ?: return 0
        return when {
            "4k" in l || "2160" in l || "uhd" in l -> if (allow4k) 5 else -1
            "1080" in l || l == "fhd" -> 4
            "720" in l || l == "hd" -> 3
            "576" in l || "480" in l || "sd" in l -> 2
            else -> 1
        }
    }

    internal fun hdrScore(badge: String?): Int = when (badge?.uppercase()) {
        null -> 0
        "DV", "DOLBY VISION" -> 4
        "HDR10+" -> 3
        "HDR10", "HDR" -> 2
        "HLG" -> 1
        else -> 1
    }

    internal fun audioScore(badge: String?): Int {
        val a = badge?.lowercase() ?: return 0
        return when {
            "atmos" in a || "dts:x" in a || "dts-x" in a -> 3
            "truehd" in a || "dts-hd" in a || "flac" in a || "pcm" in a -> 2
            else -> 1
        }
    }
}
