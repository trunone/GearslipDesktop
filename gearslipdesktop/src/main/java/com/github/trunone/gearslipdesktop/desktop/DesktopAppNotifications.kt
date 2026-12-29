package com.github.trunone.gearslipdesktop.desktop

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
import com.github.trunone.gearslipdesktop.GearslipActivity
import com.github.trunone.gearslipdesktop.GearslipLog
import com.github.trunone.gearslipdesktop.R
import com.github.trunone.gearslipdesktop.car.DesktopAppsLayout
import com.github.trunone.gearslipdesktop.car.DesktopStart
import com.github.trunone.gearslipdesktop.ui.startAppLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Ongoing shortcut notification(s) shown on the phone while the car is connected in Desktop mode
 * with Apps selected: one for the full-screen app, or two (left and right) in Split screen.
 * Tapping one brings GearslipDesktop forward on the matching Choose app page.
 */
object DesktopAppNotifications {
    const val ACTION_OPEN_APP_PICKER = "com.github.trunone.gearslipdesktop.action.OPEN_DESKTOP_APP_PICKER"
    const val EXTRA_APP_SLOT = "desktop_app_slot"

    private const val CHANNEL_ID = "desktop_app_shortcuts"
    private const val ID_PRIMARY = 5201
    private const val ID_SECONDARY = 5202

    suspend fun update(
        context: Context,
        connected: Boolean,
        start: DesktopStart,
        appsMode: Boolean,
        layout: DesktopAppsLayout,
        primary: String?,
        secondary: String?,
    ) {
        val app = context.applicationContext
        val shortcuts = desktopAppShortcuts(connected, start, appsMode, layout, primary, secondary)
        if (shortcuts.isEmpty() || !canNotify(app)) {
            cancel(app)
            return
        }
        val manager = app.getSystemService(NotificationManager::class.java)
        ensureChannel(app, manager)
        val labels = withContext(Dispatchers.IO) { shortcuts.map { startAppLabel(app, it.component) } }
        val first = shortcuts.first()
        post(app, ID_PRIMARY, first, labels[0])
        val second = shortcuts.getOrNull(1)
        if (second != null) {
            post(app, ID_SECONDARY, second, labels[1])
        } else {
            NotificationManagerCompat.from(app).cancel(ID_SECONDARY)
        }
    }

    fun cancel(context: Context) {
        val manager = NotificationManagerCompat.from(context.applicationContext)
        manager.cancel(ID_PRIMARY)
        manager.cancel(ID_SECONDARY)
    }

    private fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannel(context: Context, manager: NotificationManager) {
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.desktop_app_notif_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.desktop_app_notif_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun post(context: Context, id: Int, shortcut: DesktopAppShortcut, label: String?) {
        val title = context.getString(
            when (shortcut.slot) {
                DesktopAppSlot.FULL -> R.string.desktop_app_notif_full_title
                DesktopAppSlot.LEFT -> R.string.desktop_app_notif_left_title
                DesktopAppSlot.RIGHT -> R.string.desktop_app_notif_right_title
            },
        )
        val text = when {
            shortcut.component == null -> context.getString(R.string.desktop_app_notif_none)
            label != null -> context.getString(R.string.desktop_app_notif_current, label)
            else -> context.getString(R.string.desktop_app_notif_unavailable)
        }
        val open = PendingIntent.getActivity(
            context,
            id,
            Intent(context, GearslipActivity::class.java)
                .setAction(ACTION_OPEN_APP_PICKER)
                .putExtra(EXTRA_APP_SLOT, shortcut.slot.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_menu_edit, context.getString(R.string.desktop_app_notif_action), open)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
            .onFailure { GearslipLog.w("desktop apps: could not post shortcut notification (${it.message})") }
    }
}
