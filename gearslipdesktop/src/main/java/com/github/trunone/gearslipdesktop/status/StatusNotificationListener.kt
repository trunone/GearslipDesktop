package com.github.trunone.gearslipdesktop.status

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.github.trunone.gearslipdesktop.AppSettings
import com.github.trunone.gearslipdesktop.GearslipLog

/**
 * The notification access GearslipDesktop asks for: it is the consent Android requires to list
 * active media sessions (for the car's media status channel), to read map apps' navigation
 * notifications (for the car's navigation status channel), and, when the experimental
 * "Notifications on navigation status" option is on, to let [PhoneNotifications] keep the latest
 * new notification in memory for that same channel. Nothing is stored or sent anywhere else.
 */
class StatusNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        val active = runCatching { activeNotifications }.getOrNull().orEmpty().toList()
        PhoneNavigation.seed(this, active)
        // Never replay notifications that were already showing when the listener connected.
        PhoneNotifications.clear()
        GearslipLog.i("status: notification access connected (${active.size} active notifications)")
    }

    override fun onListenerDisconnected() {
        PhoneNavigation.clear()
        PhoneNotifications.clear()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        PhoneNavigation.posted(this, sbn)
        if (AppSettings.navNotificationsEnabled(this)) {
            PhoneNotifications.posted(packageName, sbn)
        } else {
            PhoneNotifications.clear()
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        PhoneNavigation.removed(sbn.key)
        PhoneNotifications.removed(sbn.key)
    }
}
