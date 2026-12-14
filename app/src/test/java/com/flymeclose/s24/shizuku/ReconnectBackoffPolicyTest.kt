package com.flymeclose.s24.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReconnectBackoffPolicyTest {

    @Test
    fun followsExpectedBackoffScheduleAndStopsAfterExhaustion() {
        val policy = ReconnectBackoffPolicy()

        assertEquals(0, policy.attemptCount())
        assertEquals(1000L, policy.nextDelayMs())
        assertEquals(1, policy.attemptCount())
        assertEquals(2000L, policy.nextDelayMs())
        assertEquals(5000L, policy.nextDelayMs())
        assertEquals(10000L, policy.nextDelayMs())
        assertEquals(15000L, policy.nextDelayMs())
        assertEquals(5, policy.attemptCount())

        assertNull(policy.nextDelayMs())
        assertEquals(5, policy.attemptCount())

        policy.reset()
        assertEquals(0, policy.attemptCount())
        assertEquals(1000L, policy.nextDelayMs())
    }
}
