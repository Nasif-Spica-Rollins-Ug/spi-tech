package com.spitech.abbie

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AbbieBatteryMilestonesTest {
    @Test
    fun drainingSequenceMatchesRequestedOrder() {
        assertEquals(
            listOf(100, 90, 80, 70, 60, 65, 50, 40, 45, 30, 35, 25, 20, 15, 10, 5, 4, 3, 2, 1),
            AbbieBatteryMilestones.draining
        )
    }

    @Test
    fun chargingSequenceIsExactReverse() {
        assertEquals(AbbieBatteryMilestones.draining.reversed(), AbbieBatteryMilestones.charging)
    }

    @Test
    fun drainingEmitsNonMonotonicMilestonesInRequestedOrder() {
        val start = AbbieBatteryMilestones.initialDrainIndex(70)
        val result = AbbieBatteryMilestones.drainProgress(60, start)
        assertEquals(listOf(60, 65), result.reached)
        assertEquals(start + 2, result.nextIndex)
    }

    @Test
    fun chargingEmitsNonMonotonicMilestonesInReverseOrder() {
        val start = AbbieBatteryMilestones.initialChargeIndex(40)
        val result = AbbieBatteryMilestones.chargeProgress(45, start)
        assertEquals(listOf(45, 40), result.reached)
        assertTrue(result.nextIndex > start)
    }

    @Test
    fun firstObservedFullBatteryCanAnnounceTheHundredPercentDrainMilestone() {
        val start = AbbieBatteryMilestones.initialDrainIndex(100, includeCurrent = true)
        assertEquals(listOf(100), AbbieBatteryMilestones.drainProgress(100, start).reached)
    }

    @Test
    fun firstObservedOnePercentChargingCanAnnounceItsCurrentMilestone() {
        val start = AbbieBatteryMilestones.initialChargeIndex(1, includeCurrent = true)
        assertEquals(listOf(1), AbbieBatteryMilestones.chargeProgress(1, start).reached)
    }

    @Test
    fun criticalDrainCountdownIncludesEveryLastPercent() {
        val start = AbbieBatteryMilestones.draining.indexOf(5)
        val result = AbbieBatteryMilestones.drainProgress(1, start)
        assertEquals(listOf(5, 4, 3, 2, 1), result.reached)
    }
}
