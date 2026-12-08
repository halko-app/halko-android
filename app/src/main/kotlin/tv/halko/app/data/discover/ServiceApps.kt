// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import tv.halko.app.discover.TmdbClient

/**
 * A streaming service's own app: its package on a TV and on a phone (they differ for some services), and its store
 * id when that isn't the package. [tvChecked]: opening it has been tried on a real TV box. Until then the TV shows the
 * service as information only; the phone opens it.
 */
data class ServiceApp(
    /** The service, as [TmdbClient.serviceKey] writes its name. */
    val key: String,
    val tvPackage: String?,
    val phonePackage: String?,
    val storeId: String? = null,
    val tvChecked: Boolean = false,
)

/**
 * The service apps Halko can open ("Watch on <service>"). A service without a row is shown as information only. Each
 * package is named in the manifest's `<queries>`, so Android lets Halko see whether it is installed; nothing else is
 * looked at, and nothing is sent anywhere.
 */
object ServiceApps {
    val TABLE = listOf(
        ServiceApp("netflix", tvPackage = "com.netflix.ninja", phonePackage = "com.netflix.mediaclient", tvChecked = true),
        ServiceApp("amazon prime video", tvPackage = "com.amazon.amazonvideo.livingroom", phonePackage = "com.amazon.avod.thirdpartyclient", tvChecked = true),
        ServiceApp("apple tv", tvPackage = "com.apple.atve.androidtv.appletv", phonePackage = null, tvChecked = true),
        ServiceApp("youtube", tvPackage = "com.google.android.youtube.tv", phonePackage = "com.google.android.youtube", tvChecked = true),
        ServiceApp("foxtel now", tvPackage = "au.com.foxtel.atv", phonePackage = null, tvChecked = true),
        ServiceApp("disney plus", tvPackage = "com.disney.disneyplus", phonePackage = "com.disney.disneyplus"),
        ServiceApp("hbo max", tvPackage = "com.wbd.stream", phonePackage = "com.wbd.stream"),
        ServiceApp("hulu", tvPackage = "com.hulu.livingroomplus", phonePackage = "com.hulu.plus"),
        ServiceApp("paramount plus", tvPackage = "com.cbs.ott", phonePackage = "com.cbs.app"),
        ServiceApp("peacock", tvPackage = "com.peacocktv.peacockandroid", phonePackage = "com.peacocktv.peacockandroid"),
        ServiceApp("crunchyroll", tvPackage = "com.crunchyroll.crunchyroid", phonePackage = "com.crunchyroll.crunchyroid"),
        ServiceApp("tubi tv", tvPackage = "com.tubitv", phonePackage = "com.tubitv"),
        ServiceApp("pluto tv", tvPackage = "tv.pluto.android", phonePackage = "tv.pluto.android"),
    )

    private val byKey = TABLE.associateBy { it.key }

    /** The app for a service by its name as TMDB gives it; plans and old names count as the service. */
    fun forService(name: String): ServiceApp? = byKey[TmdbClient.serviceKey(name)]

    fun packageFor(app: ServiceApp, tv: Boolean): String? = if (tv) app.tvPackage else app.phonePackage

    /** Whether Halko may offer to open [app] on this kind of device: on a TV only once it has been checked there. */
    fun enabledOn(app: ServiceApp?, tv: Boolean): Boolean = when {
        app == null -> false
        tv -> app.tvChecked && app.tvPackage != null
        else -> app.phonePackage != null
    }

    /** What the store page opens: the store id when given, else the device's package. */
    fun storeId(app: ServiceApp, tv: Boolean): String? = app.storeId ?: packageFor(app, tv)

    private fun launchIntent(context: Context, app: ServiceApp, tv: Boolean): Intent? {
        val pkg = packageFor(app, tv) ?: return null
        val pm = context.packageManager
        return if (tv) pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg) else pm.getLaunchIntentForPackage(pkg)
    }

    /** Installed, and something to open: asks Android only, about the packages in the table. */
    fun isInstalled(context: Context, app: ServiceApp, tv: Boolean): Boolean = launchIntent(context, app, tv) != null

    /** Opens the service's app at its home. False when it couldn't be opened. */
    fun launch(context: Context, app: ServiceApp, tv: Boolean): Boolean {
        val intent = launchIntent(context, app, tv) ?: return false
        return start(context, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun storeIntent(app: ServiceApp, tv: Boolean): Intent? =
        storeId(app, tv)?.let { Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$it")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    /** Whether a store can show the app's page here (boxes without Google Play can't). */
    fun canOpenStore(context: Context, app: ServiceApp, tv: Boolean): Boolean =
        storeIntent(app, tv)?.resolveActivity(context.packageManager) != null

    fun openStore(context: Context, app: ServiceApp, tv: Boolean): Boolean = storeIntent(app, tv)?.let { start(context, it) } ?: false

    /** TMDB's where-to-watch page in the browser (phones). */
    fun openPage(context: Context, link: String): Boolean =
        start(context, Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }
}
