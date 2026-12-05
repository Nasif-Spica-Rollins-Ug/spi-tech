package com.spitech.abbie

import org.junit.Assert.assertEquals
import org.junit.Test

class AbbieBatteryMilestonesTest {
    @Test
    fun drainingMilestonesAreStrictlyDescendingAndIncludeSixtyFive() {
        assertEquals(
            listOf(100, 90, 80, 70, 65, 60, 50, 45, 40, 35, 30, 25, 20, 15, 10, 5, 4, 3, 2, 1),
            AbbieBatteryMilestones.draining
        )
    }

    @Test
    fun chargingSequenceIsExactReverse() {
        assertEquals(AbbieBatteryMilestones.draining.reversed(), AbbieBatteryMilestones.charging)
    }

    @Test
    fun drainingAnnouncesSixtyFiveAndSixtyAtTheirOwnThresholds() {
        val start = AbbieBatteryMilestones.initialDrainIndex(70)
        val atSixtyFive = AbbieBatteryMilestones.drainProgress(65, start)
        assertEquals(listOf(65), atSixtyFive.reached)
        val atSixty = AbbieBatteryMilestones.drainProgress(60, atSixtyFive.nextIndex)
        assertEquals(listOf(60), atSixty.reached)
    }

    @Test
    fun chargingAnnouncesSixtyAndSixtyFiveAtTheirOwnThresholds() {
        val start = AbbieBatteryMilestones.initialChargeIndex(50)
        val atSixty = AbbieBatteryMilestones.chargeProgress(60, start)
        assertEquals(listOf(60), atSixty.reached)
        val atSixtyFive = AbbieBatteryMilestones.chargeProgress(65, atSixty.nextIndex)
        assertEquals(listOf(65), atSixtyFive.reached)
    }

    @Test
    fun firstObservedLevelDoesNotReplayPassedMilestones() {
        val drain = AbbieBatteryMilestones.initialDrainIndex(70)
        val charge = AbbieBatteryMilestones.initialChargeIndex(70)
        assertEquals(emptyList<Int>(), AbbieBatteryMilestones.drainProgress(70, drain).reached)
        assertEquals(emptyList<Int>(), AbbieBatteryMilestones.chargeProgress(70, charge).reached)
    }

    @Test
    fun criticalDrainCountdownIncludesEveryLastPercent() {
        val start = AbbieBatteryMilestones.draining.indexOf(5)
        val result = AbbieBatteryMilestones.drainProgress(1, start)
        assertEquals(listOf(5, 4, 3, 2, 1), result.reached)
    }

    @Test
    fun tickPolicyPlaysOncePerObservedPointAndCapsLargeJumps() {
        assertEquals(1, AbbieBatteryTickPolicy.count(60, 61))
        assertEquals(1, AbbieBatteryTickPolicy.count(61, 60))
        assertEquals(3, AbbieBatteryTickPolicy.count(60, 68))
        assertEquals(0, AbbieBatteryTickPolicy.count(-1, 60))
        assertEquals(0, AbbieBatteryTickPolicy.count(60, 60))
    }
}
