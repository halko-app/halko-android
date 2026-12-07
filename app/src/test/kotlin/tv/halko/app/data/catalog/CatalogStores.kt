// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

/** Catalogues for tests, on [JdbcCatalogSql]. */
object CatalogStores {
    /** A new, empty catalogue, opened as the app opens it. */
    fun fresh(sql: JdbcCatalogSql): CatalogStore {
        CatalogSchema.create(sql)
        CatalogSchema.opened(sql)
        return CatalogStore { sql }
    }
}
