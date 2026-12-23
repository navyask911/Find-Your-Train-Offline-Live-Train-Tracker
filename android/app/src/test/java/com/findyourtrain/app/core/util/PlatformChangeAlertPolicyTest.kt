package com.findyourtrain.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlatformChangeAlertPolicyTest {

    @Test
    fun matchingPlatformDoesNotCreateAlert() {
        val policy = PlatformChangeAlertPolicy()

        assertNull(policy.evaluate(12627, "SBC", "1", "1"))
    }

    @Test
    fun differentConsensusPlatformCreatesAlert() {
        val policy = PlatformChangeAlertPolicy()

        val alert = policy.evaluate(
            trainNo = 12627,
            stationCode = "sbc",
            expectedPlatform = "1",
            consensusPlatform = "2"
        )

        requireNotNull(alert)
        assertEquals(12627, alert.trainNo)
        assertEquals("SBC", alert.stationCode)
        assertEquals("1", alert.previousPlatform)
        assertEquals("2", alert.newPlatform)
    }

    @Test
    fun sameTrainStationAndNewPlatformIsDeduplicated() {
        val policy = PlatformChangeAlertPolicy()

        val first = policy.evaluate(12627, "SBC", "1", "2")
        val repeated = policy.evaluate(12627, "SBC", "1", "2")
        val restoredPolicy = PlatformChangeAlertPolicy(policy.snapshotAlertedKeys())
        val repeatedAfterRestore = restoredPolicy.evaluate(12627, "SBC", "1", "2")

        requireNotNull(first)
        assertNull(repeated)
        assertNull(repeatedAfterRestore)
        assertEquals(setOf("12627:SBC:2"), policy.snapshotAlertedKeys())
    }

    @Test
    fun blankNullOrMissingPlatformAndInvalidStationDoNotAlert() {
        val policy = PlatformChangeAlertPolicy()

        assertNull(policy.evaluate(12627, null, "1", "2"))
        assertNull(policy.evaluate(12627, " ", "1", "2"))
        assertNull(policy.evaluate(12627, "SBC", null, "2"))
        assertNull(policy.evaluate(12627, "SBC", "", "2"))
        assertNull(policy.evaluate(12627, "SBC", "1", null))
        assertNull(policy.evaluate(12627, "SBC", "1", ""))
        assertNull(policy.evaluate(12627, "SBC", "—", "2"))
        assertNull(policy.evaluate(12627, "SBC", "1", "8+"))
        assertNull(policy.evaluate(0, "SBC", "1", "2"))
    }
}
