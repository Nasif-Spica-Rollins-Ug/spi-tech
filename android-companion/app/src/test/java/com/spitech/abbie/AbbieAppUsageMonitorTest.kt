package com.spitech.abbie

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AbbieAppUsageMonitorTest {
    @Test
    fun backgroundMobileDataThresholdIgnoresSmallUsage() {
        assertFalse(AbbieAppUsageMonitor.isHighBackgroundUsage(0L))
        assertFalse(AbbieAppUsageMonitor.isHighBackgroundUsage(AbbieAppUsageMonitor.MIN_BACKGROUND_MOBILE_BYTES - 1L))
    }

    @Test
    fun backgroundMobileDataThresholdAcceptsHighUsage() {
        assertTrue(AbbieAppUsageMonitor.isHighBackgroundUsage(AbbieAppUsageMonitor.MIN_BACKGROUND_MOBILE_BYTES))
        assertTrue(AbbieAppUsageMonitor.isHighBackgroundUsage(AbbieAppUsageMonitor.MIN_BACKGROUND_MOBILE_BYTES + 1L))
    }

    @Test
    fun alertCooldownPreventsRepeatedAnnouncements() {
        val last = 1_000_000L
        assertFalse(AbbieAppUsageMonitor.shouldAnnounce(last, last + AbbieAppUsageMonitor.ALERT_COOLDOWN_MILLIS - 1L))
        assertTrue(AbbieAppUsageMonitor.shouldAnnounce(last, last + AbbieAppUsageMonitor.ALERT_COOLDOWN_MILLIS))
        assertTrue(AbbieAppUsageMonitor.shouldAnnounce(0L, last))
    }
}
