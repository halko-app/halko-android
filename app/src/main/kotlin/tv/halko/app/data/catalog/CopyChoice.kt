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
    /**
     * Best first: resolution, then HDR, then audio, then server priority. Without [allow4k], 4K copies go last. A copy
     * far shorter than the others (a sample, a trailer or a cut filed as the film) goes after every full-length one.
     */
    fun rank(copies: List<MediaItem>, priority: List<SourceId>, allow4k: Boolean = true): List<MediaItem> {
        val rankOf = priority.withIndex().associate { (i, id) -> id to i }
        val longest = copies.maxOfOrNull { length(it) ?: 0L } ?: 0L
        return copies.sortedWith(
            compareBy<MediaItem> { farShorter(it, longest) }
                .thenByDescending { resolutionScore(it.resolution, allow4k) }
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
        val longest = copies.maxOfOrNull { length(it) ?: 0L } ?: 0L
        // A sample's progress says nothing about the film: it never decides which copy plays.
        val resume = copies.filter { inProgress(it) && !farShorter(it, longest) }
            .sortedWith(compareByDescending<MediaItem> { it.watchState.lastWatchedAtEpochMs ?: 0L }.thenBy { rankOf[it.ref.source] ?: Int.MAX_VALUE })
            .firstOrNull() ?: return ranked
        return listOf(resume) + (ranked - resume)
    }

    /**
     * The refs to try for Play on a title page opened at [opened]: the chosen copy, then the fallbacks. The opened copy
     * stands in for its catalogue entry (its progress is fresher); [keepOpened] (choices made on the page, which belong
     * to that copy's files) keeps it first. So does a resume: the page shows that copy ticked, with "Resume from" the
     * position of [resumePosition], so Resume plays the ticked copy from there, even when the progress was made on
     * another server, and Start over ([fromStart]) plays it from the beginning. With no progress anywhere, the best
     * version plays.
     */
    fun refsFor(
        opened: MediaItem,
        copies: List<MediaItem>,
        priority: List<SourceId>,
        fromStart: Boolean,
        keepOpened: Boolean,
        allow4k: Boolean = true,
    ): List<tv.halko.app.core.model.MediaRef> {
        val all = withOpened(opened, copies)
        if (all.size == 1) return listOf(opened.ref)
        val order = forPlay(all, priority, fromStart, allow4k).map { it.ref }
        val shownResume = resumePosition(opened, copies, priority) != null
        return if (keepOpened || shownResume) listOf(opened.ref) + (order - opened.ref) else order
    }

    /**
     * Where Play on a title page opened at [opened] resumes: the opened copy's own progress, else the newest progress
     * on another server's copy; null for a play from the start. A copy far shorter than the others (a sample or a
     * trailer) neither takes another server's progress nor gives its own to the full-length copies.
     */
    fun resumePosition(opened: MediaItem, copies: List<MediaItem>, priority: List<SourceId>): Long? {
        if (inProgress(opened)) return opened.watchState.positionMs
        val all = withOpened(opened, copies)
        val longest = all.maxOfOrNull { length(it) ?: 0L } ?: 0L
        if (farShorter(opened, longest)) return null
        val rankOf = priority.withIndex().associate { (i, id) -> id to i }
        return all.filter { it.ref != opened.ref && inProgress(it) && !farShorter(it, longest) }
            .sortedWith(compareByDescending<MediaItem> { it.watchState.lastWatchedAtEpochMs ?: 0L }.thenBy { rankOf[it.ref.source] ?: Int.MAX_VALUE })
            .firstOrNull()?.watchState?.positionMs
    }

    private fun withOpened(opened: MediaItem, copies: List<MediaItem>) = listOf(opened) + copies.filter { it.ref != opened.ref }

    private fun inProgress(item: MediaItem) = item.watchState.positionMs > 0 && !item.watchState.watched

    /** Under a fifth of the longest copy's length; a copy with no known length counts as full length. */
    internal fun farShorter(item: MediaItem, longest: Long): Boolean {
        val length = length(item) ?: return false
        return length * SHORT_FRACTION < longest
    }

    /** The file's own length where the server gives it (the catalogue keeps only that), else the title's running time. */
    private fun length(item: MediaItem): Long? =
        item.watchState.durationMs?.takeIf { it > 0 } ?: item.runtimeMs?.takeIf { it > 0 }

    private const val SHORT_FRACTION = 5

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
