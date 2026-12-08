// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.setup

/** The kinds of thing a household can have, as "What do you have?" lists them. Servers first, the playlist last. */
enum class SetupKind(val label: String, val factoryKinds: Set<String>) {
    PLEX("Plex", setOf("plex")),
    SILO("Silo", setOf("silo")),
    JELLYFIN("Jellyfin", setOf("jellyfin")),
    EMBY("Emby", setOf("emby")),
    PLAYLIST("IPTV playlist", setOf("xtream", "m3u")),
    ;

    val isServer: Boolean get() = this != PLAYLIST

    companion object {
        fun of(factoryKind: String): SetupKind? = entries.firstOrNull { factoryKind in it.factoryKinds }
    }
}

/** One screen of set-up. */
sealed interface SetupStep {
    data object Welcome : SetupStep
    data object Have : SetupStep
    data class Source(val kind: SetupKind) : SetupStep
    data object People : SetupStep
    data object Services : SetupStep
    data object Finish : SetupStep
}

/**
 * What already exists, read from the managers. Set-up works out what is done from these, never from a saved step, so
 * it is right for installs that never saw it and stays right when something is changed in Settings instead.
 */
data class SetupFacts(
    /** Each added server's or playlist's name, by kind. */
    val sources: Map<SetupKind, List<String>> = emptyMap(),
    val profileName: String = "Me",
    /** Streaming services chosen, or null before the viewer has chosen any. */
    val servicesChosen: Int? = null,
    val tmdbKey: Boolean = false,
    val syncOn: Boolean = false,
) {
    val servers: List<String> get() = sources.filterKeys { it.isServer }.values.flatten()
    val playlists: List<String> get() = sources[SetupKind.PLAYLIST].orEmpty()
    val hasSource: Boolean get() = sources.values.any { it.isNotEmpty() }
}

/**
 * One row of Settings › Set up Halko. [missing], when set, says what stays off until the row is set: shown under
 * the row while it is "Not set", and on the last screen of set-up, so nobody skips a key without knowing the cost.
 */
enum class ChecklistItem(val title: String, val summary: String, val missing: String? = null) {
    SERVERS("Servers", "Plex, Silo, Jellyfin or Emby"),
    PLAYLIST("IPTV playlist", "Channels and a guide from an Xtream Codes account or an M3U address"),
    PEOPLE("Who's watching", "Your name in Halko"),
    SERVICES("Streaming services", "Offer \"Watch on\" for titles your servers don't have"),
    TMDB(
        "Discovery key (TMDB)",
        "Needed for Discover and streaming services",
        missing = "Without a TMDB key, Discover, streaming services and \"Watch on\" stay off. The key is free.",
    ),
    SYNC(
        "Watch history sync",
        "MDBList, Trakt or Simkl",
        missing = "Without one, title pages miss most scores, such as IMDb and Rotten Tomatoes, and what you watch " +
            "isn't kept in step with your other apps.",
    ),
}

data class ChecklistRow(val item: ChecklistItem, val value: String, val done: Boolean) {
    /** The line under the row: what stays off while a key is missing, else what the row is for. */
    val detail: String get() = if (!done) item.missing ?: item.summary else item.summary
}

/**
 * A pass through set-up: the steps in order and where the viewer is. [single] is one step opened from the checklist,
 * which goes back to the checklist when it ends. Immutable: each move returns a new run.
 */
data class SetupRun(val steps: List<SetupStep>, val at: Int = 0, val single: Boolean = false) {
    val current: SetupStep get() = steps[at.coerceIn(0, steps.lastIndex)]
    val isLast: Boolean get() = at >= steps.lastIndex
    val canGoBack: Boolean get() = at > 0

    /** The run after the current step, or null when it was the last. Skip moves the same way: nothing is saved. */
    fun next(): SetupRun? = if (isLast) null else copy(at = at + 1)

    fun back(): SetupRun = copy(at = (at - 1).coerceAtLeast(0))

    /** "Step 2 of 5", counting the steps after Welcome; null on Welcome and for a single step. */
    fun position(): Pair<Int, Int>? {
        if (single || current == SetupStep.Welcome) return null
        val counted = steps.filter { it != SetupStep.Welcome }
        return counted.indexOf(current) + 1 to counted.size
    }

    /** What was ticked at "What do you have?" this pass, so going back to it shows the same ticks. */
    val tickedKinds: Set<SetupKind> get() = steps.filterIsInstance<SetupStep.Source>().mapTo(LinkedHashSet()) { it.kind }

    /** The answer to "What do you have?": the steps after it become one per ticked kind, then the rest. */
    fun ticked(kinds: Set<SetupKind>): SetupRun {
        val have = steps.indexOf(SetupStep.Have)
        if (have < 0) return this
        val after = SetupPlan.afterHave(kinds, finish = SetupStep.Finish in steps)
        return copy(steps = steps.take(have + 1) + after, at = have + 1)
    }
}

object SetupPlan {
    /** Set-up opens by itself only on a first run: nothing added and never finished or skipped. */
    fun showOnStart(done: Boolean, facts: SetupFacts): Boolean = !done && !facts.hasSource

    /** A first run starts at Welcome; "Go through every step" starts at "What do you have?". */
    fun firstRun(): SetupRun = SetupRun(listOf(SetupStep.Welcome, SetupStep.Have, SetupStep.Services, SetupStep.Finish))

    fun everyStep(): SetupRun = SetupRun(listOf(SetupStep.Have, SetupStep.Services, SetupStep.Finish))

    /** One checklist row's step, on its own. */
    fun single(item: ChecklistItem): SetupRun? = when (item) {
        ChecklistItem.SERVERS -> SetupRun(listOf(SetupStep.Have), single = true)
        ChecklistItem.PLAYLIST -> SetupRun(listOf(SetupStep.Source(SetupKind.PLAYLIST)), single = true)
        ChecklistItem.PEOPLE -> SetupRun(listOf(SetupStep.People), single = true)
        ChecklistItem.SERVICES -> SetupRun(listOf(SetupStep.Services), single = true)
        // Keys and sync open their own settings pages.
        ChecklistItem.TMDB, ChecklistItem.SYNC -> null
    }

    /**
     * The steps after "What do you have?": one per ticked kind, servers first and the playlist last (the library starts
     * loading while the slower typing happens), then who's watching, services and the end. "Nothing yet" has no
     * sign-in and nobody to name, so it goes straight to services.
     */
    fun afterHave(kinds: Set<SetupKind>, finish: Boolean = true): List<SetupStep> {
        val sources = SetupKind.entries.filter { it in kinds }.map { SetupStep.Source(it) }
        val people = if (sources.isEmpty()) emptyList() else listOf(SetupStep.People)
        return sources + people + SetupStep.Services + if (finish) listOf(SetupStep.Finish) else emptyList()
    }

    fun checklist(facts: SetupFacts): List<ChecklistRow> = ChecklistItem.entries.map { item ->
        when (item) {
            ChecklistItem.SERVERS -> listRow(item, facts.servers)
            ChecklistItem.PLAYLIST -> listRow(item, facts.playlists)
            ChecklistItem.PEOPLE -> ChecklistRow(item, facts.profileName, true)
            ChecklistItem.SERVICES -> facts.servicesChosen
                ?.let { ChecklistRow(item, "$it chosen", true) }
                ?: ChecklistRow(item, NOT_SET, false)
            ChecklistItem.TMDB -> ChecklistRow(item, if (facts.tmdbKey) "Set" else NOT_SET, facts.tmdbKey)
            ChecklistItem.SYNC -> ChecklistRow(item, if (facts.syncOn) "On" else NOT_SET, facts.syncOn)
        }
    }

    /** The keys still missing, for the last screen: each says what stays off without it. */
    fun missingKeys(facts: SetupFacts): List<ChecklistRow> =
        checklist(facts).filter { !it.done && it.item.missing != null }

    /** The finish screen's one-line summary of what is set ("Den and Media box · watching as Alex · 4 services"). */
    fun summary(facts: SetupFacts): String = listOfNotNull(
        facts.servers.takeIf { it.isNotEmpty() }?.let(::names),
        facts.playlists.takeIf { it.isNotEmpty() }?.let(::names),
        "watching as ${facts.profileName}",
        facts.servicesChosen?.takeIf { it > 0 }?.let { if (it == 1) "1 service" else "$it services" },
    ).joinToString(" · ")

    /** "Den", "Den and Media box", "Den, Media box and Loft". */
    fun names(list: List<String>): String = when (list.size) {
        0 -> ""
        1 -> list[0]
        else -> list.dropLast(1).joinToString(", ") + " and " + list.last()
    }

    private fun listRow(item: ChecklistItem, names: List<String>) =
        if (names.isEmpty()) ChecklistRow(item, NOT_SET, false) else ChecklistRow(item, names.joinToString(", "), true)

    const val NOT_SET = "Not set"
}
