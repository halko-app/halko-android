// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

import tv.halko.app.data.smart.SmartList
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import tv.halko.app.provider.iptv.IptvUserAgents

/** Live TV and guide preferences. */
data class LiveSettings(
    /** EPG grid (true) or channel list with now/next (false). */
    val guideGrid: Boolean = true,
    val showChannelNumbers: Boolean = true,
    /** By default Up / Channel+ goes to the next channel in the list; inverted goes back. */
    val invertChannelSwitching: Boolean = false,
    /** Hours added to every guide time, for providers whose EPG is in the wrong zone. */
    val epgShiftHours: Int = 0,
    /** How far back the guide shows (useful with catch-up). */
    val guidePastHours: Int = 2,
    val playlistUpdateHours: Int = 12,
    /** Playlists and the guide update once Halko has been open a minute, however recently they last did. Not on a phone away from Wi-Fi. */
    val updateOnStart: Boolean = true,
    /** Live buffer, 0 = player default … 4 = very large (for unstable providers). */
    val bufferLevel: Int = 0,
    /** Retry a dropped stream (3 attempts with back-off) before showing an error. */
    val autoReconnect: Boolean = true,
    /** Restart streams that stall without an error (stuck buffering or a frozen picture). */
    val autoRestartStalled: Boolean = true,
    /** Prefer software decoders: slower, but copes with streams some TV chips mis-decode. */
    val preferSoftwareDecoder: Boolean = false,
    /** 0 = fit, 1 = zoom (crop), 2 = stretch. */
    val aspectMode: Int = 0,
    /** Seconds before the OK overlay closes by itself when nothing is pressed; 0 = it stays open. */
    val overlayTimeoutSec: Int = 10,
    /** Sent with playlist, guide and stream requests unless a playlist sets its own. */
    val userAgent: String = IptvUserAgents.DEFAULT,
    /** Choosing Live TV goes straight back to the last channel watched (Back shows the guide). */
    val resumeLastChannel: Boolean = true,
    /** The guide's and browser's categories include Recent and All channels (off: just your groups). */
    val showAllAndRecentGroups: Boolean = false,
    /** Playlists, the guide and MDBList sync stay up to date while Halko is closed. */
    val backgroundUpdates: Boolean = true,
)

/** Player preferences. */
data class PlayerSettings(
    /** Intros and recaps: a Skip button, jumped past without asking, or left alone. */
    val introSkip: IntroSkip = IntroSkip.ASK,
    /** Count down and play the next episode at the credits. */
    val autoPlayNext: Boolean = true,
    /** "Still watching?": after this many episodes start by themselves in a row, the next waits for the viewer; 0 never. */
    val stillWatchingAfter: Int = 0,
    /** Cinema mode: how many trailers run before a film; 0 is off. */
    val cinemaTrailers: Int = 0,
    /** Switch the TV's refresh rate to the video's frame rate (24p, 25p, 50p…) to avoid judder. */
    val matchFrameRate: Boolean = true,
    /** Subtitle look (indices into SubtitleStyles' option lists). */
    val subtitleSize: Int = 1,
    val subtitleColour: Int = 0,
    val subtitleBackground: Int = 0,
    val subtitleEdge: Int = 0,
    /** Use colours, positions and fonts from styled subtitle files (SSA/ASS, styled WebVTT) instead of the above. */
    val subtitleFileStyles: Boolean = false,
    /** Draw ASS / SSA subtitles as authored (fonts, positions, signs, karaoke); off shows their text in the style above. */
    val subtitleAssAsAuthored: Boolean = true,
    /** Draw subtitles the way the server's profile has them (Silo's subtitle appearance) when it has one. */
    val subtitleFromServer: Boolean = true,
    /** Turn subtitles on and off the way the server's profile asks. */
    val subtitleChoiceFromServer: Boolean = true,
    /** Send Dolby and DTS audio to the TV or receiver as-is, or decode it here. */
    val audioPassthrough: tv.halko.app.player.AudioPassthrough = tv.halko.app.player.AudioPassthrough.AUTO,
    /** Play films and shows in another video app (VLC, MX Player…) instead of Halko's player. */
    val externalMedia: Boolean = false,
    /** Play live TV channels in another video app. */
    val externalLive: Boolean = false,
    /** The picture height wanted in lines (2160, 1080, 720, 480); 0 is Auto. */
    val quality: Int = 0,
    /** Off keeps 4K out of the choices: a 4K file is converted down to 1080p. */
    val allow4k: Boolean = true,
    /** Play files as they are when the device can. */
    val directPlay: Boolean = true,
    /** Have the server convert a file this device can't play as it is. */
    val transcodeFallback: Boolean = true,
    /** The most the video may use, in kilobits per second; 0 is no limit. */
    val maxBitrateKbps: Int = 0,
    /** What happens when playback keeps stopping to buffer: lower the quality, ask first, or never. */
    val whenBuffering: WhenBuffering = WhenBuffering.AUTOMATICALLY,
) {
    companion object {
        const val MAX_TRAILERS = 3
    }
}

class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    val player: Flow<PlayerSettings> = dataStore.data.map(::readPlayer)

    /** Whether the viewer has been told their libraries are a lot for this device. */
    val largeLibrariesTold: Flow<Boolean> = dataStore.data.map { it[LARGE_TOLD] ?: false }.distinctUntilChanged()

    suspend fun setLargeLibrariesTold(told: Boolean) {
        dataStore.edit { it[LARGE_TOLD] = told }
    }

    private fun readPlayer(p: Preferences): PlayerSettings {
        val d = PlayerSettings()
        return PlayerSettings(
            introSkip = IntroSkip.read(p[INTRO_SKIP], p[AUTO_SKIP]),
            autoPlayNext = p[AUTO_NEXT] ?: d.autoPlayNext,
            stillWatchingAfter = p[STILL_WATCHING] ?: d.stillWatchingAfter,
            cinemaTrailers = p[CINEMA_TRAILERS] ?: d.cinemaTrailers,
            matchFrameRate = p[MATCH_FPS] ?: d.matchFrameRate,
            subtitleSize = p[SUB_SIZE] ?: d.subtitleSize,
            subtitleColour = p[SUB_COLOUR] ?: d.subtitleColour,
            subtitleBackground = p[SUB_BACKGROUND] ?: d.subtitleBackground,
            subtitleEdge = p[SUB_EDGE] ?: d.subtitleEdge,
            subtitleFileStyles = p[SUB_FILE_STYLES] ?: d.subtitleFileStyles,
            subtitleAssAsAuthored = p[SUB_ASS_AS_AUTHORED] ?: d.subtitleAssAsAuthored,
            subtitleFromServer = p[SUB_FROM_SERVER] ?: d.subtitleFromServer,
            subtitleChoiceFromServer = p[SUB_CHOICE_FROM_SERVER] ?: d.subtitleChoiceFromServer,
            audioPassthrough = p[PASSTHROUGH]?.let { n -> tv.halko.app.player.AudioPassthrough.entries.firstOrNull { it.name == n } }
                ?: d.audioPassthrough,
            externalMedia = p[EXTERNAL_MEDIA] ?: d.externalMedia,
            externalLive = p[EXTERNAL_LIVE] ?: d.externalLive,
            quality = p[QUALITY] ?: d.quality,
            allow4k = p[ALLOW_4K] ?: d.allow4k,
            directPlay = p[DIRECT_PLAY] ?: d.directPlay,
            transcodeFallback = p[TRANSCODE_FALLBACK] ?: d.transcodeFallback,
            maxBitrateKbps = p[MAX_BITRATE] ?: d.maxBitrateKbps,
            whenBuffering = p[WHEN_BUFFERING]?.let { v -> WhenBuffering.entries.firstOrNull { it.name == v } } ?: d.whenBuffering,
        )
    }

    suspend fun updatePlayer(change: (PlayerSettings) -> PlayerSettings) {
        dataStore.edit { p ->
            val next = change(readPlayer(p))
            p[SUB_SIZE] = next.subtitleSize
            p[SUB_COLOUR] = next.subtitleColour
            p[SUB_BACKGROUND] = next.subtitleBackground
            p[SUB_EDGE] = next.subtitleEdge
            p[SUB_FILE_STYLES] = next.subtitleFileStyles
            p[SUB_ASS_AS_AUTHORED] = next.subtitleAssAsAuthored
            p[SUB_FROM_SERVER] = next.subtitleFromServer
            p[SUB_CHOICE_FROM_SERVER] = next.subtitleChoiceFromServer
            p[INTRO_SKIP] = next.introSkip.name
            p.remove(AUTO_SKIP)
            p[AUTO_NEXT] = next.autoPlayNext
            p[STILL_WATCHING] = next.stillWatchingAfter
            p[CINEMA_TRAILERS] = next.cinemaTrailers
            p[MATCH_FPS] = next.matchFrameRate
            p[PASSTHROUGH] = next.audioPassthrough.name
            p[EXTERNAL_MEDIA] = next.externalMedia
            p[EXTERNAL_LIVE] = next.externalLive
            p[QUALITY] = next.quality
            p[ALLOW_4K] = next.allow4k
            p[DIRECT_PLAY] = next.directPlay
            p[TRANSCODE_FALLBACK] = next.transcodeFallback
            p[MAX_BITRATE] = next.maxBitrateKbps
            p[WHEN_BUFFERING] = next.whenBuffering.name
        }
    }

    val live: Flow<LiveSettings> = dataStore.data.map { p ->
        val d = LiveSettings()
        LiveSettings(
            guideGrid = p[GUIDE_GRID] ?: d.guideGrid,
            showChannelNumbers = p[SHOW_NUMBERS] ?: d.showChannelNumbers,
            invertChannelSwitching = p[INVERT_ZAP] ?: d.invertChannelSwitching,
            epgShiftHours = p[EPG_SHIFT] ?: d.epgShiftHours,
            guidePastHours = p[PAST_HOURS] ?: d.guidePastHours,
            playlistUpdateHours = p[UPDATE_HOURS] ?: d.playlistUpdateHours,
            updateOnStart = p[UPDATE_ON_START] ?: d.updateOnStart,
            bufferLevel = p[BUFFER] ?: d.bufferLevel,
            autoReconnect = p[RECONNECT] ?: d.autoReconnect,
            autoRestartStalled = p[RESTART_STALLED] ?: d.autoRestartStalled,
            preferSoftwareDecoder = p[SOFTWARE] ?: d.preferSoftwareDecoder,
            aspectMode = p[ASPECT] ?: d.aspectMode,
            overlayTimeoutSec = p[OVERLAY_TIMEOUT] ?: d.overlayTimeoutSec,
            userAgent = IptvUserAgents.fromSettings(p[USER_AGENT], p[USER_AGENT_BEFORE]),
            resumeLastChannel = p[RESUME_LAST] ?: d.resumeLastChannel,
            showAllAndRecentGroups = p[ALL_RECENT_GROUPS] ?: d.showAllAndRecentGroups,
            backgroundUpdates = p[BACKGROUND] ?: d.backgroundUpdates,
        )
    }

    suspend fun updateLive(change: (LiveSettings) -> LiveSettings) {
        dataStore.edit { p ->
            val current = LiveSettings(
                guideGrid = p[GUIDE_GRID] ?: true,
                showChannelNumbers = p[SHOW_NUMBERS] ?: true,
                invertChannelSwitching = p[INVERT_ZAP] ?: false,
                epgShiftHours = p[EPG_SHIFT] ?: 0,
                guidePastHours = p[PAST_HOURS] ?: 2,
                playlistUpdateHours = p[UPDATE_HOURS] ?: 12,
                updateOnStart = p[UPDATE_ON_START] ?: true,
                bufferLevel = p[BUFFER] ?: 0,
                autoReconnect = p[RECONNECT] ?: true,
                autoRestartStalled = p[RESTART_STALLED] ?: true,
                preferSoftwareDecoder = p[SOFTWARE] ?: false,
                aspectMode = p[ASPECT] ?: 0,
                overlayTimeoutSec = p[OVERLAY_TIMEOUT] ?: 10,
                userAgent = IptvUserAgents.fromSettings(p[USER_AGENT], p[USER_AGENT_BEFORE]),
                resumeLastChannel = p[RESUME_LAST] ?: true,
                showAllAndRecentGroups = p[ALL_RECENT_GROUPS] ?: false,
                backgroundUpdates = p[BACKGROUND] ?: true,
            )
            val next = change(current)
            p[GUIDE_GRID] = next.guideGrid
            p[SHOW_NUMBERS] = next.showChannelNumbers
            p[INVERT_ZAP] = next.invertChannelSwitching
            p[EPG_SHIFT] = next.epgShiftHours
            p[PAST_HOURS] = next.guidePastHours
            p[UPDATE_HOURS] = next.playlistUpdateHours
            p[UPDATE_ON_START] = next.updateOnStart
            p[BUFFER] = next.bufferLevel
            p[RECONNECT] = next.autoReconnect
            p[RESTART_STALLED] = next.autoRestartStalled
            p[SOFTWARE] = next.preferSoftwareDecoder
            p[ASPECT] = next.aspectMode
            p[OVERLAY_TIMEOUT] = next.overlayTimeoutSec
            // The default isn't stored, so it can change; a choice is.
            val userAgent = next.userAgent.trim()
            if (userAgent == IptvUserAgents.DEFAULT) p.remove(USER_AGENT) else p[USER_AGENT] = userAgent
            p.remove(USER_AGENT_BEFORE)
            p[RESUME_LAST] = next.resumeLastChannel
            p[ALL_RECENT_GROUPS] = next.showAllAndRecentGroups
            p[BACKGROUND] = next.backgroundUpdates
        }
    }

    /** The phone's bottom bar, as arranged on this device. */
    val phoneBar: Flow<PhoneBar> = dataStore.data.map { PhoneBar.decode(it[PHONE_BAR]) }

    /** [usual] is the bar's usual order; null from [change] goes back to it. */
    suspend fun updatePhoneBar(usual: List<String>, change: (PhoneBar) -> PhoneBar?) {
        dataStore.edit { p ->
            val next = change(PhoneBar.decode(p[PHONE_BAR]))
            if (next == null) p.remove(PHONE_BAR) else p[PHONE_BAR] = next.encode(usual)
        }
    }

    val homeLayout: Flow<HomeLayout> = dataStore.data.map(::readHomeLayout)

    suspend fun updateHomeLayout(change: (HomeLayout) -> HomeLayout) {
        dataStore.edit { p ->
            val next = change(readHomeLayout(p))
            p[HOME_FEATURED] = next.featured
            p[HOME_FEATURED_COUNT] = next.featuredCount
            p[HOME_CONTINUE_RESUMES] = next.continueResumes
            p[HOME_CONTINUE_DAYS] = next.continueWithinDays
            p[HOME_ROWS] = HomeLayout.encode(next.keepingAbsentLists(HomeLayout.decode(p[HOME_ROWS])))
        }
    }

    /** The default order again; what is shown and hidden stays. */
    suspend fun resetHomeOrder() {
        dataStore.edit { p ->
            val next = readHomeLayout(p).inDefaultOrder(
                SmartList.decode(p[SMART_LISTS]).map { it.id },
                tv.halko.app.data.lists.OnlineList.decode(p[ONLINE_LISTS]).map { it.id },
            )
            // Written as it is: a list switched off loses its old place, and takes the default one when switched on again.
            p[HOME_ROWS] = HomeLayout.encode(next.rows)
        }
    }

    private fun readHomeLayout(p: androidx.datastore.preferences.core.Preferences): HomeLayout =
        HomeLayout(
            featured = p[HOME_FEATURED] ?: true,
            featuredCount = p[HOME_FEATURED_COUNT] ?: tv.halko.app.data.FeaturedPicks.DEFAULT_COUNT,
            rows = HomeLayout.decode(p[HOME_ROWS]),
            continueResumes = p[HOME_CONTINUE_RESUMES] ?: false,
            continueWithinDays = p[HOME_CONTINUE_DAYS] ?: 0)
            .withLists(SmartList.decode(p[SMART_LISTS]).map { it.id }, tv.halko.app.data.lists.OnlineList.decode(p[ONLINE_LISTS]).map { it.id })

    /** The viewer's own Home rows made from rules. */
    val smartLists: Flow<List<SmartList>> = dataStore.data.map { SmartList.decode(it[SMART_LISTS]) }.distinctUntilChanged()

    suspend fun updateSmartLists(change: (List<SmartList>) -> List<SmartList>) {
        dataStore.edit { p -> p[SMART_LISTS] = SmartList.encode(change(SmartList.decode(p[SMART_LISTS]))) }
    }

    /** The online lists switched on. */
    val onlineLists: Flow<List<tv.halko.app.data.lists.OnlineList>> =
        dataStore.data.map { tv.halko.app.data.lists.OnlineList.decode(it[ONLINE_LISTS]) }.distinctUntilChanged()

    suspend fun updateOnlineLists(change: (List<tv.halko.app.data.lists.OnlineList>) -> List<tv.halko.app.data.lists.OnlineList>) {
        dataStore.edit { p ->
            val next = change(tv.halko.app.data.lists.OnlineList.decode(p[ONLINE_LISTS]))
            p[ONLINE_LISTS] = tv.halko.app.data.lists.OnlineList.encode(next)
            // The rows are saved with their places, so switching a list off and on again keeps its spot on Home.
            p[HOME_ROWS] = HomeLayout.encode(
                HomeLayout.savedAfterListsChange(HomeLayout.decode(p[HOME_ROWS]), SmartList.decode(p[SMART_LISTS]).map { it.id }, next.map { it.id }),
            )
        }
    }

    val posterOverlays: Flow<PosterOverlays> = dataStore.data.map(::readOverlays)

    suspend fun updatePosterOverlays(change: (PosterOverlays) -> PosterOverlays) {
        dataStore.edit { p ->
            val next = change(readOverlays(p))
            p[POSTER_SCORE] = next.score.name
            p[POSTER_RESOLUTION] = next.resolution
            p[POSTER_EDITION] = next.edition
            p[POSTER_SHOW_STATUS] = next.showStatus
            p[POSTER_UNWATCHED] = next.unwatched
            p[POSTER_CONTENT_RATING] = next.contentRating
            p[POSTER_HDR] = next.hdr
            p[POSTER_AUDIO] = next.audio
            p[POSTER_AUDIO_ALL] = next.audioAll
            p[POSTER_SUBTITLES] = next.subtitles
            p[POSTER_VERSIONS] = next.versions
            p[POSTER_SERVER_BADGE] = next.server.name
            p[POSTER_SPOTS] = PosterBadge.encode(next.spots)
            p[POSTER_BADGE_SIZE] = next.badgeSize.name
            p[POSTER_BADGE_STYLE] = next.badgeStyle.name
            p[POSTER_BADGE_SHAPE] = next.badgeShape.name
            p[POSTER_BADGE_WEIGHT] = next.badgeWeight.name
            p[POSTER_BADGE_CAPS] = next.badgeCaps.name
            p[POSTER_LOGOS] = next.logos
            p[POSTER_RESOLUTION_ALL] = next.resolutionAll
            p[POSTER_SCORE_LOGO] = next.scoreLogo
            p[TITLE_SCORES] = PosterOverlays.encodeScores(next.titleScores)
            p[TITLE_SCORE_ORDER] = PosterOverlays.encodeOrder(next.scoreOrder)
            p[SERVICE_LOGOS] = next.serviceLogos
            p[SCORE_CHIP_LOGOS] = next.scoreChipLogos
            p[HIDE_SPOILERS] = next.hideSpoilers
            p[POSTER_SERVER_ALL] = next.serverAll
            p[POSTER_WATCHED] = next.watched
            p[POSTER_PROGRESS] = next.progress
            p[POSTER_TITLE_COLOURS] = next.titleColours
            p[POSTER_PER_ROW] = next.postersPerRow
            p[INTERFACE_SCALE] = next.interfaceScale
            p[THEME_ID] = next.themeId
            p[FOCUS_BACKDROP] = next.focusBackdrop
            p[THEME_MUSIC] = next.themeMusic
            p[LIBRARY_SECTION] = next.defaultLibrarySection.name
        }
    }

    private fun readOverlays(p: Preferences): PosterOverlays {
        val d = PosterOverlays()
        return PosterOverlays(
            score = p[POSTER_SCORE]?.let { name -> ScoreBadge.entries.firstOrNull { it.name == name } }
                ?: ScoreBadge.fromEarlier(p[EARLIER_SCORE]) ?: d.score,
            resolution = p[POSTER_RESOLUTION] ?: d.resolution,
            edition = p[POSTER_EDITION] ?: d.edition,
            showStatus = p[POSTER_SHOW_STATUS] ?: d.showStatus,
            unwatched = p[POSTER_UNWATCHED] ?: d.unwatched,
            contentRating = p[POSTER_CONTENT_RATING] ?: d.contentRating,
            hdr = p[POSTER_HDR] ?: d.hdr,
            audio = p[POSTER_AUDIO] ?: d.audio,
            audioAll = p[POSTER_AUDIO_ALL] ?: d.audioAll,
            subtitles = p[POSTER_SUBTITLES] ?: d.subtitles,
            versions = p[POSTER_VERSIONS] ?: d.versions,
            spots = PosterBadge.decode(p[POSTER_SPOTS]),
            badgeSize = p[POSTER_BADGE_SIZE]?.let { n -> BadgeSize.entries.firstOrNull { it.name == n } } ?: d.badgeSize,
            badgeStyle = p[POSTER_BADGE_STYLE]?.let { n -> BadgeStyle.entries.firstOrNull { it.name == n } } ?: d.badgeStyle,
            badgeShape = p[POSTER_BADGE_SHAPE]?.let { n -> BadgeShape.entries.firstOrNull { it.name == n } } ?: d.badgeShape,
            badgeWeight = p[POSTER_BADGE_WEIGHT]?.let { n -> BadgeWeight.entries.firstOrNull { it.name == n } } ?: d.badgeWeight,
            badgeCaps = p[POSTER_BADGE_CAPS]?.let { n -> BadgeCaps.entries.firstOrNull { it.name == n } } ?: d.badgeCaps,
            logos = p[POSTER_LOGOS] ?: d.logos,
            resolutionAll = p[POSTER_RESOLUTION_ALL] ?: d.resolutionAll,
            scoreLogo = p[POSTER_SCORE_LOGO] ?: d.scoreLogo,
            titleScores = PosterOverlays.decodeScores(p[TITLE_SCORES]) ?: d.titleScores,
            scoreOrder = PosterOverlays.decodeOrder(p[TITLE_SCORE_ORDER])?.takeIf { it.isNotEmpty() } ?: d.scoreOrder,
            serviceLogos = p[SERVICE_LOGOS] ?: d.serviceLogos,
            scoreChipLogos = p[SCORE_CHIP_LOGOS] ?: d.scoreChipLogos,
            hideSpoilers = p[HIDE_SPOILERS] ?: d.hideSpoilers,
            serverAll = p[POSTER_SERVER_ALL] ?: d.serverAll,
            server = p[POSTER_SERVER_BADGE]?.let { n -> ServerBadge.entries.firstOrNull { it.name == n } } ?: d.server,
            watched = p[POSTER_WATCHED] ?: d.watched,
            progress = p[POSTER_PROGRESS] ?: d.progress,
            titleColours = p[POSTER_TITLE_COLOURS] ?: d.titleColours,
            defaultLibrarySection = p[LIBRARY_SECTION]?.let { n -> LibrarySection.entries.firstOrNull { it.name == n } } ?: d.defaultLibrarySection,
            postersPerRow = (p[POSTER_PER_ROW] ?: PosterOverlays.perRowFromEarlier(p[EARLIER_PER_ROW]))
                ?.takeIf { it in PosterOverlays.PER_ROW_CHOICES } ?: d.postersPerRow,
            themeId = tv.halko.app.ui.theme.HalkoPalettes.byId(p[THEME_ID]).id,
            interfaceScale = p[INTERFACE_SCALE]?.takeIf { s -> PosterOverlays.SCALE_CHOICES.any { it.first == s } } ?: d.interfaceScale,
            focusBackdrop = p[FOCUS_BACKDROP] ?: d.focusBackdrop,
            themeMusic = p[THEME_MUSIC] ?: d.themeMusic,
        )
    }

    private companion object {
        val HOME_FEATURED = booleanPreferencesKey("home_featured")
        val LARGE_TOLD = booleanPreferencesKey("large_libraries_told")
        val HOME_FEATURED_COUNT = androidx.datastore.preferences.core.intPreferencesKey("home_featured_count")
        val HOME_CONTINUE_RESUMES = booleanPreferencesKey("home_continue_resumes")
        val HOME_CONTINUE_DAYS = androidx.datastore.preferences.core.intPreferencesKey("home_continue_within_days")
        val SMART_LISTS = SMART_LISTS_KEY
        val ONLINE_LISTS = androidx.datastore.preferences.core.stringPreferencesKey("online_lists")
        val HOME_ROWS = HOME_ROWS_KEY
        val PHONE_BAR = androidx.datastore.preferences.core.stringPreferencesKey("phone_bar")
        val POSTER_SCORE = androidx.datastore.preferences.core.stringPreferencesKey("poster_score_shown")
        val EARLIER_SCORE = androidx.datastore.preferences.core.stringPreferencesKey("poster_score")
        val TITLE_SCORES = androidx.datastore.preferences.core.stringPreferencesKey("title_page_scores")
        val TITLE_SCORE_ORDER = androidx.datastore.preferences.core.stringPreferencesKey("title_page_score_order")
        val SERVICE_LOGOS = booleanPreferencesKey("service_logos")
        val SCORE_CHIP_LOGOS = booleanPreferencesKey("score_chip_logos")
        val HIDE_SPOILERS = booleanPreferencesKey("hide_spoilers")
        val POSTER_RESOLUTION = booleanPreferencesKey("poster_resolution")
        val POSTER_EDITION = booleanPreferencesKey("poster_edition")
        val POSTER_SHOW_STATUS = booleanPreferencesKey("poster_show_status")
        val POSTER_UNWATCHED = booleanPreferencesKey("poster_unwatched")
        /** Renamed when the rating moved under the poster, so badges switched on before start off again. */
        val POSTER_CONTENT_RATING = booleanPreferencesKey("poster_rating_badge")
        val POSTER_HDR = booleanPreferencesKey("poster_hdr")
        /** "poster_audio" was off by default; the special-formats badge starts on for everyone. */
        val POSTER_AUDIO = booleanPreferencesKey("poster_audio_special")
        val POSTER_AUDIO_ALL = booleanPreferencesKey("poster_audio_all")
        val POSTER_SUBTITLES = booleanPreferencesKey("poster_subtitles")
        val POSTER_VERSIONS = booleanPreferencesKey("poster_versions")
        /** Replaces the old on/off "poster_server", so the badge starts off for everyone. */
        val POSTER_BADGE_STYLE = androidx.datastore.preferences.core.stringPreferencesKey("poster_badge_style")
        val POSTER_BADGE_SHAPE = androidx.datastore.preferences.core.stringPreferencesKey("poster_badge_shape")
        val POSTER_BADGE_WEIGHT = androidx.datastore.preferences.core.stringPreferencesKey("poster_badge_weight")
        val POSTER_BADGE_CAPS = androidx.datastore.preferences.core.stringPreferencesKey("poster_badge_caps")
        val POSTER_BADGE_SIZE = androidx.datastore.preferences.core.stringPreferencesKey("poster_badge_size")
        val POSTER_LOGOS = booleanPreferencesKey("poster_logos")
        val POSTER_RESOLUTION_ALL = booleanPreferencesKey("poster_resolution_all")
        /** Renamed so logos switched on before it became opt-in start off again. */
        val POSTER_SCORE_LOGO = booleanPreferencesKey("poster_score_mark")
        val POSTER_SERVER_ALL = booleanPreferencesKey("poster_server_all")
        val POSTER_SPOTS = androidx.datastore.preferences.core.stringPreferencesKey("poster_badge_spots")
        val POSTER_SERVER_BADGE = androidx.datastore.preferences.core.stringPreferencesKey("poster_server_badge")
        val POSTER_WATCHED = booleanPreferencesKey("poster_watched")
        val POSTER_PROGRESS = booleanPreferencesKey("poster_progress")
        val POSTER_TITLE_COLOURS = booleanPreferencesKey("poster_title_colours")
        val POSTER_PER_ROW = intPreferencesKey("posters_across")
        val EARLIER_PER_ROW = intPreferencesKey("poster_per_row")
        val INTERFACE_SCALE = intPreferencesKey("interface_scale")
        val THEME_ID = androidx.datastore.preferences.core.stringPreferencesKey("appearance_theme")
        val FOCUS_BACKDROP = booleanPreferencesKey("focus_backdrop")
        val THEME_MUSIC = booleanPreferencesKey("theme_music")
        val LIBRARY_SECTION = androidx.datastore.preferences.core.stringPreferencesKey("library_default_section")
        val GUIDE_GRID = booleanPreferencesKey("live_guide_grid")
        val SHOW_NUMBERS = booleanPreferencesKey("live_show_numbers")
        val INVERT_ZAP = booleanPreferencesKey("live_invert_zap")
        val EPG_SHIFT = intPreferencesKey("live_epg_shift_hours")
        val PAST_HOURS = intPreferencesKey("live_guide_past_hours")
        val UPDATE_HOURS = intPreferencesKey("live_update_hours")
        val UPDATE_ON_START = booleanPreferencesKey("live_update_on_start")
        val BUFFER = intPreferencesKey("live_buffer_level")
        val OVERLAY_TIMEOUT = intPreferencesKey("live_overlay_timeout_s")
        val RECONNECT = booleanPreferencesKey("live_auto_reconnect")
        val RESTART_STALLED = booleanPreferencesKey("live_auto_restart_stalled")
        val SOFTWARE = booleanPreferencesKey("live_prefer_software_decoder")
        val ASPECT = intPreferencesKey("live_aspect_mode")
        val USER_AGENT = androidx.datastore.preferences.core.stringPreferencesKey("live_user_agent_chosen")
        /** Where [USER_AGENT] was kept when Halko's own was the default, which was stored along with any other change. */
        val USER_AGENT_BEFORE = androidx.datastore.preferences.core.stringPreferencesKey("live_user_agent")
        val RESUME_LAST = booleanPreferencesKey("live_resume_last_channel")
        val ALL_RECENT_GROUPS = booleanPreferencesKey("live_groups_all_recent")
        val BACKGROUND = booleanPreferencesKey("background_updates")
        /** Before Never was a choice: on for Automatically. Read once, then replaced by [INTRO_SKIP]. */
        val AUTO_SKIP = booleanPreferencesKey("player_auto_skip_intro")
        val INTRO_SKIP = androidx.datastore.preferences.core.stringPreferencesKey("player_intro_skip")
        val AUTO_NEXT = booleanPreferencesKey("player_auto_play_next")
        val STILL_WATCHING = androidx.datastore.preferences.core.intPreferencesKey("player_still_watching_after")
        val MATCH_FPS = booleanPreferencesKey("player_match_frame_rate")
        val SUB_SIZE = intPreferencesKey("player_subtitle_size")
        val SUB_COLOUR = intPreferencesKey("player_subtitle_colour")
        val SUB_BACKGROUND = intPreferencesKey("player_subtitle_background")
        val SUB_EDGE = intPreferencesKey("player_subtitle_edge")
        val SUB_FILE_STYLES = booleanPreferencesKey("player_subtitle_file_styles")
        val SUB_ASS_AS_AUTHORED = booleanPreferencesKey("player_subtitle_ass_as_authored")
        val CINEMA_TRAILERS = androidx.datastore.preferences.core.intPreferencesKey("player_cinema_trailers")
        val SUB_FROM_SERVER = booleanPreferencesKey("player_subtitle_from_server")
        val SUB_CHOICE_FROM_SERVER = booleanPreferencesKey("player_subtitle_choice_from_server")
        val PASSTHROUGH = androidx.datastore.preferences.core.stringPreferencesKey("player_audio_passthrough")
        val EXTERNAL_MEDIA = androidx.datastore.preferences.core.booleanPreferencesKey("player_external_media")
        val EXTERNAL_LIVE = androidx.datastore.preferences.core.booleanPreferencesKey("player_external_live")
        val QUALITY = androidx.datastore.preferences.core.intPreferencesKey("player_quality")
        val ALLOW_4K = booleanPreferencesKey("player_allow_4k")
        val DIRECT_PLAY = booleanPreferencesKey("player_direct_play")
        val TRANSCODE_FALLBACK = booleanPreferencesKey("player_transcode_fallback")
        val MAX_BITRATE = androidx.datastore.preferences.core.intPreferencesKey("player_max_bitrate")
        val WHEN_BUFFERING = androidx.datastore.preferences.core.stringPreferencesKey("player_when_buffering")
    }
}

/** Settings › Playback › Quality › "When it keeps buffering". */
enum class WhenBuffering(val label: String) {
    AUTOMATICALLY("Lower the quality"),
    ASK_FIRST("Ask first"),
    NEVER("Keep the quality"),
}
