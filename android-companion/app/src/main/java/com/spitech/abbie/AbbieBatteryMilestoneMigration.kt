package com.spitech.abbie

/** Migrates persisted indexes from the pre-fix 60/65 ordering without replaying alerts. */
internal object AbbieBatteryMilestoneMigration {
    data class State(
        val drainIndex: Int,
        val chargeIndex: Int,
        val skipDrain60Once: Boolean,
        val skipCharge65Once: Boolean
    )

    fun migrate(oldDrainIndex: Int, oldChargeIndex: Int): State {
        val drainSkip60 = oldDrainIndex == 5
        val chargeSkip65 = oldChargeIndex == 15
        val drain = when {
            oldDrainIndex < 0 -> -1
            oldDrainIndex == 5 -> 4
            else -> oldDrainIndex.coerceIn(0, AbbieBatteryMilestones.draining.size)
        }
        val charge = when {
            oldChargeIndex < 0 -> -1
            oldChargeIndex == 15 -> 14
            else -> oldChargeIndex.coerceIn(0, AbbieBatteryMilestones.charging.size)
        }
        return State(drain, charge, drainSkip60, chargeSkip65)
    }
}
