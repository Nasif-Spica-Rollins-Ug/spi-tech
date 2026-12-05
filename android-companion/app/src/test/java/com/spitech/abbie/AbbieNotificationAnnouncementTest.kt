package com.spitech.abbie

import org.junit.Assert.assertEquals
import org.junit.Test

class AbbieNotificationAnnouncementTest {
    @Test
    fun announcesAppNameAndNotificationTypeOnly() {
        assertEquals(
            "WhatsApp. message notification.",
            AbbieNotificationAnnouncement.compose("WhatsApp", "message notification")
        )
    }

    @Test
    fun blankAppAndTypeUseSafeDefaults() {
        assertEquals(
            "An app. notification.",
            AbbieNotificationAnnouncement.compose("  ", "")
        )
    }

    @Test
    fun trimsAppNameAndNotificationType() {
        assertEquals(
            "Messages. new message.",
            AbbieNotificationAnnouncement.compose(" Messages ", " new message ")
        )
    }
}
