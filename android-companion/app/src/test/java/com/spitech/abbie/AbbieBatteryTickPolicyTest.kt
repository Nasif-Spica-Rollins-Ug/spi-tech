package com.spitech.abbie

import org.junit.Assert.assertEquals
import org.junit.Test

class AbbieBatteryTickPolicyTest {
    @Test
    fun playsOneTickForEachSinglePercentChange() {
        assertEquals(1, AbbieBatteryTickPolicy.count(60, 61))
        assertEquals(1, AbbieBatteryTickPolicy.count(61, 60))
    }

    @Test
    fun capsLargeMissedJumpsToAvoidAFlurryOfTicks() {
        assertEquals(3, AbbieBatteryTickPolicy.count(60, 65))
        assertEquals(3, AbbieBatteryTickPolicy.count(65, 60))
    }

    @Test
    fun doesNotTickForInitialOrInvalidReadings() {
        assertEquals(0, AbbieBatteryTickPolicy.count(-1, 60))
        assertEquals(0, AbbieBatteryTickPolicy.count(101, 60))
        assertEquals(0, AbbieBatteryTickPolicy.count(60, 60))
    }
}
