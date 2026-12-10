// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import android.content.Context
import android.os.Build
import android.provider.Settings
import java.util.UUID
import tv.halko.app.core.model.SourceId
import tv.halko.app.isTelevision
import tv.halko.app.provider.HostContext

class AndroidHostContext(
    context: Context,
    private val onUpdateSecrets: suspend (SourceId, Map<String, String>) -> Unit,
    private val catalogLookup: (suspend (SourceId, tv.halko.app.core.model.MediaType, tv.halko.app.core.model.ExternalIds) -> tv.halko.app.core.model.MediaRef?)? = null,
    private val addressInUse: (String) -> String = { it },
) : HostContext {

    override fun addressInUse(url: String): String = addressInUse.invoke(url)

    override val clientId: String = installId(context)

    override val appVersion: String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull() ?: "0"

    override val isTelevision: Boolean = context.isTelevision()

    override val deviceName: String = DeviceNames.friendly(
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME),
        Build.MODEL,
        isTelevision,
    )

    override val screenWidthPx: Int =
        context.resources.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) }.takeIf { it > 0 } ?: 1920

    override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) =
        onUpdateSecrets(source, values)

    override suspend fun findInCatalog(
        source: SourceId,
        type: tv.halko.app.core.model.MediaType,
        ids: tv.halko.app.core.model.ExternalIds,
    ): tv.halko.app.core.model.MediaRef? = if (ids.isEmpty) null else catalogLookup?.invoke(source, type, ids)

    private companion object {
        /** Random per-install id; servers use it to recognise this device across sessions. */
        fun installId(context: Context): String {
            val prefs = context.getSharedPreferences("halko_device", Context.MODE_PRIVATE)
            prefs.getString("client_id", null)?.let { return it }
            val id = UUID.randomUUID().toString()
            prefs.edit().putString("client_id", id).apply()
            return id
        }
    }
}
