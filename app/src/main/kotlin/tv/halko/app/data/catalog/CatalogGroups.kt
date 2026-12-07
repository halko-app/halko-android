// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

/**
 * Numbers each merged title: copies of one type that share an IMDb, TMDB or TVDB id, directly or through other
 * copies, get the same `gid`. A title keeps its number while any of its copies does; when a title splits, one part
 * keeps it and the rest get new ones. Works on plain arrays, about 24 bytes a copy while it runs, and writes only the
 * numbers that change.
 */
internal object CatalogGroups {
    private val ID_COLUMNS = listOf("imdb", "tmdb", "tvdb")

    fun regroup(db: CatalogSql) = db.transaction {
        val n = db.query("SELECT COUNT(*) FROM item") { r -> r.next(); r.long(0).toInt() }
        if (n == 0) return@transaction
        val rowids = LongArray(n)
        val old = IntArray(n)
        var maxGid = 0
        db.query("SELECT rowid, gid FROM item ORDER BY rowid") { r ->
            var i = 0
            while (i < n && r.next()) {
                rowids[i] = r.long(0)
                old[i] = if (r.isNull(1)) 0 else r.long(1).toInt()
                if (old[i] > maxGid) maxGid = old[i]
                i++
            }
        }

        val parent = IntArray(n) { it }
        fun find(i: Int): Int {
            var x = i
            while (parent[x] != x) {
                parent[x] = parent[parent[x]]
                x = parent[x]
            }
            return x
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[maxOf(ra, rb)] = minOf(ra, rb)
        }
        fun indexOf(rowid: Long): Int = java.util.Arrays.binarySearch(rowids, rowid)

        // Each id in turn: rows with the same type and id arrive together through the id's index.
        for (column in ID_COLUMNS) {
            db.query("SELECT type, $column, rowid FROM item WHERE $column IS NOT NULL AND $column != '' AND $column != 0 ORDER BY type, $column") { r ->
                var lastType: String? = null
                var lastValue: String? = null
                var lastIndex = -1
                while (r.next()) {
                    val type = r.string(0)
                    val value = r.string(1)
                    val index = indexOf(r.long(2))
                    if (index < 0) continue
                    if (lastIndex >= 0 && type == lastType && value == lastValue) union(lastIndex, index)
                    lastType = type
                    lastValue = value
                    lastIndex = index
                }
            }
        }

        // The lowest old number among a title's copies is its number, unless another part of a split title took it.
        val best = IntArray(n) { Int.MAX_VALUE }
        for (i in 0 until n) {
            val root = find(i)
            if (old[i] in 1 until best[root]) best[root] = old[i]
        }
        val claimed = java.util.BitSet(maxGid + 1)
        val assigned = IntArray(n)
        for (i in 0 until n) {
            val root = find(i)
            if (assigned[root] == 0) {
                val keep = best[root]
                assigned[root] = if (keep != Int.MAX_VALUE && !claimed[keep]) keep.also { claimed.set(it) } else ++maxGid
            }
            val gid = assigned[root]
            if (gid != old[i]) db.exec("UPDATE item SET gid = ? WHERE rowid = ?", listOf(gid, rowids[i]))
        }
    }
}
