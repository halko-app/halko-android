// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

/** The kinds of row the home screen can show, in Settings › Appearance › Home screen rows. */
enum class HomeRowType(
    val label: String,
    val detail: String,
    val shownByDefault: Boolean = true,
    /** The name in saved layouts; null means the entry's own. */
    private val savedAs: String? = null,
) {
    CONTINUE_WATCHING("Continue watching", "Titles you're part-way through, and the next episode of shows you're watching"),
    ON_NOW("On now", "What's on your favourite and recent live TV channels"),
    TRENDING("Trending now", "This week's trending films and shows that your servers have"),
    /** Off unless chosen; saved under a new name so layouts from before drop it too. */
    RECENTLY_ADDED("Recently added", "One row for each movie and TV library", shownByDefault = false, savedAs = "LIBRARY_ADDED"),
    WATCHLIST("Watchlist", "Your server and tracking service watchlists"),
    COMING_SOON("Coming soon", "New episodes and films due on your servers in the next two weeks"),
    RECOMMENDED("Recommended", "Suggestions from your servers"),
    FAVOURITES("Favourites", "Films and shows you've made favourites on your servers"),
    /**
     * Off unless chosen: Home is for what you watch, and the servers decide these rows. Saved under a new name so
     * layouts from before turn them off too. (The servers' taste rows, "More for you", are on Discover.)
     */
    SERVER_ROWS(
        "Your servers' Home rows",
        "The rows on Silo's Home and pinned to Plex's Home, such as collections and seasonal picks",
        shownByDefault = false,
        savedAs = "SERVER_HOME_ROWS",
    ),
    /** One of the viewer's smart lists; each has its own row, named in [HomeRowPref.list]. */
    SMART_LIST("Smart list", "A row made from your own rules"),
    /** One of the viewer's online lists; each has its own row, named in [HomeRowPref.list]. */
    ONLINE_LIST("Online list", "A list from MDBList, Trakt, TMDB, IMDb or Letterboxd"),
    ;

    val savedName: String get() = savedAs ?: name
}

data class HomeRowPref(val type: HomeRowType, val shown: Boolean = true, val list: String? = null) {
    /** Tells rows apart: each smart list and online list has its own. */
    val key: String get() = list?.let { (if (type == HomeRowType.ONLINE_LIST) ONLINE_PREFIX else LIST_PREFIX) + it } ?: type.name

    companion object {
        const val LIST_PREFIX = "list:"
        const val ONLINE_PREFIX = "online:"
    }
}

/**
 * Which home rows show, in what order, and whether a featured title sits at the top (and how many take turns).
 * [continueResumes]: OK on a Continue watching card resumes it, rather than opening the title page (TV).
 * [continueWithinDays]: titles not watched for that many days leave Continue watching; 0 keeps them (ContinueAge).
 */
data class HomeLayout(
    val featured: Boolean = true,
    val featuredCount: Int = tv.halko.app.data.FeaturedPicks.DEFAULT_COUNT,
    val rows: List<HomeRowPref> = DEFAULT_ROWS,
    val continueResumes: Boolean = false,
    val continueWithinDays: Int = 0,
) {
    val shownRows: List<HomeRowType> get() = rows.filter { it.shown }.map { it.type }

    fun toggled(type: HomeRowType): HomeLayout = toggled(type.name)

    fun toggled(key: String): HomeLayout = copy(rows = rows.map { if (it.key == key) it.copy(shown = !it.shown) else it })

    /** [key] shown or hidden; unlike [toggled], asking twice gives the same layout. */
    fun withShown(key: String, shown: Boolean): HomeLayout = copy(rows = rows.map { if (it.key == key) it.copy(shown = shown) else it })

    /** Rows in the order of [keys] (unknown and repeated keys are ignored), then any rows [keys] leaves out. */
    fun reordered(keys: List<String>): HomeLayout {
        val byKey = rows.associateBy { it.key }
        val first = keys.distinct().mapNotNull { byKey[it] }
        return copy(rows = first + rows.filter { it !in first })
    }

    /** Moves [type] up (negative [delta]) or down, staying within the list. */
    fun moved(type: HomeRowType, delta: Int): HomeLayout = moved(type.name, delta)

    fun moved(key: String, delta: Int): HomeLayout {
        val from = rows.indexOfFirst { it.key == key }
        if (from < 0) return this
        val to = (from + delta).coerceIn(0, rows.lastIndex)
        if (to == from) return this
        val list = rows.toMutableList()
        list.add(to, list.removeAt(from))
        return copy(rows = list)
    }

    /**
     * The layout with a row for each smart list in [smart] and online list in [online]: rows keep their places, rows of
     * lists that are gone are left out, and new ones join after the last list, or after Recommended.
     */
    fun withLists(smart: List<String>, online: List<String> = emptyList()): HomeLayout {
        fun wanted(p: HomeRowPref) = when (p.type) {
            HomeRowType.SMART_LIST -> p.list in smart
            HomeRowType.ONLINE_LIST -> p.list in online
            else -> true
        }
        val kept = rows.filter(::wanted).toMutableList()
        val missing = smart.filter { id -> kept.none { it.type == HomeRowType.SMART_LIST && it.list == id } }.map { HomeRowPref(HomeRowType.SMART_LIST, list = it) } +
            online.filter { id -> kept.none { it.type == HomeRowType.ONLINE_LIST && it.list == id } }.map { HomeRowPref(HomeRowType.ONLINE_LIST, list = it) }
        return copy(rows = adding(kept, missing, under = HomeRowType.RECOMMENDED))
    }

    /**
     * The default order, with the lists in the order made (smart lists, then online lists). What is shown and hidden
     * stays as it is.
     */
    fun inDefaultOrder(smart: List<String>, online: List<String>): HomeLayout {
        val byKey = withLists(smart, online).rows.associateBy { it.key }
        val builtIn = DEFAULT_ROWS.map { byKey[it.key] ?: it }
        val lists = smart.mapNotNull { byKey[HomeRowPref.LIST_PREFIX + it] } + online.mapNotNull { byKey[HomeRowPref.ONLINE_PREFIX + it] }
        return copy(rows = adding(builtIn, lists, under = HomeRowType.RECOMMENDED))
    }

    /**
     * These rows, plus the online-list rows of [saved] that aren't shown because their list is switched off, each after
     * the row it followed, so switching the list on again puts it back where it was.
     */
    fun keepingAbsentLists(saved: List<HomeRowPref>): List<HomeRowPref> {
        val out = rows.toMutableList()
        saved.forEachIndexed { i, pref ->
            if (pref.type != HomeRowType.ONLINE_LIST || out.any { it.key == pref.key }) return@forEachIndexed
            val before = saved.subList(0, i).lastOrNull { prev -> out.any { it.key == prev.key } }
            out.add(before?.let { b -> out.indexOfFirst { it.key == b.key } + 1 } ?: 0, pref)
        }
        return out
    }

    companion object {
        /**
         * What you were watching or can watch now, then suggestions, then your lists (see [withLists]) and the servers'
         * own rows. A saved order is kept.
         */
        val DEFAULT_ROWS = listOf(
            HomeRowPref(HomeRowType.CONTINUE_WATCHING),
            HomeRowPref(HomeRowType.WATCHLIST),
            HomeRowPref(HomeRowType.ON_NOW),
            HomeRowPref(HomeRowType.COMING_SOON),
            HomeRowPref(HomeRowType.TRENDING),
            HomeRowPref(HomeRowType.RECOMMENDED),
            HomeRowPref(HomeRowType.SERVER_ROWS, shown = false),
            HomeRowPref(HomeRowType.FAVOURITES),
            HomeRowPref(HomeRowType.RECENTLY_ADDED, shown = false),
        )

        /** New rows that join an arranged home under what you were watching, in this order, rather than at the end. */
        private val JOIN_UNDER_WATCHING = listOf(HomeRowType.COMING_SOON, HomeRowType.TRENDING)

        /** The default order of earlier versions, to tell a home that was never arranged from one that was. */
        private val EARLIER_ORDER = listOf(
            HomeRowType.CONTINUE_WATCHING,
            HomeRowType.WATCHLIST,
            HomeRowType.RECOMMENDED,
            HomeRowType.ON_NOW,
            HomeRowType.RECENTLY_ADDED,
            HomeRowType.FAVOURITES,
            // More for you sat here; it is on Discover now, and a saved layout's entry for it is dropped.
            HomeRowType.SERVER_ROWS,
        )

        /** [rows] with [lists] after the last list row, or under the row of type [under], or at the end. */
        private fun adding(rows: List<HomeRowPref>, lists: List<HomeRowPref>, under: HomeRowType): List<HomeRowPref> {
            val after = rows.indexOfLast { it.list != null }.takeIf { it >= 0 }
                ?: rows.indexOfFirst { it.type == under }.takeIf { it >= 0 }
                ?: rows.lastIndex
            return rows.toMutableList().apply { addAll(after + 1, lists) }
        }

        /**
         * A layout saved by an earlier version, as it should be saved now, or null to leave it alone. A home whose order
         * was never changed takes the new default order and keeps what it hid. An arranged one keeps its order; a smart
         * list that was showing under Continue watching without having been saved is saved there. [smart] is the smart
         * lists' ids.
         */
        fun upgradeSaved(saved: String?, smart: List<String>): String? {
            if (saved.isNullOrBlank()) return null
            val stored = decode(saved)
            val unsaved = smart.filter { id -> stored.none { it.type == HomeRowType.SMART_LIST && it.list == id } }
                .map { HomeRowPref(HomeRowType.SMART_LIST, list = it) }
            val rows = adding(stored, unsaved, under = HomeRowType.CONTINUE_WATCHING)
            val lists = rows.filter { it.list != null }
            // Never arranged: the built-in rows in the earlier order, and any lists together where they first appeared.
            val untouched = rows.filter { it.list == null && it.type in EARLIER_ORDER }.map { it.type } == EARLIER_ORDER &&
                rows.first().type == HomeRowType.CONTINUE_WATCHING && rows.drop(1).take(lists.size) == lists
            if (!untouched) return if (unsaved.isEmpty()) null else encode(rows)
            val byKey = rows.associateBy { it.key }
            return encode(adding(DEFAULT_ROWS.map { byKey[it.key] ?: it }, lists, under = HomeRowType.RECOMMENDED))
        }

        /**
         * What to save as the Home rows after the lists change: new lists' rows get their places now, and rows of lists
         * switched off keep theirs, so a list switched on again comes back where it was.
         */
        fun savedAfterListsChange(saved: List<HomeRowPref>, smart: List<String>, online: List<String>): List<HomeRowPref> =
            HomeLayout(rows = saved).withLists(smart, online).keepingAbsentLists(saved)

        /** "CONTINUE_WATCHING,!ON_NOW,…": order as listed, "!" marks a hidden row. */
        fun encode(rows: List<HomeRowPref>): String = rows.joinToString(",") { (if (it.shown) "" else "!") + if (it.list != null) it.key else it.type.savedName }

        /**
         * Unknown names are dropped; row types added in later versions are appended as they are by default, except
         * Coming soon and Trending now, which join under the last of Continue watching, Watchlist and On now, wherever
         * they are.
         */
        fun decode(value: String?): List<HomeRowPref> {
            if (value.isNullOrBlank()) return DEFAULT_ROWS
            val parsed = value.split(',').mapNotNull { token ->
                val hidden = token.startsWith("!")
                val name = token.removePrefix("!").trim()
                if (name.startsWith(HomeRowPref.ONLINE_PREFIX)) {
                    return@mapNotNull HomeRowPref(HomeRowType.ONLINE_LIST, !hidden, name.removePrefix(HomeRowPref.ONLINE_PREFIX))
                }
                if (name.startsWith(HomeRowPref.LIST_PREFIX)) {
                    return@mapNotNull HomeRowPref(HomeRowType.SMART_LIST, !hidden, name.removePrefix(HomeRowPref.LIST_PREFIX))
                }
                // A row saved under its old name keeps its place but starts from its default again.
                HomeRowType.entries.firstOrNull { it.savedName == name }?.let { HomeRowPref(it, shown = !hidden) }
                    ?: HomeRowType.entries.firstOrNull { it.name == name }?.let { HomeRowPref(it, shown = it.shownByDefault) }
            }.distinctBy { it.key }
            val missing = HomeRowType.entries.filter { t -> t != HomeRowType.SMART_LIST && t != HomeRowType.ONLINE_LIST && parsed.none { it.type == t } }.map { HomeRowPref(it, shown = it.shownByDefault) }
            val rows = (parsed + missing.filter { it.type !in JOIN_UNDER_WATCHING }).toMutableList()
            // In the default order: Coming soon, then Trending now, under what you were watching.
            val watching = setOf(HomeRowType.CONTINUE_WATCHING, HomeRowType.WATCHLIST, HomeRowType.ON_NOW)
            val joined = mutableSetOf<HomeRowType>()
            JOIN_UNDER_WATCHING.forEach { type ->
                missing.firstOrNull { it.type == type }?.let { row ->
                    rows.add(rows.indexOfLast { it.type in watching || it.type in joined } + 1, row)
                    joined += type
                }
            }
            return rows
        }
    }
}
