package com.github.trunone.gearslipdesktop.status

import android.app.Notification
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A new phone notification shown briefly through the car's navigation status channel. */
data class NavAlert(val key: String, val text: String, val atMs: Long)

/**
 * The latest new phone notification worth showing on the car's cluster through the experimental
 * "Notifications on navigation status" option. Only the newest notification is kept, in memory;
 * nothing is stored or sent anywhere else.
 */
object PhoneNotifications {
    internal const val MAX_TEXT_LENGTH = 120

    private val _alert = MutableStateFlow<NavAlert?>(null)
    val alert: StateFlow<NavAlert?> = _alert.asStateFlow()

    /** Records a posted notification if it is the kind the cluster may show as guidance. */
    fun posted(
        ownPackage: String,
        sbn: StatusBarNotification,
        nowMs: Long = SystemClock.elapsedRealtime(),
    ) {
        val n = sbn.notification
        val extras = n.extras
        if (!qualifies(
                packageName = sbn.packageName,
                ownPackage = ownPackage,
                category = n.category,
                flags = n.flags,
                priority = n.priority,
                hasMediaSession = extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true,
                clearable = sbn.isClearable,
                ongoing = sbn.isOngoing,
            )
        ) return
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val lines = extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.joinToString(" ") { it?.toString().orEmpty() }
            .orEmpty()
        val formatted = format(title, text, bigText, lines) ?: return
        val current = _alert.value
        if (current != null && current.key == sbn.key && current.text == formatted) return
        _alert.value = NavAlert(sbn.key, formatted, nowMs)
    }

    fun removed(key: String) {
        if (_alert.value?.key == key) _alert.value = null
    }

    fun clear() {
        _alert.value = null
    }

    internal fun qualifies(
        packageName: String,
        ownPackage: String,
        category: String?,
        flags: Int,
        priority: Int,
        hasMediaSession: Boolean,
        clearable: Boolean,
        ongoing: Boolean,
    ): Boolean {
        if (packageName.isBlank() || packageName == ownPackage) return false
        if (packageName == "android" || packageName == "com.android.systemui") return false
        if (!clearable || ongoing) return false
        val skippedFlags = Notification.FLAG_ONGOING_EVENT or
            Notification.FLAG_FOREGROUND_SERVICE or
            Notification.FLAG_GROUP_SUMMARY or
            Notification.FLAG_NO_CLEAR
        if ((flags and skippedFlags) != 0) return false
        if (hasMediaSession) return false
        if (priority < Notification.PRIORITY_DEFAULT) return false
        if (category in SKIPPED_CATEGORIES) return false
        return true
    }

    /** "Title: message", collapsing whitespace and keeping it short enough for a cluster line. */
    internal fun format(title: String, text: String, bigText: String, lines: String): String? {
        val cleanTitle = clean(title)
        val body = listOf(bigText, text, lines).map(::clean).firstOrNull { it.isNotEmpty() }.orEmpty()
        val full = when {
            cleanTitle.isEmpty() -> body
            body.isEmpty() || body.equals(cleanTitle, ignoreCase = true) -> cleanTitle
            else -> "$cleanTitle: $body"
        }
        if (full.isEmpty()) return null
        return if (full.length <= MAX_TEXT_LENGTH) full else full.take(MAX_TEXT_LENGTH - 3).trimEnd() + "..."
    }

    private fun clean(value: String): String = WHITESPACE.replace(value, " ").trim()

    private val WHITESPACE = Regex("\\s+")
    private val SKIPPED_CATEGORIES = setOf(
        Notification.CATEGORY_NAVIGATION,
        Notification.CATEGORY_CALL,
        Notification.CATEGORY_PROGRESS,
        Notification.CATEGORY_SERVICE,
        Notification.CATEGORY_TRANSPORT,
    )
}
