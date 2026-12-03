package com.apolloauto.player.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanCheckpointPolicyTest {
    @Test fun firstCheckpointNeedsUsefulProgress() {
        assertFalse(checkpointDue(499, 0, null, 10))
        assertTrue(checkpointDue(500, 0, null, 10))
    }

    @Test fun checkpointIsNeverReplacedByShorterRestartedWalk() {
        assertFalse(checkpointDue(1500, 9500, null, 90000))
        assertFalse(checkpointDue(9999, 9500, null, 90000))
        assertTrue(checkpointDue(10000, 9500, null, 90000))
    }

    @Test fun writesAreThrottled() {
        assertFalse(checkpointDue(10000, 500, 10000, 29999))
        assertTrue(checkpointDue(10000, 500, 10000, 30000))
    }
}
