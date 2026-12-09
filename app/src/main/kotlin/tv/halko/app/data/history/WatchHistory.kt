// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.history

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

/** What's playing right now, for the web dashboard. */
@Serializable
data class NowPlaying(
    val kind: String,
    val title: String,
    val subtitle: String? = null,
    val positionMs: Long = 0,
    val durationMs: Long? = null,
    val startedAtEpochMs: Long,
    val image: String? = null,
)

@Serializable
data class PlayRecord(
    val kind: String,
    val title: String,
    val subtitle: String?,
    val startedAtEpochMs: Long,
    val watchedMs: Long,
)

@Serializable
data class TitleCount(val title: String, val minutes: Long, val plays: Int)

@Serializable
data class DayTotal(val day: String, val mediaMinutes: Long, val liveMinutes: Long)

@Serializable
data class WatchStats(
    val totalMinutes7d: Long,
    val totalMinutes30d: Long,
    val mediaMinutes30d: Long,
    val liveMinutes30d: Long,
    val days: List<DayTotal>,
    val topTitles: List<TitleCount>,
    val topChannels: List<TitleCount>,
)

/**
 * Local watch history, per profile: every playback session of a title or live channel with the
 * time actually watched. Feeds the web dashboard's history and statistics. Blocking; use off-main.
 */
class WatchHistory(context: Context) : SQLiteOpenHelper(context, "history.db", null, 1) {

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    fun setNowPlaying(value: NowPlaying?) {
        _nowPlaying.value = value
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE play (id INTEGER PRIMARY KEY AUTOINCREMENT, profile TEXT NOT NULL, kind TEXT NOT NULL,
               title TEXT NOT NULL, subtitle TEXT, started_at INTEGER NOT NULL, watched_ms INTEGER NOT NULL)""",
        )
        db.execSQL("CREATE INDEX play_profile_time ON play (profile, started_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** Records a session; anything under 30 seconds is channel surfing and isn't kept. */
    fun record(profile: String, kind: String, title: String, subtitle: String?, startedAt: Long, watchedMs: Long) {
        if (watchedMs < MIN_WATCH_MS) return
        // Opening the file throws when it can't be written (a full disk); losing one entry is better than closing.
        try {
            writableDatabase.insert("play", null, ContentValues().apply {
                put("profile", profile); put("kind", kind); put("title", title); put("subtitle", subtitle)
                put("started_at", startedAt); put("watched_ms", watchedMs)
            })
        } catch (e: android.database.SQLException) {
            android.util.Log.w("WatchHistory", "couldn't record a session", e)
        }
    }

    /** Deletes a removed profile's history; other profiles' stays. */
    fun forget(profile: String) {
        writableDatabase.delete("play", "profile = ?", arrayOf(profile))
    }

    /** Deletes the history of every profile not in [profiles]; nothing when it's empty. */
    fun keepOnly(profiles: Set<String>) {
        if (profiles.isEmpty()) return
        writableDatabase.delete("play", "profile NOT IN (${profiles.joinToString { "?" }})", profiles.toTypedArray())
    }

    fun recent(profile: String, limit: Int = 50): List<PlayRecord> = readableDatabase.rawQuery(
        "SELECT kind, title, subtitle, started_at, watched_ms FROM play WHERE profile = ? ORDER BY started_at DESC LIMIT $limit",
        arrayOf(profile),
    ).use { c ->
        buildList { while (c.moveToNext()) add(PlayRecord(c.getString(0), c.getString(1), c.getString(2), c.getLong(3), c.getLong(4))) }
    }

    fun stats(profile: String, now: Long = System.currentTimeMillis()): WatchStats {
        val db = readableDatabase
        fun minutes(sql: String, vararg args: String): Long =
            db.rawQuery(sql, arrayOf(profile, *args)).use { c -> if (c.moveToFirst()) c.getLong(0) / 60_000 else 0 }
        val d7 = (now - 7 * DAY).toString()
        val d30 = (now - 30 * DAY).toString()
        val days = db.rawQuery(
            """SELECT strftime('%Y-%m-%d', started_at / 1000, 'unixepoch', 'localtime') AS day,
                      SUM(CASE WHEN kind = 'media' THEN watched_ms ELSE 0 END),
                      SUM(CASE WHEN kind = 'live' THEN watched_ms ELSE 0 END)
               FROM play WHERE profile = ? AND started_at >= ? GROUP BY day ORDER BY day""",
            arrayOf(profile, (now - 14 * DAY).toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(DayTotal(c.getString(0), c.getLong(1) / 60_000, c.getLong(2) / 60_000)) } }
        fun top(kind: String) = db.rawQuery(
            """SELECT COALESCE(subtitle, title) AS name, SUM(watched_ms), COUNT(*) FROM play
               WHERE profile = ? AND kind = ? AND started_at >= ? GROUP BY name ORDER BY 2 DESC LIMIT 8""",
            arrayOf(profile, kind, d30),
        ).use { c -> buildList { while (c.moveToNext()) add(TitleCount(c.getString(0), c.getLong(1) / 60_000, c.getInt(2))) } }
        return WatchStats(
            totalMinutes7d = minutes("SELECT COALESCE(SUM(watched_ms), 0) FROM play WHERE profile = ? AND started_at >= ?", d7),
            totalMinutes30d = minutes("SELECT COALESCE(SUM(watched_ms), 0) FROM play WHERE profile = ? AND started_at >= ?", d30),
            mediaMinutes30d = minutes("SELECT COALESCE(SUM(watched_ms), 0) FROM play WHERE profile = ? AND kind = 'media' AND started_at >= ?", d30),
            liveMinutes30d = minutes("SELECT COALESCE(SUM(watched_ms), 0) FROM play WHERE profile = ? AND kind = 'live' AND started_at >= ?", d30),
            days = days,
            topTitles = top(KIND_MEDIA),
            topChannels = top(KIND_LIVE),
        )
    }

    companion object {
        const val KIND_MEDIA = "media"
        const val KIND_LIVE = "live"
        private const val MIN_WATCH_MS = 30_000L
        private const val DAY = 24 * 60 * 60 * 1000L
    }
}
