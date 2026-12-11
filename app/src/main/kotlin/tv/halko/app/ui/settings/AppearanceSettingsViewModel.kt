// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tv.halko.app.data.inOrder
import tv.halko.app.data.settings.LibrarySection
import tv.halko.app.data.settings.PhoneBar
import tv.halko.app.data.settings.PosterOverlays
import tv.halko.app.data.settings.ScoreBadge
import tv.halko.app.data.settings.SettingsRepository
import tv.halko.app.ui.common.ReorderEntry
import tv.halko.app.ui.live.SettingRow
import tv.halko.app.ui.live.settingsGroup
import tv.halko.app.ui.navigation.MobileNavPlaces
import tv.halko.app.ui.navigation.TopLevel
import tv.halko.app.ui.navigation.arrangedMobileNav
import tv.halko.app.ui.navigation.hiddenFromBar

/** Settings › Appearance: the home screen and what poster cards show. Each row cycles or toggles on OK / tap. */
class AppearanceSettingsViewModel(
    private val repository: SettingsRepository,
    hasTrendingCharts: suspend () -> Boolean = { true },
) : ViewModel() {
    /** Whether Trending now has any chart to draw on; its row says what it needs when not. */
    private val trendingAvailable: StateFlow<Boolean> =
        kotlinx.coroutines.flow.flow { emit(hasTrendingCharts()) }.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val overlays: StateFlow<PosterOverlays> =
        repository.posterOverlays.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PosterOverlays())

    val homeLayout: StateFlow<tv.halko.app.data.settings.HomeLayout> =
        repository.homeLayout.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), tv.halko.app.data.settings.HomeLayout())

    /** The online lists switched on, to name their rows. */
    val onlineLists: StateFlow<List<tv.halko.app.data.lists.OnlineList>> =
        repository.onlineLists.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun updateHome(change: (tv.halko.app.data.settings.HomeLayout) -> tv.halko.app.data.settings.HomeLayout): Job =
        viewModelScope.launch { repository.updateHomeLayout(change) }

    /**
     * Home screen settings, listed first: the featured title and a link to the row order. [onTv] adds what only the TV
     * has: what OK does on a Continue watching card (the phone card has a play button and opens the page elsewhere).
     */
    fun homeRows(layout: tv.halko.app.data.settings.HomeLayout, onTv: Boolean = false, onOpenRows: () -> Unit): List<SettingRow> = listOfNotNull(
        SettingRow("Featured title on Home", onOff(layout.featured)) { updateHome { it.copy(featured = !it.featured) } },
        SettingRow(
            "Featured titles",
            "${layout.featuredCount}",
            detail = "Trending titles you have come first, then new and recommended ones",
            choices = tv.halko.app.ui.live.settingChoices(tv.halko.app.data.FeaturedPicks.COUNTS, layout.featuredCount, { "$it" }) { n ->
                updateHome { it.copy(featuredCount = n) }
            },
        ) { updateHome { it.copy(featuredCount = tv.halko.app.data.FeaturedPicks.nextCount(it.featuredCount)) } }
            .takeIf { layout.featured },
        SettingRow("Home screen rows", "${layout.shownRows.size} shown · choose and reorder", onClick = onOpenRows),
        SettingRow(
            "OK on Continue watching",
            if (layout.continueResumes) "Resumes" else "Opens the title page",
            detail = if (layout.continueResumes) {
                "Playback starts at once. Hold OK for Details and more."
            } else {
                "Resume is first on the page. The remote's play button resumes from the row."
            },
        ) { updateHome { it.copy(continueResumes = !it.continueResumes) } }
            .takeIf { onTv },
        SettingRow(
            "Leave Continue watching",
            tv.halko.app.data.ContinueAge.label(layout.continueWithinDays),
            detail = "A title not watched for this long leaves the row, and comes back when you watch it again. Its progress is kept.",
            choices = tv.halko.app.ui.live.settingChoices(tv.halko.app.data.ContinueAge.CHOICES, layout.continueWithinDays, tv.halko.app.data.ContinueAge::label) { days ->
                updateHome { it.copy(continueWithinDays = days) }
            },
        ) { updateHome { it.copy(continueWithinDays = tv.halko.app.data.ContinueAge.next(it.continueWithinDays)) } },
    )

    /** Side menu sections: each one Automatic, Always show or Off, saying whether it shows now. */
    fun sideMenuRow(
        libraries: List<tv.halko.app.data.sections.PlacedLibrary>,
        modes: Map<tv.halko.app.data.sections.RailSection, tv.halko.app.data.sections.SectionMode>,
        setMode: (tv.halko.app.data.sections.RailSection, tv.halko.app.data.sections.SectionMode) -> Unit,
    ): SettingRow {
        val showing = tv.halko.app.data.sections.visibleSections(libraries, modes)
        return tv.halko.app.ui.live.settingsGroup(
            "Side menu sections",
            tv.halko.app.data.sections.RailSection.entries.map { section ->
                val mode = modes[section] ?: tv.halko.app.data.sections.SectionMode.AUTO
                SettingRow(
                    section.label,
                    mode.label,
                    detail = tv.halko.app.data.sections.PlaceChoices.sectionDetail(section, mode, libraries),
                ) { setMode(section, tv.halko.app.data.sections.PlaceChoices.nextMode(mode)) }
            },
            value = if (showing.isEmpty()) "None showing" else showing.joinToString(", ") { it.label },
            note = "Kids, Anime, Sports, Foreign and Adults sit below TV Shows. Automatic shows a section once a library " +
                "is placed in it (Settings › Media servers › a server › Libraries). OK changes a section.",
        )
    }

    /** [lists] names the smart lists' rows. */
    fun homeRowEntries(
        layout: tv.halko.app.data.settings.HomeLayout,
        lists: List<tv.halko.app.data.smart.SmartList>,
        online: List<tv.halko.app.data.lists.OnlineList> = emptyList(),
    ): List<tv.halko.app.ui.common.ReorderEntry> = tv.halko.app.ui.settings.homeRowEntries(layout, lists, online, trendingAvailable.value)

    fun toggleHomeRow(entry: tv.halko.app.ui.common.ReorderEntry) = updateHome { it.toggled(entry.key) }

    /** Hides one row from its own menu on Home; asking twice leaves it hidden. */
    fun hideHomeRow(key: String) = updateHome { it.withShown(key, false) }

    /** Shows a row again: the phone's Undo after hiding one from its menu. */
    fun showHomeRow(key: String) = updateHome { it.withShown(key, true) }

    fun moveHomeRow(entry: tv.halko.app.ui.common.ReorderEntry, delta: Int) = updateHome { it.moved(entry.key, delta) }

    fun orderHomeRows(keys: List<String>): Job = updateHome { home -> home.copy(rows = home.rows.inOrder(keys) { it.key }) }

    fun resetHomeOrder() {
        viewModelScope.launch { repository.resetHomeOrder() }
    }

    /** The phone's row for its bottom bar, naming the places on it now. */
    fun phoneBarRow(onBar: List<TopLevel>, onOpen: () -> Unit): SettingRow =
        SettingRow("Menu bar", "", detail = onBar.joinToString { it.label }, opens = true, onClick = onOpen)

    /** [liveTv] and [services] are whether those two are set up: one that isn't says what it needs. */
    fun phoneBarEntries(bar: PhoneBar, liveTv: Boolean, services: Boolean): List<ReorderEntry> = arrangedMobileNav(bar).map { place ->
        ReorderEntry(
            key = place.route,
            name = place.label,
            detail = when (place) {
                TopLevel.LIVE_TV -> "Needs a playlist".takeUnless { liveTv }
                TopLevel.SERVICES -> "Needs a TMDB key and a chosen service".takeUnless { services }
                TopLevel.LIBRARY -> "Always on the bar"
                else -> null
            },
            hidden = hiddenFromBar(place, bar),
            fixed = place == TopLevel.LIBRARY,
        )
    }

    fun togglePhoneBar(entry: ReorderEntry) {
        if (!entry.fixed) updatePhoneBar { it.toggled(entry.key) }
    }

    fun orderPhoneBar(keys: List<String>): Job = updatePhoneBar { it.ordered(keys, MobileNavPlaces) }

    fun resetPhoneBar() = updatePhoneBar { null }

    private fun updatePhoneBar(change: (PhoneBar) -> PhoneBar?): Job =
        viewModelScope.launch { repository.updatePhoneBar(MobileNavPlaces, change) }

    private fun update(change: (PosterOverlays) -> PosterOverlays): Job =
        viewModelScope.launch { repository.updatePosterOverlays(change) }

    /**
     * The first row of Appearance: the theme for the whole app, saved on this device. OK (or a tap) applies a theme and
     * stays on the page; the list itself keeps the current look until then.
     */
    fun themeRow(o: PosterOverlays): SettingRow {
        val current = tv.halko.app.ui.theme.HalkoPalettes.byId(o.themeId)
        return settingsGroup(
            "Theme",
            tv.halko.app.ui.theme.HalkoPalettes.all.map { p ->
                SettingRow(
                    p.label,
                    if (p.id == current.id) "Current" else "",
                    detail = p.description,
                    key = "theme-${p.id}",
                    sample = { tv.halko.app.ui.theme.ThemeSwatches(p) },
                    preview = { tv.halko.app.ui.theme.ThemeMiniature(p, Modifier.fillMaxWidth()) },
                    cardPreview = { tv.halko.app.ui.theme.ThemePhoneMiniature(p, Modifier.fillMaxWidth()) },
                    chosen = p.id == current.id,
                ) { update { it.copy(themeId = p.id) } }
            },
            value = current.label,
            sample = { tv.halko.app.ui.theme.ThemeSwatches(current) },
            note = "Colours for the whole app. Choosing a theme applies it; the video player and posters look the same in every theme.",
        ).copy(detail = "Colours for the whole app")
    }

    /**
     * The whole Appearance page, in headed groups: how it looks, what Home holds, the menu and libraries, title pages,
     * then posters. [onTv] keeps the rows that only change the TV (interface size, posters per row, the backdrop) and
     * the TV's Continue watching choice; the phone leaves them out. Nothing moves to another page, so links into a
     * list's page (from Home's row menu) keep working.
     */
    fun page(
        o: PosterOverlays,
        theme: SettingRow,
        home: List<SettingRow>,
        lists: List<SettingRow>,
        sideMenu: SettingRow?,
        onTv: Boolean,
        onOpenScores: () -> Unit,
    ): List<SettingRow> {
        fun List<SettingRow>.under(heading: String) = map { it.copy(section = heading) }
        val look = listOfNotNull(
            theme,
            SettingRow("Interface size", PosterOverlays.SCALE_CHOICES.firstOrNull { it.first == o.interfaceScale }?.second ?: "Standard") {
                update {
                    val choices = PosterOverlays.SCALE_CHOICES.map { c -> c.first }
                    it.copy(interfaceScale = choices[(choices.indexOf(it.interfaceScale) + 1) % choices.size])
                }
            }.takeIf { onTv },
            SettingRow("Posters per row", o.postersPerRow.toString()) {
                update {
                    val choices = PosterOverlays.PER_ROW_CHOICES
                    it.copy(postersPerRow = choices[(choices.indexOf(it.postersPerRow) + 1) % choices.size])
                }
            }.takeIf { onTv },
            SettingRow("Backdrop follows selection", onOff(o.focusBackdrop)) { update { it.copy(focusBackdrop = !it.focusBackdrop) } }
                .takeIf { onTv },
        )
        val menu = listOfNotNull(
            sideMenu,
            SettingRow("Movies and TV Shows open on", o.defaultLibrarySection.label, choices = pick(LibrarySection.entries, o.defaultLibrarySection, { it.label }) { c, v -> c.copy(defaultLibrarySection = v) }) {
                update {
                    val all = LibrarySection.entries
                    it.copy(defaultLibrarySection = all[(it.defaultLibrarySection.ordinal + 1) % all.size])
                }
            },
        )
        val titlePages = listOf(
            titleScoresRow(o, onOpenScores),
            SettingRow(
                "Logos on title page scores",
                onOff(o.scoreChipLogos),
                detail = "The service's logo in place of its short name, where Halko has it (TMDB and Trakt for now)",
            ) { update { it.copy(scoreChipLogos = !it.scoreChipLogos) } },
            SettingRow(
                "Streaming service logos",
                onOff(o.serviceLogos),
                detail = if (o.serviceLogos) "Each service's logo beside its name" else "Each service's chip in its own colour",
            ) { update { it.copy(serviceLogos = !it.serviceLogos) } },
            SettingRow("Theme music on title pages", onOff(o.themeMusic)) { update { it.copy(themeMusic = !it.themeMusic) } },
            SettingRow(
                "Hide spoilers",
                onOff(o.hideSpoilers),
                detail = "Episodes you haven't started show the show's picture and no synopsis",
            ) { update { it.copy(hideSpoilers = !it.hideSpoilers) } },
        )
        val posters = listOf(
            settingsGroup("Poster badges", badgeRows(o), value = "${tv.halko.app.data.settings.PosterBadge.entries.count { isOn(o, it) }} on"),
        )
        return look.under("Look") + (home + lists).under("Home") + menu.under(if (sideMenu != null) "Menu and libraries" else "Libraries") +
            titlePages.under("Title pages") + posters.under("Posters")
    }

    /**
     * Everything a poster card can show, in Appearance › Poster badges, grouped by what it tells you, each with a
     * sample of the badge. A badge's row steps through Off, its usual place, then the other places on the poster.
     */
    private fun badgeRows(o: PosterOverlays): List<SettingRow> {
        val samples = tv.halko.app.ui.common.PosterBadgeSamples
        val picture = "Picture and sound"
        val watching = "Your watching"
        val about = "About the title"
        val score = "Score"
        val server = "Server (with more than one server)"
        val scoreSource = o.score.source ?: tv.halko.app.core.model.Rating.Source.IMDB
        val scoreSample = tv.halko.app.core.model.Rating(scoreSource, if (scoreSource.percent) 92f else 7.3f)
        val serverKind = tv.halko.app.provider.silo.SiloSourceFactory.KIND


        /** Off → usual place → the other places → Off. */
        fun placed(
            title: String,
            section: String,
            badge: tv.halko.app.data.settings.PosterBadge,
            on: Boolean,
            set: (PosterOverlays, Boolean) -> PosterOverlays,
            sample: @androidx.compose.runtime.Composable () -> Unit,
        ) = SettingRow(
            title, if (on) o.spot(badge).label else "Off", section = section, sample = sample,
            // Off, then each place, as the TV's press steps through them.
            choices = pick(listOf<tv.halko.app.data.settings.BadgeSpot?>(null) + tv.halko.app.data.settings.BadgeSpot.entries, if (on) o.spot(badge) else null, { it?.label ?: "Off" }) { cur, spot ->
                if (spot == null) set(cur, false).moved(badge, badge.default) else set(cur, true).moved(badge, spot)
            },
        ) {
            update { cur ->
                val now = cur.spot(badge)
                when {
                    !isOn(cur, badge) -> set(cur, true).moved(badge, badge.default)
                    nextSpot(now) == badge.default -> set(cur, false).moved(badge, badge.default)
                    else -> cur.moved(badge, nextSpot(now))
                }
            }
        }

        /** Only the place, for badges whose own row picks what they show. */
        fun position(section: String, badge: tv.halko.app.data.settings.PosterBadge) =
            SettingRow("Position", o.spot(badge).label, section = section, choices = pick(tv.halko.app.data.settings.BadgeSpot.entries, o.spot(badge), { it.label }) { c, v -> c.moved(badge, v) }) {
                update { it.moved(badge, nextSpot(it.spot(badge))) }
            }

        val all = "Every badge"
        val sizes = tv.halko.app.data.settings.BadgeSize.entries
        return listOf(
            SettingRow("Badge size", o.badgeSize.label, section = all, sample = { samples.Sized("4K", o.badgeSize.sp) }, choices = pick(sizes, o.badgeSize, { it.label }) { c, v -> c.copy(badgeSize = v) }) {
                update { it.copy(badgeSize = sizes[(it.badgeSize.ordinal + 1) % sizes.size]) }
            },
            SettingRow("Badge style", o.badgeStyle.label, section = all, sample = { samples.Score(scoreSample, o.scoreLogo) }, choices = pick(o.badgeStyle.declaringJavaClass.enumConstants.toList(), o.badgeStyle, { it.label }) { c, v -> c.copy(badgeStyle = v) }) {
                update { it.copy(badgeStyle = cycle(it.badgeStyle)) }
            },
            SettingRow("Shape", o.badgeShape.label, section = all, sample = { samples.Plain("4K") }, choices = pick(o.badgeShape.declaringJavaClass.enumConstants.toList(), o.badgeShape, { it.label }) { c, v -> c.copy(badgeShape = v) }) {
                update { it.copy(badgeShape = cycle(it.badgeShape)) }
            },
            SettingRow("Text weight", o.badgeWeight.label, section = all, sample = { samples.Plain("Returning") }, choices = pick(o.badgeWeight.declaringJavaClass.enumConstants.toList(), o.badgeWeight, { it.label }) { c, v -> c.copy(badgeWeight = v) }) {
                update { it.copy(badgeWeight = cycle(it.badgeWeight)) }
            },
            SettingRow("Capitals", o.badgeCaps.label, section = all, sample = { samples.Plain("Extended") }, choices = pick(o.badgeCaps.declaringJavaClass.enumConstants.toList(), o.badgeCaps, { it.label }) { c, v -> c.copy(badgeCaps = v) }) {
                update { it.copy(badgeCaps = cycle(it.badgeCaps)) }
            },
            SettingRow("Server logos instead of words", onOff(o.logos), section = all, sample = { samples.Server("Den", "plex", tv.halko.app.data.settings.ServerBadge.TYPE, o.logos) }) {
                update { it.copy(logos = !it.logos) }
            },
            placed("Resolution (4K)", picture, tv.halko.app.data.settings.PosterBadge.RESOLUTION, o.resolution, { c, v -> c.copy(resolution = v) }) { samples.Plain("4K") },
            SettingRow("Also FHD, HD and SD", onOff(o.resolutionAll), section = picture, sample = { samples.Plain("FHD") }) {
                update { it.copy(resolutionAll = !it.resolutionAll) }
            },
            placed("HDR (Dolby Vision, HDR10+…), in place of 4K", picture, tv.halko.app.data.settings.PosterBadge.HDR, o.hdr, { c, v -> c.copy(hdr = v) }) { samples.Format("DV", 7.5f) },
            placed("Audio (Atmos, DTS:X)", picture, tv.halko.app.data.settings.PosterBadge.AUDIO, o.audio, { c, v -> c.copy(audio = v) }) { samples.Format("Atmos", 7.5f) },
            SettingRow("Also other audio (TrueHD, DD+ 5.1…)", onOff(o.audioAll), section = picture, sample = { samples.Format("DD+ 5.1", 7.5f) }) {
                update { it.copy(audioAll = !it.audioAll) }
            },
            placed("Versions", picture, tv.halko.app.data.settings.PosterBadge.VERSIONS, o.versions, { c, v -> c.copy(versions = v) }) { samples.Plain("×2") },
            placed("Subtitles", picture, tv.halko.app.data.settings.PosterBadge.SUBTITLES, o.subtitles, { c, v -> c.copy(subtitles = v) }) { samples.Plain("CC") },
            placed("Watched tick", watching, tv.halko.app.data.settings.PosterBadge.WATCHED, o.watched, { c, v -> c.copy(watched = v) }) { samples.Tick() },
            placed("Episodes left to watch", watching, tv.halko.app.data.settings.PosterBadge.UNWATCHED, o.unwatched, { c, v -> c.copy(unwatched = v) }) { samples.Count("8") },
            SettingRow("Progress bar (along the bottom)", onOff(o.progress), section = watching, sample = { samples.Progress() }) {
                update { it.copy(progress = !it.progress) }
            },
            placed("Edition (Director's Cut…)", about, tv.halko.app.data.settings.PosterBadge.EDITION, o.edition, { c, v -> c.copy(edition = v) }) { samples.Plain("Extended") },
            placed("Show status (Returning, Ended…)", about, tv.halko.app.data.settings.PosterBadge.SHOW_STATUS, o.showStatus, { c, v -> c.copy(showStatus = v) }) { samples.Plain("Returning") },
            placed("Age rating", about, tv.halko.app.data.settings.PosterBadge.CONTENT_RATING, o.contentRating, { c, v -> c.copy(contentRating = v) }) { samples.Plain("PG-13") },
            SettingRow("Score shown", o.score.label, section = score, sample = { samples.Score(scoreSample, o.scoreLogo) }, choices = pick(ScoreBadge.entries, o.score, { it.label }) { c, v -> c.copy(score = v) }) {
                update { it.copy(score = ScoreBadge.entries[(it.score.ordinal + 1) % ScoreBadge.entries.size]) }
            },
            SettingRow("Logo or service name beside the score", onOff(o.scoreLogo), section = score, sample = { samples.Score(scoreSample, true) }) {
                update { it.copy(scoreLogo = !it.scoreLogo) }
            },
            position(score, tv.halko.app.data.settings.PosterBadge.SCORE),
            SettingRow("Colour names by score (red to green)", onOff(o.titleColours), section = score) {
                update { it.copy(titleColours = !it.titleColours) }
            },
            SettingRow(
                "Server badge",
                o.server.label,
                section = server,
                sample = {
                    samples.Server(
                        "Den",
                        serverKind,
                        o.server.takeIf { it != tv.halko.app.data.settings.ServerBadge.OFF } ?: tv.halko.app.data.settings.ServerBadge.NAME,
                        o.logos,
                    )
                },
                choices = pick(tv.halko.app.data.settings.ServerBadge.entries, o.server, { it.label }) { c, v -> c.copy(server = v) },
            ) {
                update { it.copy(server = tv.halko.app.data.settings.ServerBadge.entries[(it.server.ordinal + 1) % tv.halko.app.data.settings.ServerBadge.entries.size]) }
            },
            SettingRow(
                "Servers shown",
                if (o.serverAll) "Every server that has it" else "The one it plays from",
                section = server,
            ) {
                update { it.copy(serverAll = !it.serverAll) }
            },
            position(server, tv.halko.app.data.settings.PosterBadge.SERVER),
            SettingRow("Put every badge back in its usual place", if (o.spots.isEmpty()) "" else "${o.spots.size} moved", section = "Positions") {
                update { it.copy(spots = emptyMap()) }
            },
        )
    }

    /** The row that opens the title page's scores: which show, and their order. */
    private fun titleScoresRow(o: PosterOverlays, onOpen: () -> Unit): SettingRow {
        val first = o.titlePageScores(o.scoreOrder().map { tv.halko.app.core.model.Rating(it, 0f) }).firstOrNull()
        return SettingRow(
            "Scores on title pages",
            "${o.titleScores.size} shown · choose and reorder",
            sample = first?.let { r -> { tv.halko.app.ui.common.ScoreChipSample(tv.halko.app.core.model.Rating(r.source, if (r.source.percent) 92f else 7.3f)) } },
            onClick = onOpen,
        )
    }

    /** Every review service, in the title page's order, for the show / hide and reorder screen. */
    fun titleScoreEntries(o: PosterOverlays): List<tv.halko.app.ui.common.ReorderEntry> = o.scoreOrder().map { source ->
        tv.halko.app.ui.common.ReorderEntry(
            key = source.name,
            name = tv.halko.app.ui.common.scoreServiceName(source),
            detail = null,
            hidden = source !in o.titleScores,
        )
    }

    fun toggleTitleScore(entry: tv.halko.app.ui.common.ReorderEntry) {
        val source = tv.halko.app.core.model.Rating.Source.entries.firstOrNull { it.name == entry.key } ?: return
        update { cur -> cur.copy(titleScores = if (source in cur.titleScores) cur.titleScores - source else cur.titleScores + source) }
    }

    fun moveTitleScore(entry: tv.halko.app.ui.common.ReorderEntry, delta: Int) {
        val source = tv.halko.app.core.model.Rating.Source.entries.firstOrNull { it.name == entry.key } ?: return
        update { it.scoreMoved(source, delta) }
    }

    fun orderTitleScores(keys: List<String>): Job = update { o -> o.copy(scoreOrder = o.scoreOrder().inOrder(keys) { it.name }) }

    /** IMDb and both Rotten Tomatoes scores, in that order, as Halko starts. */
    fun resetTitleScores() = update {
        it.copy(titleScores = PosterOverlays.DEFAULT_TITLE_SCORES, scoreOrder = PosterOverlays.DEFAULT_SCORE_ORDER)
    }

    /** [options] as a setting's choices, [current] ticked; picking one saves [set]'s change. */
    private fun <T> pick(options: List<T>, current: T, label: (T) -> String, set: (PosterOverlays, T) -> PosterOverlays) =
        tv.halko.app.ui.live.settingChoices(options, current, label) { v -> update { set(it, v) } }

    private inline fun <reified E : Enum<E>> cycle(value: E): E = enumValues<E>().let { it[(value.ordinal + 1) % it.size] }

    private fun nextSpot(spot: tv.halko.app.data.settings.BadgeSpot) =
        tv.halko.app.data.settings.BadgeSpot.entries[(spot.ordinal + 1) % tv.halko.app.data.settings.BadgeSpot.entries.size]

    private fun isOn(o: PosterOverlays, badge: tv.halko.app.data.settings.PosterBadge): Boolean = when (badge) {
        tv.halko.app.data.settings.PosterBadge.RESOLUTION -> o.resolution
        tv.halko.app.data.settings.PosterBadge.HDR -> o.hdr
        tv.halko.app.data.settings.PosterBadge.AUDIO -> o.audio
        tv.halko.app.data.settings.PosterBadge.VERSIONS -> o.versions
        tv.halko.app.data.settings.PosterBadge.WATCHED -> o.watched
        tv.halko.app.data.settings.PosterBadge.UNWATCHED -> o.unwatched
        tv.halko.app.data.settings.PosterBadge.SCORE -> o.score != ScoreBadge.OFF
        tv.halko.app.data.settings.PosterBadge.EDITION -> o.edition
        tv.halko.app.data.settings.PosterBadge.SHOW_STATUS -> o.showStatus
        tv.halko.app.data.settings.PosterBadge.CONTENT_RATING -> o.contentRating
        tv.halko.app.data.settings.PosterBadge.SERVER -> o.server != tv.halko.app.data.settings.ServerBadge.OFF
        tv.halko.app.data.settings.PosterBadge.SUBTITLES -> o.subtitles
    }

    private fun onOff(on: Boolean) = if (on) "On" else "Off"
}

/** Home screen rows by name, in order, for the TV and phone settings and the web configuration. */
fun homeRowEntries(
    layout: tv.halko.app.data.settings.HomeLayout,
    lists: List<tv.halko.app.data.smart.SmartList>,
    online: List<tv.halko.app.data.lists.OnlineList> = emptyList(),
    trendingAvailable: Boolean = true,
): List<tv.halko.app.ui.common.ReorderEntry> {
    val names = lists.associate { tv.halko.app.data.settings.HomeRowPref.LIST_PREFIX + it.id to it.name } +
        online.associate { tv.halko.app.data.settings.HomeRowPref.ONLINE_PREFIX + it.id to it.name }
    return layout.rows.map {
        val list = online.firstOrNull { o -> it.list == o.id && it.type == tv.halko.app.data.settings.HomeRowType.ONLINE_LIST }
        tv.halko.app.ui.common.ReorderEntry(
            key = it.key,
            name = names[it.key] ?: it.type.label,
            // The service's logo says where an online list comes from, so the line under it doesn't have to.
            detail = list?.let { o -> if (o.source.isUpload) "Uploaded list" else "Online list" }
                ?: "Needs a TMDB key or Trakt. Set one up in Settings › Discover & requests or Watch history sync"
                    .takeIf { _ -> it.type == tv.halko.app.data.settings.HomeRowType.TRENDING && !trendingAvailable }
                ?: it.type.detail,
            hidden = !it.shown,
            logo = list?.let { o -> tv.halko.app.ui.common.Integration.forList(o.source) },
        )
    }
}
