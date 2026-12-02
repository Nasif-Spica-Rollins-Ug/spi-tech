package com.spitech.abbie

import org.junit.Assert.assertEquals
import org.junit.Test

class AbbieNotificationAnnouncementTest {
    @Test
    fun includesAppSavedSenderAndNotificationType() {
        assertEquals(
            "WhatsApp. From Sarah. message notification.",
            AbbieNotificationAnnouncement.compose("WhatsApp", "Sarah", "message notification")
        )
    }

    @Test
    fun missingSenderUsesUnknown() {
        assertEquals(
            "Gmail. From Unknown. email notification.",
            AbbieNotificationAnnouncement.compose("Gmail", null, "email notification")
        )
    }

    @Test
    fun blankSenderUsesUnknown() {
        assertEquals("Instagram. From Unknown. notification.",
            AbbieNotificationAnnouncement.compose("Instagram", "  ", ""))
    }

    @Test
    fun trimsIdentityAndType() {
        assertEquals("Messages. From Mum. new message.",
            AbbieNotificationAnnouncement.compose(" Messages ", " Mum ", " new message "))
    }
}
