package com.spitech.abbie

import org.junit.Assert.assertEquals
import org.junit.Test

class AbbieNotificationAnnouncementTest {
    @Test
    fun announcesAppNameAndNotificationTypeWithoutSender() {
        assertEquals(
            "WhatsApp. message notification.",
            AbbieNotificationAnnouncement.compose("WhatsApp", "Sarah", "message notification")
        )
    }

    @Test
    fun missingSenderDoesNotInventUnknown() {
        assertEquals(
            "Gmail. email notification.",
            AbbieNotificationAnnouncement.compose("Gmail", null, "email notification")
        )
    }

    @Test
    fun blankSenderAndTypeUseSimpleNotificationLabel() {
        assertEquals("Instagram. notification.",
            AbbieNotificationAnnouncement.compose("Instagram", "  ", ""))
    }

    @Test
    fun trimsAppNameAndNotificationType() {
        assertEquals("Messages. new message.",
            AbbieNotificationAnnouncement.compose(" Messages ", " Mum ", " new message "))
    }
}
