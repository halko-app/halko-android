// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.iptv

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.ChannelGroup
import tv.halko.app.core.model.Programme
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.inOrder
import tv.halko.app.data.catalog.CatalogDatabase
import tv.halko.app.provider.IptvCatalog

data class GroupEntry(val group: ChannelGroup, val hidden: Boolean)

data class Reminder(
    val playlist: SourceId,
    val channelId: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val title: String,
)

/** A channel as the playlist has it and as the user changed it (null name / number = not overridden). */
data class ChannelPref(val originalName: String, val originalNumber: Int?, val name: String, val number: Int?, val hidden: Boolean)

/**
 * Local store for playlists and guide data. Plain SQLite (no code generation) with
 * batched, transactional imports: a full guide is often 100k+ programmes.
 * All methods block; call them off the main thread.
 */
class IptvDatabase(context: Context) : SQLiteOpenHelper(context, "iptv.db", null, VERSION) {

    init {
        // Readers (Live TV, On now, search) don't wait while a guide is written.
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE channel_group (playlist TEXT NOT NULL, id TEXT NOT NULL, name TEXT NOT NULL,
               sort INTEGER NOT NULL, PRIMARY KEY (playlist, id))""",
        )
        db.execSQL(IptvSql.CHANNEL_TABLE)
        db.execSQL(
            """CREATE TABLE programme (playlist TEXT NOT NULL, epg_id TEXT NOT NULL, start INTEGER NOT NULL,
               stop INTEGER NOT NULL, title TEXT NOT NULL, description TEXT, category TEXT, episode TEXT, icon TEXT)""",
        )
        db.execSQL("CREATE INDEX programme_lookup ON programme (playlist, epg_id, start)")
        db.execSQL(IptvSql.FAVOURITE_TABLE)
        createV3Tables(db)
        createV4Tables(db)
        createV5Tables(db)
    }

    /** v5: the guide import's staging table, name matches, and one programme per channel and start. */
    private fun createV5Tables(db: SQLiteDatabase) {
        GuideImport.VERSION_5.forEach(db::execSQL)
    }

    /**
     * v4: per-channel overrides (hide, rename, renumber). Reads go through channel_view, which applies them, so a
     * playlist refresh never loses the user's changes.
     */
    private fun createV4Tables(db: SQLiteDatabase) {
        db.execSQL(IptvSql.CHANNEL_PREF_TABLE)
        db.execSQL(IptvSql.CHANNEL_VIEW)
    }

    /** v3: per-playlist group visibility/order, and programme reminders. */
    private fun createV3Tables(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS group_pref (playlist TEXT NOT NULL, group_id TEXT NOT NULL,
               hidden INTEGER NOT NULL DEFAULT 0, position INTEGER, PRIMARY KEY (playlist, group_id))""",
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS reminder (profile TEXT NOT NULL, playlist TEXT NOT NULL, channel_id TEXT NOT NULL,
               start INTEGER NOT NULL, stop INTEGER NOT NULL, title TEXT NOT NULL,
               PRIMARY KEY (profile, playlist, channel_id, start))""",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 3) createV3Tables(db)
        if (oldVersion < 4) createV4Tables(db)
        if (oldVersion < 5) createV5Tables(db)
        if (oldVersion < 2) {
            // v2: favourites belong to a Halko profile; existing ones go to the default profile.
            db.execSQL(IptvSql.FAVOURITE_TABLE.replace("TABLE favourite", "TABLE favourite_v2"))
            db.execSQL("INSERT INTO favourite_v2 (profile, playlist, channel_id, sort) SELECT 'default', playlist, channel_id, sort FROM favourite")
            db.execSQL("DROP TABLE favourite")
            db.execSQL("ALTER TABLE favourite_v2 RENAME TO favourite")
        }
    }

    // region Catalog

    fun replaceCatalog(playlist: SourceId, catalog: IptvCatalog) = writableDatabase.inTransaction {
        val p = playlist.value
        // Channels matched to the guide by name keep their match until the next guide arrives, even if it fails.
        val matched = GuideImport.keepNameMatches(CatalogDatabase.AndroidCatalogSql(this), p, catalog.channels)
        delete("channel_group", "playlist = ?", arrayOf(p))
        delete("channel", "playlist = ?", arrayOf(p))
        catalog.groups.forEachIndexed { i, g ->
            insert("channel_group", null, ContentValues().apply {
                put("playlist", p); put("id", g.id); put("name", g.name); put("sort", i)
            })
        }
        catalog.channels.forEachIndexed { i, c ->
            insertWithOnConflict("channel", null, ContentValues().apply {
                put("playlist", p); put("id", c.id); put("number", c.number); put("name", c.name)
                put("logo", c.logo); put("group_id", c.groupId); put("epg_id", c.epgId ?: matched[c.id])
                put("catchup_days", c.catchupDays); put("url", c.url)
                put("catchup_mode", c.catchupMode); put("catchup_source", c.catchupSource); put("sort", i)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    /** Groups with the user's order and visibility applied. */
    fun groupEntries(): List<GroupEntry> = readableDatabase.rawQuery(
        """SELECT g.playlist, g.id, g.name, COALESCE(p.hidden, 0) AS hidden FROM channel_group g
           LEFT JOIN group_pref p ON p.playlist = g.playlist AND p.group_id = g.id
           ORDER BY g.playlist, COALESCE(p.position, g.sort)""",
        null,
    ).use { c ->
        c.map { GroupEntry(ChannelGroup(SourceId(it.str("playlist")!!), it.str("id")!!, it.str("name")!!), it.getInt(3) == 1) }
    }

    fun setGroupHidden(playlist: SourceId, groupId: String, hidden: Boolean) = writableDatabase.inTransaction {
        upsertGroupPref(playlist, groupId, ContentValues().apply { put("hidden", if (hidden) 1 else 0) })
    }

    /** Update-or-insert without ON CONFLICT DO UPDATE, which needs SQLite 3.24 (Android 11+). */
    private fun SQLiteDatabase.upsertGroupPref(playlist: SourceId, groupId: String, values: ContentValues) {
        val updated = update("group_pref", values, "playlist = ? AND group_id = ?", arrayOf(playlist.value, groupId))
        if (updated == 0) {
            insert("group_pref", null, ContentValues(values).apply { put("playlist", playlist.value); put("group_id", groupId) })
        }
    }

    /** Moves a group up (-1) or down (+1) within its playlist by rewriting that playlist's order. */
    fun moveGroup(playlist: SourceId, groupId: String, delta: Int) {
        val ordered = groupEntries().filter { it.group.playlist == playlist }.map { it.group.id }.toMutableList()
        val from = ordered.indexOf(groupId)
        // Gone meanwhile (its playlist refreshed or removed): nothing to move, and no range to move it in.
        if (from < 0) return
        val to = (from + delta).coerceIn(0, ordered.lastIndex)
        if (from == to) return
        ordered.add(to, ordered.removeAt(from))
        saveGroupOrder(playlist, ordered)
    }

    /** Puts [playlist]'s groups in the order of [ids]; any left out keep their places. */
    fun orderGroups(playlist: SourceId, ids: List<String>) {
        val saved = groupEntries().filter { it.group.playlist == playlist }.map { it.group.id }
        val ordered = saved.inOrder(ids) { it }
        if (ordered != saved) saveGroupOrder(playlist, ordered)
    }

    private fun saveGroupOrder(playlist: SourceId, ordered: List<String>) = writableDatabase.inTransaction {
        ordered.forEachIndexed { i, id ->
            upsertGroupPref(playlist, id, ContentValues().apply { put("position", i) })
        }
    }

    fun addReminder(profile: String, channel: Channel, programme: Programme) = writableDatabase.inTransaction {
        insertWithOnConflict("reminder", null, ContentValues().apply {
            put("profile", profile); put("playlist", channel.playlist.value); put("channel_id", channel.id)
            put("start", programme.startEpochMs); put("stop", programme.endEpochMs); put("title", programme.title)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun removeReminder(profile: String, channel: Channel, startMs: Long) =
        removeReminder(profile, channel.playlist, channel.id, startMs)

    /** Deletes by key alone, so a reminder for a channel that has since gone can still be removed. */
    fun removeReminder(profile: String, playlist: SourceId, channelId: String, startMs: Long) {
        writableDatabase.delete(
            "reminder", "profile = ? AND playlist = ? AND channel_id = ? AND start = ?",
            arrayOf(profile, playlist.value, channelId, startMs.toString()),
        )
    }

    fun reminders(profile: String): List<Reminder> = readableDatabase.rawQuery(
        "SELECT * FROM reminder WHERE profile = ? ORDER BY start", arrayOf(profile),
    ).use { c ->
        c.map {
            Reminder(
                playlist = SourceId(it.str("playlist")!!),
                channelId = it.str("channel_id")!!,
                startEpochMs = it.getLong(it.getColumnIndexOrThrow("start")),
                endEpochMs = it.getLong(it.getColumnIndexOrThrow("stop")),
                title = it.str("title")!!,
            )
        }
    }

    fun groups(playlist: SourceId? = null): List<ChannelGroup> = readableDatabase.query(
        "channel_group", null, playlist?.let { "playlist = ?" }, playlist?.let { arrayOf(it.value) },
        null, null, "playlist, sort",
    ).use { c -> c.map { ChannelGroup(SourceId(it.str("playlist")!!), it.str("id")!!, it.str("name")!!) } }

    /** Channels with the user's names and numbers; hidden ones only when [includeHidden] (for the channel manager). */
    fun channels(playlist: SourceId? = null, groupId: String? = null, includeHidden: Boolean = false): List<Channel> {
        val where = listOfNotNull(
            playlist?.let { "playlist = ?" },
            groupId?.let { "group_id = ?" },
            "hidden = 0".takeUnless { includeHidden },
        ).joinToString(" AND ")
        val args = listOfNotNull(playlist?.value, groupId).toTypedArray()
        return readableDatabase.query("channel_view", null, where.ifEmpty { null }, args.ifEmpty { null }, null, null, "playlist, sort")
            .use { c -> c.map(::channel) }
    }

    /** The manager's view of one channel: what the playlist says and what the user changed. */
    fun channelPref(playlist: SourceId, id: String): ChannelPref? = readableDatabase.rawQuery(
        "SELECT original_name, original_number, name, number, hidden FROM channel_view WHERE playlist = ? AND id = ?",
        arrayOf(playlist.value, id),
    ).use { c ->
        if (!c.moveToFirst()) return@use null
        ChannelPref(
            originalName = c.getString(0),
            originalNumber = if (c.isNull(1)) null else c.getInt(1),
            name = c.getString(2),
            number = if (c.isNull(3)) null else c.getInt(3),
            hidden = c.getInt(4) == 1,
        )
    }

    /** Every channel with its hidden flag, for the channel manager. */
    fun managerChannels(playlist: SourceId? = null, groupId: String? = null): List<Pair<Channel, Boolean>> {
        val where = listOfNotNull(playlist?.let { "playlist = ?" }, groupId?.let { "group_id = ?" }).joinToString(" AND ")
        val args = listOfNotNull(playlist?.value, groupId).toTypedArray()
        return readableDatabase.query("channel_view", null, where.ifEmpty { null }, args.ifEmpty { null }, null, null, "playlist, sort")
            .use { c -> c.map { channel(it) to (it.getInt(it.getColumnIndexOrThrow("hidden")) == 1) } }
    }

    /** Hidden channel count in one group, for the manager's summaries. */
    fun hiddenChannelCount(playlist: SourceId, groupId: String): Int = readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM channel_view WHERE playlist = ? AND group_id = ? AND hidden = 1", arrayOf(playlist.value, groupId),
    ).use { it.moveToFirst(); it.getInt(0) }

    fun setChannelHidden(playlist: SourceId, id: String, hidden: Boolean) = writableDatabase.inTransaction {
        upsertChannelPref(playlist, id, ContentValues().apply { put("hidden", if (hidden) 1 else 0) })
    }

    /** A blank [name] or null [number] goes back to the playlist's own value. */
    fun setChannelName(playlist: SourceId, id: String, name: String?) = writableDatabase.inTransaction {
        upsertChannelPref(playlist, id, ContentValues().apply {
            val clean = name?.trim()?.takeIf { it.isNotEmpty() }
            if (clean == null) putNull("name") else put("name", clean)
        })
    }

    fun setChannelNumber(playlist: SourceId, id: String, number: Int?) = writableDatabase.inTransaction {
        upsertChannelPref(playlist, id, ContentValues().apply { if (number == null) putNull("number") else put("number", number) })
    }

    fun resetChannel(playlist: SourceId, id: String) {
        writableDatabase.delete("channel_pref", "playlist = ? AND channel_id = ?", arrayOf(playlist.value, id))
    }

    private fun SQLiteDatabase.upsertChannelPref(playlist: SourceId, id: String, values: ContentValues) {
        val updated = update("channel_pref", values, "playlist = ? AND channel_id = ?", arrayOf(playlist.value, id))
        if (updated == 0) {
            insert("channel_pref", null, ContentValues(values).apply { put("playlist", playlist.value); put("channel_id", id) })
        }
    }

    fun favourites(profile: String): List<Channel> =
        readableDatabase.rawQuery(IptvSql.FAVOURITES, arrayOf(profile)).use { c -> c.map(::channel) }

    /** One channel; hidden ones too unless [includeHidden] is false. */
    fun channel(playlist: SourceId, id: String, includeHidden: Boolean = true): Channel? = readableDatabase.rawQuery(
        if (includeHidden) IptvSql.CHANNEL else IptvSql.VISIBLE_CHANNEL,
        arrayOf(playlist.value, id),
    ).use { c -> c.map(::channel).firstOrNull() }

    fun isFavourite(profile: String, channel: Channel): Boolean = readableDatabase.rawQuery(
        "SELECT 1 FROM favourite WHERE profile = ? AND playlist = ? AND channel_id = ?", arrayOf(profile, channel.playlist.value, channel.id),
    ).use { it.moveToFirst() }

    fun setFavourite(profile: String, channel: Channel, favourite: Boolean) = writableDatabase.inTransaction {
        if (favourite) {
            val next = rawQuery("SELECT COALESCE(MAX(sort), -1) + 1 FROM favourite WHERE profile = ?", arrayOf(profile))
                .use { it.moveToFirst(); it.getInt(0) }
            insertWithOnConflict("favourite", null, ContentValues().apply {
                put("profile", profile); put("playlist", channel.playlist.value); put("channel_id", channel.id); put("sort", next)
            }, SQLiteDatabase.CONFLICT_IGNORE)
        } else {
            delete("favourite", "profile = ? AND playlist = ? AND channel_id = ?", arrayOf(profile, channel.playlist.value, channel.id))
        }
    }

    /** Deletes a removed profile's favourite channels and reminders. */
    fun removeProfile(profile: String) = writableDatabase.inTransaction {
        listOf("favourite", "reminder").forEach { delete(it, "profile = ?", arrayOf(profile)) }
    }

    fun removePlaylist(playlist: SourceId) = writableDatabase.inTransaction {
        val p = arrayOf(playlist.value)
        listOf("channel_group", "channel", "programme", "programme_staging", "name_match", "group_pref", "channel_pref", "reminder").forEach { delete(it, "playlist = ?", p) }
        delete("favourite", "playlist = ?", p)
    }

    // endregion

    // region Guide

    /** Starts replacing a playlist's guide: add programmes as they arrive, then publish (see [GuideImport]). */
    internal fun startGuide(playlist: SourceId) = GuideImport(CatalogDatabase.AndroidCatalogSql(writableDatabase), playlist.value)

    /** Programmes overlapping [fromMs, toMs) for the given channels, grouped by EPG id. */
    fun programmes(playlist: SourceId, epgIds: Collection<String>, fromMs: Long, toMs: Long): Map<String, List<Programme>> {
        if (epgIds.isEmpty()) return emptyMap()
        val result = HashMap<String, MutableList<Programme>>()
        epgIds.chunked(500).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            val args = arrayOf(playlist.value) + chunk + arrayOf(toMs.toString(), fromMs.toString())
            readableDatabase.rawQuery(
                "SELECT * FROM programme WHERE playlist = ? AND epg_id IN ($placeholders) AND start < ? AND stop > ? ORDER BY start",
                args,
            ).use { c ->
                while (c.moveToNext()) {
                    val p = Programme(
                        channelEpgId = c.str("epg_id")!!,
                        startEpochMs = c.getLong(c.getColumnIndexOrThrow("start")),
                        endEpochMs = c.getLong(c.getColumnIndexOrThrow("stop")),
                        title = c.str("title")!!,
                        description = c.str("description"),
                        category = c.str("category"),
                        episodeLabel = c.str("episode"),
                        icon = c.str("icon"),
                    )
                    result.getOrPut(p.channelEpgId) { ArrayList() } += p
                }
            }
        }
        return result
    }

    /** Channels whose name contains [query] (case-insensitive). */
    fun searchChannels(query: String, limit: Int = 40): List<Channel> = readableDatabase.query(
        "channel_view", null, "hidden = 0 AND name LIKE ? ESCAPE '\\'", arrayOf("%${escapeLike(query)}%"), null, null, "playlist, sort", limit.toString(),
    ).use { c -> c.map(::channel) }

    /** Programmes airing now or later whose title contains [query], soonest first, with their channel. */
    fun searchProgrammes(query: String, nowMs: Long, limit: Int = 40): List<Pair<Channel, Programme>> = readableDatabase.rawQuery(
        """SELECT c.*, p.start AS p_start, p.stop AS p_stop, p.title AS p_title, p.description AS p_desc, p.epg_id AS p_epg
           FROM programme p JOIN channel_view c ON c.playlist = p.playlist AND c.epg_id = p.epg_id
           WHERE c.hidden = 0 AND p.title LIKE ? ESCAPE '\' AND p.stop > ? ORDER BY p.start LIMIT $limit""",
        arrayOf("%${escapeLike(query)}%", nowMs.toString()),
    ).use { c ->
        c.map {
            channel(it) to Programme(
                channelEpgId = it.str("p_epg")!!,
                startEpochMs = it.getLong(it.getColumnIndexOrThrow("p_start")),
                endEpochMs = it.getLong(it.getColumnIndexOrThrow("p_stop")),
                title = it.str("p_title")!!,
                description = it.str("p_desc"),
            )
        }
    }

    private fun escapeLike(text: String) = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    /** Drops programmes that ended before [cutoffMs] (outside every catch-up window). */
    fun pruneGuide(cutoffMs: Long) {
        writableDatabase.delete("programme", "stop < ?", arrayOf(cutoffMs.toString()))
    }

    // endregion

    private fun channel(c: Cursor) = Channel(
        playlist = SourceId(c.str("playlist")!!),
        id = c.str("id")!!,
        number = c.getColumnIndexOrThrow("number").let { if (c.isNull(it)) null else c.getInt(it) },
        name = c.str("name")!!,
        logo = c.str("logo"),
        groupId = c.str("group_id"),
        epgId = c.str("epg_id"),
        catchupDays = c.getInt(c.getColumnIndexOrThrow("catchup_days")),
        url = c.str("url"),
        catchupMode = c.str("catchup_mode"),
        catchupSource = c.str("catchup_source"),
    )

    private fun Cursor.str(column: String): String? = getColumnIndexOrThrow(column).let { if (isNull(it)) null else getString(it) }

    private inline fun <T> Cursor.map(transform: (Cursor) -> T): List<T> {
        val out = ArrayList<T>(count.coerceAtLeast(0))
        while (moveToNext()) out += transform(this)
        return out
    }

    private inline fun SQLiteDatabase.inTransaction(block: SQLiteDatabase.() -> Unit) {
        beginTransaction()
        try {
            block()
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
    }

    private companion object {
        const val VERSION = 5
    }
}

/** The channel tables and the lookups on them, shared with the tests that run them on a desktop SQLite driver. */
internal object IptvSql {
    const val CHANNEL_TABLE = """CREATE TABLE channel (playlist TEXT NOT NULL, id TEXT NOT NULL, number INTEGER, name TEXT NOT NULL,
               logo TEXT, group_id TEXT, epg_id TEXT, catchup_days INTEGER NOT NULL DEFAULT 0, url TEXT,
               catchup_mode TEXT, catchup_source TEXT, sort INTEGER NOT NULL, PRIMARY KEY (playlist, id))"""

    /** v2: favourites belong to a Halko profile. */
    const val FAVOURITE_TABLE = """CREATE TABLE favourite (profile TEXT NOT NULL, playlist TEXT NOT NULL, channel_id TEXT NOT NULL,
            sort INTEGER NOT NULL, PRIMARY KEY (profile, playlist, channel_id))"""

    const val CHANNEL_PREF_TABLE = """CREATE TABLE IF NOT EXISTS channel_pref (playlist TEXT NOT NULL, channel_id TEXT NOT NULL,
               hidden INTEGER NOT NULL DEFAULT 0, name TEXT, number INTEGER, PRIMARY KEY (playlist, channel_id))"""

    const val CHANNEL_VIEW = """CREATE VIEW IF NOT EXISTS channel_view AS
               SELECT c.playlist, c.id, COALESCE(p.number, c.number) AS number, COALESCE(p.name, c.name) AS name,
                      c.name AS original_name, c.number AS original_number, c.logo, c.group_id, c.epg_id, c.catchup_days,
                      c.url, c.catchup_mode, c.catchup_source, c.sort, COALESCE(p.hidden, 0) AS hidden
               FROM channel c LEFT JOIN channel_pref p ON p.playlist = c.playlist AND p.channel_id = c.id"""

    /** A profile's favourite channels in the profile's order, hidden ones left out as in every group. Args: profile. */
    const val FAVOURITES = "SELECT c.* FROM favourite f JOIN channel_view c ON c.playlist = f.playlist AND c.id = f.channel_id " +
        "WHERE f.profile = ? AND c.hidden = 0 ORDER BY f.sort"

    /** One channel, hidden or not (the player opens a channel it is given). Args: playlist, id. */
    const val CHANNEL = "SELECT * FROM channel_view WHERE playlist = ? AND id = ?"

    /** One channel, unless it is hidden: for the lists a viewer picks from. Args: playlist, id. */
    const val VISIBLE_CHANNEL = "$CHANNEL AND hidden = 0"
}
