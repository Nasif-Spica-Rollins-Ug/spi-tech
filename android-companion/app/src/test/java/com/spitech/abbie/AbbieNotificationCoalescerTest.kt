package com.spitech.abbie

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AbbieNotificationCoalescerTest {
    @Test
    fun suppressesRapidNotificationsFromTheSameAppCategory() {
        val coalescer = AbbieNotificationCoalescer()
        assertTrue(coalescer.shouldAnnounce("row-1", "chat|message", 1_000L))
        assertFalse(coalescer.shouldAnnounce("row-2", "chat|message", 2_000L))
        assertTrue(coalescer.shouldAnnounce("row-3", "chat|message", 16_001L))
    }

    @Test
    fun suppressesUpdatesToTheSameNotificationForOneMinute() {
        val coalescer = AbbieNotificationCoalescer()
        assertTrue(coalescer.shouldAnnounce("row-1", "mail|email", 1_000L))
        assertFalse(coalescer.shouldAnnounce("row-1", "mail|email", 10_000L))
        assertTrue(coalescer.shouldAnnounce("row-1", "mail|email", 61_001L))
    }

    @Test
    fun removedNotificationCanBeAnnouncedAgain() {
        val coalescer = AbbieNotificationCoalescer()
        assertTrue(coalescer.shouldAnnounce("row-1", "mail|email", 1_000L))
        coalescer.remove("row-1")
        assertTrue(coalescer.shouldAnnounce("row-1", "mail|email", 16_001L))
    }
    @Test
    fun respectsConfiguredRepeatWindow() {
        val coalescer = AbbieNotificationCoalescer()
        assertTrue(coalescer.shouldAnnounce("row-1", "social|social", 1_000L, 5_000L))
        assertFalse(coalescer.shouldAnnounce("row-2", "social|social", 5_999L, 5_000L))
        assertTrue(coalescer.shouldAnnounce("row-3", "social|social", 6_000L, 5_000L))
    }
}
