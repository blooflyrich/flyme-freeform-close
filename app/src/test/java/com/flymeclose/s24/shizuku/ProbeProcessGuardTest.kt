package com.flymeclose.s24.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProbeProcessGuardTest {

    @Test
    fun parsesStartTimeTicksSafelyIncludingParensInComm() {
        val normalStat =
            "20683 (freeform_probe) S 1 1677 1677 0 -1 4194624 1234 0 1 0 100 50 0 0 20 0 12 0 987654321 1000 500"
        assertEquals(987654321L, ProbeProcessGuard.parseProcStatStartTimeTicks(normalStat))

        val trickyCommStat =
            "99 (foo (bar) baz) S 1 1677 1677 0 -1 4194624 1234 0 1 0 100 50 0 0 20 0 12 0 123456 1000 500"
        assertEquals(123456L, ProbeProcessGuard.parseProcStatStartTimeTicks(trickyCommStat))

        assertNull(ProbeProcessGuard.parseProcStatStartTimeTicks("invalid stat line"))
    }

    @Test
    fun identifiesOnlyStrictlyOlderExactMatchingSiblingProcesses() {
        val expected = "com.flymeclose.s24:freeform_probe"

        assertTrue(
            ProbeProcessGuard.isStaleSiblingProcess(
                candidatePid = 11539,
                myPid = 20683,
                candidateCmdline = "$expected\u0000\u0000",
                expectedProcessName = expected,
                candidateStartTicks = 1000L,
                myStartTicks = 2000L
            )
        )
        assertFalse(
            ProbeProcessGuard.isStaleSiblingProcess(
                candidatePid = 20683,
                myPid = 20683,
                candidateCmdline = expected,
                expectedProcessName = expected,
                candidateStartTicks = 1000L,
                myStartTicks = 2000L
            )
        )
        assertFalse(
            ProbeProcessGuard.isStaleSiblingProcess(
                candidatePid = 30000,
                myPid = 20683,
                candidateCmdline = expected,
                expectedProcessName = expected,
                candidateStartTicks = 2500L,
                myStartTicks = 2000L
            )
        )
        assertFalse(
            ProbeProcessGuard.isStaleSiblingProcess(
                candidatePid = 11539,
                myPid = 20683,
                candidateCmdline = "com.flymeclose.s24\u0000",
                expectedProcessName = expected,
                candidateStartTicks = 1000L,
                myStartTicks = 2000L
            )
        )
        assertFalse(
            ProbeProcessGuard.isStaleSiblingProcess(
                candidatePid = 11539,
                myPid = 20683,
                candidateCmdline = expected,
                expectedProcessName = expected,
                candidateStartTicks = null,
                myStartTicks = 2000L
            )
        )
    }
}
