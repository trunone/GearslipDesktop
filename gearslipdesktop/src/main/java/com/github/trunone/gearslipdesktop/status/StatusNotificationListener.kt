package com.github.trunone.gearslipdesktop.status

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.github.trunone.gearslipdesktop.GearslipLog

/**
 * The notification access GearslipDesktop asks for: it is the consent Android requires to list
 * active media sessions (for the car's media status channel) and to read map apps' navigation
 * notifications (for the car's navigation status channel). Notifications themselves are not
 * mirrored, stored or sent anywhere.
 */
class StatusNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        val active = runCatching { activeNotifications }.getOrNull().orEmpty().toList()
        PhoneNavigation.seed(this, active)
        GearslipLog.i("status: notification access connected (${active.size} active notifications)")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        PhoneNavigation.clear()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        PhoneNavigation.posted(this, sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        PhoneNavigation.removed(sbn.key)
    }
}
