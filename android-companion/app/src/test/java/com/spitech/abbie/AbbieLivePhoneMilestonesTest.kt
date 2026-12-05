package com.spitech.abbie

import org.junit.Assert.assertEquals
import org.junit.Test

class AbbieLivePhoneMilestonesTest {
    @Test
    fun drainingMilestonesIncludeSixtyFiveBeforeSixty() {
        assertEquals(
            listOf(100, 90, 80, 70, 65, 60, 50, 45, 40, 35, 30, 25, 20, 15, 10, 5, 4, 3, 2, 1),
            AbbieBatteryMilestones.draining
        )
    }

    @Test
    fun chargingSequenceIsExactReverseOfDrainingSequence() {
        assertEquals(AbbieBatteryMilestones.draining.reversed(), AbbieBatteryMilestones.charging)
    }

    @Test
    fun startupDoesNotReplayAlreadyPassedMilestones() {
        val drainIndex = AbbieBatteryMilestones.initialDrainIndex(100)
        val chargeIndex = AbbieBatteryMilestones.initialChargeIndex(100)
        assertEquals(emptyList<Int>(), AbbieBatteryMilestones.drainProgress(99, drainIndex).reached)
        assertEquals(emptyList<Int>(), AbbieBatteryMilestones.chargeProgress(100, chargeIndex).reached)
    }

    @Test
    fun fallingBatteryPreservesEveryCrossedMilestoneInDescendingOrder() {
        val start = AbbieBatteryMilestones.initialDrainIndex(100)
        val progress = AbbieBatteryMilestones.drainProgress(59, start)
        assertEquals(listOf(90, 80, 70, 65, 60), progress.reached)
    }

    @Test
    fun chargingBatteryPreservesEveryCrossedMilestoneInAscendingOrder() {
        val start = AbbieBatteryMilestones.initialChargeIndex(0)
        val progress = AbbieBatteryMilestones.chargeProgress(6, start)
        assertEquals(listOf(1, 2, 3, 4, 5), progress.reached)
    }
}
