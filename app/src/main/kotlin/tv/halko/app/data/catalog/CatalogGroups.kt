// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

/**
 * Numbers each merged title: copies of one type that share an IMDb, TMDB or TVDB id, directly or through other
 * copies, get the same `gid`. A title keeps its number while any of its copies does; when a title splits, one part
 * keeps it and the rest get new ones. Copies written since the last regroup carry a number of their own below 1
 * (minus their row id) and stand alone until then. Copies with no number at all are kept from before an upgrade and
 * left to [CatalogStore.fill], which works out their other values first.
 *
 * Works on plain arrays, about 24 bytes a copy while it runs, reads in pages ordered by a key (Android runs a query
 * again from its start for every window of rows a cursor fills, so one long query costs far more than its rows), and
 * writes only the numbers that change, [page] at a time. Run it with the catalogue's writers held off; if it is
 * stopped part-way, running it again finishes the job.
 */
internal object CatalogGroups {
    private val ID_COLUMNS = listOf("imdb", "tmdb", "tvdb")
    const val PAGE = 20_000

    class Groups(size: Int) {
        private val parent = IntArray(size) { it }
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
    }

    fun regroup(db: CatalogSql, page: Int = PAGE) {
        val n = db.query("SELECT COUNT(*) FROM item WHERE gid IS NOT NULL") { r -> r.next(); r.long(0).toInt() }
        if (n == 0) return
        val rowids = LongArray(n)
        val old = IntArray(n)
        var maxGid = 0
        var read = 0
        while (read < n) {
            val before = read
            db.query("SELECT rowid, gid FROM item WHERE rowid > ? AND gid IS NOT NULL ORDER BY rowid LIMIT $page", listOf((if (read == 0) Long.MIN_VALUE else rowids[read - 1]).toString())) { r ->
                while (read < n && r.next()) {
                    rowids[read] = r.long(0)
                    old[read] = if (r.isNull(1)) 0 else r.long(1).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
                    if (old[read] > maxGid) maxGid = old[read]
                    read++
                }
            }
            if (read == before) break
        }

        val groups = Groups(read)
        fun indexOf(rowid: Long): Int = java.util.Arrays.binarySearch(rowids, 0, read, rowid)

        val types = db.query("SELECT DISTINCT type FROM item") { r -> buildList { while (r.next()) add(r.string(0)) } }
        for (type in types) for (column in ID_COLUMNS) {
            sameValues(db, type, column, page) { members ->
                // Copies the fill hasn't reached aren't numbered here; the rest are still linked.
                var first = -1
                for (rowid in members) {
                    val i = indexOf(rowid)
                    if (i < 0) continue
                    if (first < 0) first = i else groups.union(first, i)
                }
            }
        }

        // The lowest old number among a title's copies is its number, unless another part of a split title took it.
        val best = IntArray(read) { Int.MAX_VALUE }
        for (i in 0 until read) {
            val root = groups.find(i)
            if (old[i] in 1 until best[root]) best[root] = old[i]
        }
        val claimed = java.util.BitSet(maxGid + 1)
        val assigned = IntArray(read)
        val changes = ArrayList<Pair<Int, Long>>()
        for (i in 0 until read) {
            val root = groups.find(i)
            if (assigned[root] == 0) {
                val keep = best[root]
                assigned[root] = if (keep != Int.MAX_VALUE && !claimed[keep]) keep.also { claimed.set(it) } else ++maxGid
            }
            if (assigned[root] != old[i]) changes += assigned[root] to rowids[i]
            if (changes.size >= page) write(db, changes)
        }
        write(db, changes)
    }

    private fun write(db: CatalogSql, changes: MutableList<Pair<Int, Long>>) {
        if (changes.isEmpty()) return
        db.transaction { for ((gid, rowid) in changes) db.exec("UPDATE item SET gid = ? WHERE rowid = ?", listOf(gid, rowid)) }
        changes.clear()
    }

    /**
     * Calls [each] with the row ids of every set of [type] rows sharing a value of [column] (two or more), reading
     * [page] rows at a time through the column's index.
     */
    private fun sameValues(db: CatalogSql, type: String, column: String, page: Int, each: (LongArray) -> Unit) {
        val valid = "$column IS NOT NULL AND $column != '' AND $column != 0"
        var after: String? = null
        while (true) {
            val rows = db.query(
                "SELECT $column, rowid FROM item WHERE type = ? AND $valid${if (after != null) " AND $column > ?" else ""} ORDER BY $column LIMIT $page",
                listOfNotNull(type, after),
            ) { r -> buildList { while (r.next()) add(r.string(0) to r.long(1)) } }
            if (rows.isEmpty()) return
            val full = rows.size == page
            val last = rows.last().first
            // A full page may end part-way through a value's rows: those wait for the next page, unless the page is
            // that one value, which is then read on its own.
            val done = if (!full) rows else rows.filter { it.first != last }
            if (done.isEmpty()) {
                val all = db.query("SELECT rowid FROM item WHERE type = ? AND $column = ?", listOf(type, last)) { r ->
                    buildList { while (r.next()) add(r.long(0)) }
                }
                if (all.size > 1) each(all.toLongArray())
                after = last
                continue
            }
            var start = 0
            for (i in 1..done.size) {
                if (i == done.size || done[i].first != done[start].first) {
                    if (i - start > 1) each(LongArray(i - start) { done[start + it].second })
                    start = i
                }
            }
            if (!full) return
            after = done.last().first
        }
    }
}
