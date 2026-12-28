package com.github.trunone.gearslipdesktop.status

import android.app.Notification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNotificationsTest {

    private fun qualifies(
        packageName: String = "com.example.chat",
        ownPackage: String = "com.github.trunone.gearslipdesktop",
        category: String? = Notification.CATEGORY_MESSAGE,
        flags: Int = 0,
        priority: Int = Notification.PRIORITY_DEFAULT,
        hasMediaSession: Boolean = false,
        clearable: Boolean = true,
        ongoing: Boolean = false,
    ) = PhoneNotifications.qualifies(
        packageName, ownPackage, category, flags, priority, hasMediaSession, clearable, ongoing,
    )

    @Test
    fun `normal message notifications qualify`() {
        assertTrue(qualifies())
        assertTrue(qualifies(category = null, priority = Notification.PRIORITY_HIGH))
        assertTrue(qualifies(category = Notification.CATEGORY_EMAIL))
        assertTrue(qualifies(category = Notification.CATEGORY_EVENT))
    }

    @Test
    fun `own system ongoing media call and navigation notifications are skipped`() {
        assertFalse(qualifies(packageName = "com.github.trunone.gearslipdesktop"))
        assertFalse(qualifies(packageName = "android"))
        assertFalse(qualifies(packageName = "com.android.systemui"))
        assertFalse(qualifies(ongoing = true))
        assertFalse(qualifies(clearable = false))
        assertFalse(qualifies(flags = Notification.FLAG_ONGOING_EVENT))
        assertFalse(qualifies(flags = Notification.FLAG_FOREGROUND_SERVICE))
        assertFalse(qualifies(flags = Notification.FLAG_GROUP_SUMMARY))
        assertFalse(qualifies(flags = Notification.FLAG_NO_CLEAR))
        assertFalse(qualifies(priority = Notification.PRIORITY_LOW))
        assertFalse(qualifies(priority = Notification.PRIORITY_MIN))
        assertFalse(qualifies(hasMediaSession = true))
        assertFalse(qualifies(category = Notification.CATEGORY_NAVIGATION))
        assertFalse(qualifies(category = Notification.CATEGORY_CALL))
        assertFalse(qualifies(category = Notification.CATEGORY_PROGRESS))
        assertFalse(qualifies(category = Notification.CATEGORY_SERVICE))
        assertFalse(qualifies(category = Notification.CATEGORY_TRANSPORT))
    }

    @Test
    fun `text prefers big text collapses whitespace and keeps title and body`() {
        assertEquals(
            "Alice: See you at 6",
            PhoneNotifications.format("Alice", "Short", "See you\n  at 6", ""),
        )
        assertEquals(
            "Alice: Hello there",
            PhoneNotifications.format("Alice", "Hello there", "", ""),
        )
        assertEquals(
            "Alice: first line second line",
            PhoneNotifications.format("Alice", "", "", "first line second line"),
        )
        assertEquals("Only a title", PhoneNotifications.format("Only a title", "", "", ""))
        assertEquals("Only a body", PhoneNotifications.format("", "  Only   a body ", "", ""))
        assertEquals("Same text", PhoneNotifications.format("Same text", "Same text", "", ""))
        assertNull(PhoneNotifications.format(" ", "\n", "", ""))
    }

    @Test
    fun `long notification text is truncated for the cluster line`() {
        val text = PhoneNotifications.format("Sender", "x".repeat(300), "", "")
        assertEquals(PhoneNotifications.MAX_TEXT_LENGTH, text!!.length)
        assertTrue(text.endsWith("..."))
        assertTrue(text.startsWith("Sender: xxx"))
    }
}
