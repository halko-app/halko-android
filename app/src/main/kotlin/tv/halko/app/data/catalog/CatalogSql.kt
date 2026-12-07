// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

/**
 * The little the catalogue asks of SQLite, so the same queries run on Android's SQLite in the app and on a desktop
 * driver in the unit tests. Android binds query values as text only, so [query] takes text; a statement ([exec],
 * [change]) binds numbers as numbers.
 *
 * The oldest Android Halko supports (9) has SQLite 3.22: no UPSERT, window functions, RETURNING or DROP COLUMN.
 */
interface CatalogSql {
    /** Runs one statement that returns no rows. */
    fun exec(sql: String, args: List<Any?> = emptyList())

    /** Runs one INSERT, UPDATE or DELETE and returns how many rows it changed. */
    fun change(sql: String, args: List<Any?> = emptyList()): Int

    fun <T> query(sql: String, args: List<String> = emptyList(), read: (Rows) -> T): T

    /** All of [block] or none of it; transactions may nest, and the outermost one decides. */
    fun <T> transaction(block: () -> T): T

    /** A cursor over a query's rows; columns are counted from 0. */
    interface Rows {
        val columns: List<String>
        fun next(): Boolean
        fun isNull(i: Int): Boolean
        fun string(i: Int): String
        fun long(i: Int): Long
        fun double(i: Int): Double

        fun stringOrNull(i: Int): String? = if (isNull(i)) null else string(i)
        fun longOrNull(i: Int): Long? = if (isNull(i)) null else long(i)
    }
}
