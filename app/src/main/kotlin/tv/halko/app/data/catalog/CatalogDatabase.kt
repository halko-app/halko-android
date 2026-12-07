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

    private class Helper(context: Context) : SQLiteOpenHelper(context, "catalog.db", null, CatalogSchema.VERSION) {
        @Volatile private var adapter: AndroidCatalogSql? = null

        fun sql(): CatalogSql {
            val db = writableDatabase
            adapter?.takeIf { it.db === db }?.let { return it }
            return AndroidCatalogSql(db).also { adapter = it }
        }

        override fun onCreate(db: SQLiteDatabase) = CatalogSchema.create(AndroidCatalogSql(db))

        override fun onOpen(db: SQLiteDatabase) {
            if (!db.isReadOnly) CatalogSchema.opened(AndroidCatalogSql(db))
        }

        /** The catalog is a cache: after going back to an older build, start it again rather than crash. */
        override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = CatalogSchema.rebuild(AndroidCatalogSql(db))

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
            CatalogSchema.upgradeOrRebuild(AndroidCatalogSql(db), oldVersion) { e ->
                android.util.Log.w("CatalogRead", "upgrade from $oldVersion failed, rebuilding the catalogue", e)
            }
    }

    private class AndroidCatalogSql(val db: SQLiteDatabase) : CatalogSql {
        override fun exec(sql: String, args: List<Any?>) {
            if (args.isEmpty()) db.execSQL(sql) else db.execSQL(sql, args.toTypedArray())
        }

        override fun change(sql: String, args: List<Any?>): Int = db.compileStatement(sql).use { st ->
            args.forEachIndexed { i, v -> DatabaseUtils.bindObjectToProgram(st, i + 1, v) }
            st.executeUpdateDelete()
        }

        override fun <T> query(sql: String, args: List<String>, read: (CatalogSql.Rows) -> T): T =
            db.rawQuery(sql, args.toTypedArray()).use { read(CursorRows(it)) }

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

    private class CursorRows(private val c: Cursor) : CatalogSql.Rows {
        override val columns: List<String> = c.columnNames.toList()
        override fun next() = c.moveToNext()
        override fun isNull(i: Int) = c.isNull(i)
        override fun string(i: Int): String = c.getString(i)
        override fun long(i: Int) = c.getLong(i)
        override fun double(i: Int) = c.getDouble(i)
    }
}
