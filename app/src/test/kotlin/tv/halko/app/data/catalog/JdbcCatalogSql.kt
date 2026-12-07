// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet

/**
 * [CatalogSql] on the desktop SQLite driver, for tests only. Query values are bound as text, as Android binds them,
 * so a query that only works with numbers bound as numbers fails here too.
 */
class JdbcCatalogSql(url: String = "jdbc:sqlite::memory:") : CatalogSql, AutoCloseable {
    val connection: Connection = DriverManager.getConnection(url)
    private var depth = 0
    private var failed = false
    /** Statements run, in order, for tests that check what a step sends. */
    val sent = ArrayList<String>()

    override fun exec(sql: String, args: List<Any?>) {
        sent += sql
        unchecked { prepare(sql, args).use { it.execute() } }
    }

    override fun change(sql: String, args: List<Any?>): Int {
        sent += sql
        return unchecked { prepare(sql, args).use { it.executeUpdate() } }
    }

    override fun <T> query(sql: String, args: List<String>, read: (CatalogSql.Rows) -> T): T {
        sent += sql
        return unchecked { prepare(sql, args).use { st -> st.executeQuery().use { rs -> read(Rows(rs)) } } }
    }

    /** As the app reads it: one joined value, so tests see whether the order survives the join. */
    override fun numbers(sql: String, args: List<String>): LongArray =
        query("SELECT CAST(group_concat(v) AS BLOB) FROM ($sql)", args) { r ->
            if (!r.next() || r.isNull(0)) LongArray(0) else NumberList.read(r.string(0).byteInputStream())
        }

    private inline fun <T> unchecked(block: () -> T): T = try {
        block()
    } catch (e: java.sql.SQLException) {
        throw Failure(e)
    }

    override fun <T> transaction(block: () -> T): T {
        if (depth == 0) {
            connection.autoCommit = false
            failed = false
        }
        depth++
        try {
            return block()
        } catch (e: Throwable) {
            failed = true
            throw e
        } finally {
            depth--
            if (depth == 0) {
                if (failed) connection.rollback() else connection.commit()
                connection.autoCommit = true
            }
        }
    }

    /** Android's SQLite errors are unchecked; the driver's are wrapped to match. */
    class Failure(cause: java.sql.SQLException) : RuntimeException(cause.message, cause)

    private fun prepare(sql: String, args: List<Any?>): PreparedStatement {
        val st = try {
            connection.prepareStatement(sql)
        } catch (e: java.sql.SQLException) {
            throw Failure(e)
        }
        args.forEachIndexed { i, v ->
            when (v) {
                null -> st.setNull(i + 1, java.sql.Types.NULL)
                is Int -> st.setLong(i + 1, v.toLong())
                is Long -> st.setLong(i + 1, v)
                is Double -> st.setDouble(i + 1, v)
                is Float -> st.setDouble(i + 1, v.toDouble())
                is Boolean -> st.setLong(i + 1, if (v) 1 else 0)
                else -> st.setString(i + 1, v.toString())
            }
        }
        return st
    }

    override fun close() = connection.close()

    private class Rows(private val rs: ResultSet) : CatalogSql.Rows {
        override val columns: List<String> = (1..rs.metaData.columnCount).map { rs.metaData.getColumnLabel(it) }
        override fun next() = rs.next()
        override fun isNull(i: Int) = rs.getObject(i + 1) == null
        override fun string(i: Int): String = rs.getString(i + 1)
        override fun long(i: Int) = rs.getLong(i + 1)
        override fun double(i: Int) = rs.getDouble(i + 1)
    }
}
