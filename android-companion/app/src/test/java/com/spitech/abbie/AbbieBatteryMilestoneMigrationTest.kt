package com.spitech.abbie

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AbbieBatteryMilestoneMigrationTest {
    @Test
    fun migratesOldDrainAndChargeIndexesWithoutRepeatingPassedThresholds() {
        val state = AbbieBatteryMilestoneMigration.migrate(oldDrainIndex = 5, oldChargeIndex = 15)
        assertEquals(4, state.drainIndex)
        assertEquals(14, state.chargeIndex)
        assertTrue(state.skipDrain60Once)
        assertTrue(state.skipCharge65Once)
    }

    @Test
    fun leavesUnchangedIndexesStable() {
        val state = AbbieBatteryMilestoneMigration.migrate(oldDrainIndex = 8, oldChargeIndex = 17)
        assertEquals(8, state.drainIndex)
        assertEquals(17, state.chargeIndex)
        assertFalse(state.skipDrain60Once)
        assertFalse(state.skipCharge65Once)
    }

    @Test
    fun preservesUninitializedIndexes() {
        val state = AbbieBatteryMilestoneMigration.migrate(oldDrainIndex = -1, oldChargeIndex = -1)
        assertEquals(-1, state.drainIndex)
        assertEquals(-1, state.chargeIndex)
    }
}
