// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import android.content.Context
import android.database.Cursor
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** The catalogue ([CatalogStore]) in the app's own SQLite database, catalog.db. */
class CatalogDatabase private constructor(private val helper: Helper) : CatalogStore(helper::sql) {
    constructor(context: Context) : this(Helper(context))

    private class Helper(private val context: Context) : SQLiteOpenHelper(context, NAME, null, CatalogSchema.VERSION) {
        @Volatile private var adapter: AndroidCatalogSql? = null
        private var deleted = false

        init {
            // Readers don't wait while a library is written.
            setWriteAheadLoggingEnabled(true)
        }

        fun sql(): CatalogSql {
            // Debug builds time the first open only: timing every call would fill the log.
            val db = if (adapter == null) tv.halko.app.data.diagnostics.StartTiming.timed({ "catalogue: open" }) { open() } else open()
            adapter?.takeIf { it.db === db }?.let { return it }
            return AndroidCatalogSql(db).also { adapter = it }
        }

        /**
         * The database. When it can't be opened for writing (a full disk), it is opened to read only, so screens still
         * work and writes fail until there is room. A damaged file, or one that can't even be read, is replaced with a
         * new one: the catalogue is a copy of what the servers hold, and a file that fails every start would stop the
         * app starting.
         */
        @Synchronized private fun open(): SQLiteDatabase = try {
            writableDatabase
        } catch (e: RuntimeException) {
            if (deleted) throw e
            val damaged = e is android.database.sqlite.SQLiteDatabaseCorruptException ||
                e is android.database.sqlite.SQLiteCantOpenDatabaseException
            val second = if (damaged) null else runCatching { readableDatabase }.getOrNull()
            second ?: run {
                deleted = true
                android.util.Log.w("CatalogRead", "the catalogue would not open; starting it again", e)
                close()
                context.deleteDatabase(NAME)
                writableDatabase
            }
        }

        override fun onCreate(db: SQLiteDatabase) = CatalogSchema.create(AndroidCatalogSql(db))

        /**
         * A scratch table made afresh on each start. If that fails (a full disk), the catalogue still opens; reading a
         * library fails instead, and is tried again later.
         */
        override fun onOpen(db: SQLiteDatabase) {
            if (db.isReadOnly) return
            try {
                tv.halko.app.data.diagnostics.StartTiming.timed({ "catalogue: scratch table" }) { CatalogSchema.opened(AndroidCatalogSql(db)) }
            } catch (e: RuntimeException) {
                android.util.Log.w("CatalogRead", "the scratch table could not be made", e)
            }
        }

        /** The catalog is a cache: after going back to an older build, start it again rather than crash. */
        override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = CatalogSchema.rebuild(AndroidCatalogSql(db))

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
            CatalogSchema.upgradeOrRebuild(AndroidCatalogSql(db), oldVersion) { e ->
                android.util.Log.w("CatalogRead", "upgrade from $oldVersion failed, rebuilding the catalogue", e)
            }
    }

    /** [CatalogSql] on Android's SQLite; the IPTV guide import uses it too. */
    internal class AndroidCatalogSql(val db: SQLiteDatabase) : CatalogSql {
        override fun exec(sql: String, args: List<Any?>) {
            if (args.isEmpty()) db.execSQL(sql) else db.execSQL(sql, args.toTypedArray())
        }

        override fun change(sql: String, args: List<Any?>): Int = db.compileStatement(sql).use { st ->
            args.forEachIndexed { i, v -> DatabaseUtils.bindObjectToProgram(st, i + 1, v) }
            st.executeUpdateDelete()
        }

        override fun <T> query(sql: String, args: List<String>, read: (CatalogSql.Rows) -> T): T =
            db.rawQuery(sql, args.toTypedArray()).use { read(CursorRows(it)) }

        /**
         * One row holding every number, joined with commas, handed over as shared memory rather than a cursor: the
         * query runs once and its order is kept (an ordered subquery under an aggregate is never flattened).
         */
        override fun numbers(sql: String, args: List<String>): LongArray {
            val joined = db.compileStatement("SELECT CAST(group_concat(v) AS BLOB) FROM ($sql)").use { st ->
                args.forEachIndexed { i, v -> st.bindString(i + 1, v) }
                st.simpleQueryForBlobFileDescriptor()
            } ?: return LongArray(0)
            return android.os.ParcelFileDescriptor.AutoCloseInputStream(joined).use { NumberList.read(it.buffered()) }
        }

        override fun <T> transaction(block: () -> T): T {
            db.beginTransaction()
            try {
                val result = block()
                db.setTransactionSuccessful()
                return result
            } finally {
                db.endTransaction()
            }
        }
    }

    private companion object {
        const val NAME = "catalog.db"
    }

    private class CursorRows(private val c: Cursor) : CatalogSql.Rows {
        override val columns: List<String> = c.columnNames.toList()
        override fun next() = c.moveToNext()
        override fun isNull(i: Int) = c.isNull(i)
        override fun string(i: Int): String = c.getString(i)
        override fun long(i: Int) = c.getLong(i)
        override fun double(i: Int) = c.getDouble(i)
    }
}
