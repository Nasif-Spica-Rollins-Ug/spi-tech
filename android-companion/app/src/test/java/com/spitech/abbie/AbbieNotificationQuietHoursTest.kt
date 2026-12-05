package com.spitech.abbie

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AbbieNotificationQuietHoursTest {
    @Test
    fun handlesQuietHoursThatCrossMidnight() {
        assertTrue(AbbieNotificationQuietHours.isQuiet(23 * 60, 22 * 60, 7 * 60))
        assertTrue(AbbieNotificationQuietHours.isQuiet(6 * 60 + 59, 22 * 60, 7 * 60))
        assertFalse(AbbieNotificationQuietHours.isQuiet(7 * 60, 22 * 60, 7 * 60))
        assertFalse(AbbieNotificationQuietHours.isQuiet(12 * 60, 22 * 60, 7 * 60))
    }

    @Test
    fun handlesQuietHoursWithinSameDay() {
        assertTrue(AbbieNotificationQuietHours.isQuiet(13 * 60, 12 * 60, 14 * 60))
        assertFalse(AbbieNotificationQuietHours.isQuiet(11 * 60, 12 * 60, 14 * 60))
        assertFalse(AbbieNotificationQuietHours.isQuiet(14 * 60, 12 * 60, 14 * 60))
    }

    @Test
    fun equalStartAndEndMeansQuietHoursAreDisabled() {
        assertFalse(AbbieNotificationQuietHours.isQuiet(500, 500, 500))
    }
    @Test
    fun criticalCallsAlarmsAndBatteryHealthBypassQuietHours() {
        assertTrue(AbbieNotificationQuietHours.isCritical("incoming_call"))
        assertTrue(AbbieNotificationQuietHours.isCritical("app_alarm"))
        assertTrue(AbbieNotificationQuietHours.isCritical("battery_health"))
        assertTrue(AbbieNotificationQuietHours.isCritical("battery_critical:5"))
        assertFalse(AbbieNotificationQuietHours.isCritical("app_message"))
        assertFalse(AbbieNotificationQuietHours.isCritical("hourly_greeting"))
    }

}
