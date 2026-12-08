// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.watchlist

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import tv.halko.app.MainActivity

/**
 * The phone's system notification for watchlist titles that came out or reached a server. Posted only when the profile
 * turned it on and Android allows it; tapping it opens the server's copy or the title's page (one title) or the watchlist
 * (several).
 */
class OutNotifications(private val context: Context) {
    /** Whether Android will show Halko's notifications now (the permission on Android 13 and later, and not turned off). */
    fun allowed(): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Posts [note]; false when it can't be shown. */
    fun post(note: WatchlistNotes.Note): Boolean {
        val titles = note.titles
        val text = note.text
        if (!allowed()) return false
        return runCatching {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return false
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Watchlist", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "When a title on your watchlist comes out or reaches your server"
                },
            )
            val single = titles.singleOrNull()
            val link = if (note.opens != null) {
                tv.halko.app.tv.WatchNextPublisher.deepLink(note.opens)
            } else if (single?.tmdb != null) {
                tv.halko.app.tv.WatchNextPublisher.titleLink(single.type, single.tmdb)
            } else {
                android.net.Uri.parse(WATCHLIST_LINK)
            }
            val open = PendingIntent.getActivity(
                context,
                if (note.arrived) 1 else 0,
                Intent(Intent.ACTION_VIEW, link, context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val notification = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(tv.halko.app.R.drawable.ic_launcher_monochrome)
                .setContentTitle(
                    when {
                        note.arrived && titles.size == 1 -> "Ready to watch"
                        note.arrived -> "${titles.size} titles ready to watch"
                        titles.size == 1 -> "Out now"
                        else -> "${titles.size} titles out now"
                    },
                )
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
                .build()
            // Its own number for each kind, so one doesn't replace the other.
            manager.notify(if (note.arrived) ARRIVED_ID else NOTIFICATION_ID, notification)
            true
        }.getOrDefault(false)
    }

    companion object {
        private const val CHANNEL = "watchlist"
        private const val NOTIFICATION_ID = 4301
        private const val ARRIVED_ID = 4302
        /** Opens the watchlist page. */
        const val WATCHLIST_LINK = "halko://watchlist"
    }
}
