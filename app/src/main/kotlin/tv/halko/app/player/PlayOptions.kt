// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaVersion

/**
 * Choices made on a title page before pressing Play. Indexes refer to [MediaVersion] lists from the title's details,
 * which list files, audio and subtitles in the server's (and the file's) order.
 */
data class PlayOptions(
    val version: Int? = null,
    /** Index into the chosen version's audio list, and its language as a fallback when indexes don't line up. */
    val audio: Int? = null,
    val audioLanguage: String? = null,
    /** Index into the chosen version's subtitle list; null with [subtitlesOff] false means "the usual". */
    val subtitle: Int? = null,
    val subtitleLanguage: String? = null,
    val subtitlesOff: Boolean = false,
    /** Cap for a server transcode; null plays the original quality. */
    val maxBitrateKbps: Int? = null,
) {
    val isDefault: Boolean get() = this == PlayOptions()

    companion object {
        /** Quality choices offered before and during playback. Default is the standing choice in Settings › Playback › Quality. */
        val QUALITIES: List<Pair<Int?, String>> = listOf(
            null to "Default",
            20_000 to "20 Mbps · 1080p",
            12_000 to "12 Mbps · 1080p",
            8_000 to "8 Mbps · 1080p",
            4_000 to "4 Mbps · 720p",
            2_000 to "2 Mbps · 480p",
        )

        fun qualityLabel(kbps: Int?): String = QUALITIES.firstOrNull { it.first == kbps }?.second ?: kbps?.let { "${it / 1000} Mbps" } ?: "Default"

        /** Language codes from servers ("eng", "en", "English") to the BCP 47 tag Media3 matches on. */
        fun languageTag(language: String?): String? {
            val raw = language?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (raw.length in 2..3 && raw.all { it.isLetter() }) return raw.lowercase()
            return Locale.getAvailableLocales().firstOrNull { it.displayLanguage.equals(raw, ignoreCase = true) }?.language ?: raw
        }
    }
}

/** Per-title choices for this run of the app, shared by the title page and the player. */
object PlayOptionsStore {
    private val options = ConcurrentHashMap<MediaRef, PlayOptions>()
    private val startOver = ConcurrentHashMap.newKeySet<MediaRef>()

    operator fun get(ref: MediaRef): PlayOptions = options[ref] ?: PlayOptions()

    operator fun set(ref: MediaRef, value: PlayOptions) {
        if (value.isDefault) options.remove(ref) else options[ref] = value
    }

    /** The next playback of [ref] starts from the beginning instead of resuming. */
    fun playFromStart(ref: MediaRef) {
        startOver += ref
    }

    fun takeStartOver(ref: MediaRef): Boolean = startOver.remove(ref)

    fun isStartOver(ref: MediaRef): Boolean = ref in startOver
}

/**
 * Other servers' copies to try, in order, when [ref] can't be played (server priority). Set by the title page
 * before it starts the player; the player takes them once.
 */
object PlayFallbacks {
    private val fallbacks = ConcurrentHashMap<MediaRef, List<MediaRef>>()

    operator fun set(ref: MediaRef, value: List<MediaRef>) {
        if (value.isEmpty()) fallbacks.remove(ref) else fallbacks[ref] = value
    }

    fun take(ref: MediaRef): List<MediaRef> = fallbacks.remove(ref).orEmpty()

    private val startAt = ConcurrentHashMap<MediaRef, Long>()
    private val notices = ConcurrentHashMap<MediaRef, String>()

    private val resumes = ConcurrentHashMap<MediaRef, Long>()

    /** Playing [ref] resumes at [positionMs] (null: a fresh play), as the title page knew it. */
    fun resumeAt(ref: MediaRef, positionMs: Long?) {
        if (positionMs != null && positionMs > 0) resumes[ref] = positionMs else resumes.remove(ref)
    }

    fun takeResume(ref: MediaRef): Long? = resumes.remove(ref)

    /**
     * The next playback of [ref] starts at [positionMs] (where the failed copy was; null when that's unknown, so
     * the server resumes from its own progress) and shows [notice]. [resuming]: it carries on a resume, so a further
     * failure asks too.
     */
    fun handOver(ref: MediaRef, positionMs: Long?, notice: String?, resuming: Boolean = false) {
        if (positionMs != null) startAt[ref] = positionMs else startAt.remove(ref)
        resumeAt(ref, positionMs.takeIf { resuming })
        if (notice != null) notices[ref] = notice else notices.remove(ref)
    }

    fun takeStartAt(ref: MediaRef): Long? = startAt.remove(ref)

    fun takeNotice(ref: MediaRef): String? = notices.remove(ref)
}
