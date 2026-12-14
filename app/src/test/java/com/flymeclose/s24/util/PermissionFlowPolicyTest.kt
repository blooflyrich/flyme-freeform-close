package com.flymeclose.s24.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionFlowPolicyTest {

    @Test
    fun routesToNotificationSettingsOnlyWhenPreviouslyRequestedWithoutRationale() {
        assertFalse(
            PermissionHelper.shouldRouteToNotificationSettings(
                alreadyRequested = false,
                shouldShowRationale = false
            )
        )
        assertFalse(
            PermissionHelper.shouldRouteToNotificationSettings(
                alreadyRequested = true,
                shouldShowRationale = true
            )
        )
        assertTrue(
            PermissionHelper.shouldRouteToNotificationSettings(
                alreadyRequested = true,
                shouldShowRationale = false
            )
        )
    }

    @Test
    fun computesAllGrantedAndMissingCountAccurately() {
        val allOk = PermissionSnapshot(
            shizukuStatus = ShizukuStatus.GRANTED,
            overlayGranted = true,
            notificationGranted = true,
            batteryOptimizationIgnored = true
        )
        assertTrue(allOk.allGranted)
        assertEquals(0, allOk.missingCount)

        val twoMissing = PermissionSnapshot(
            shizukuStatus = ShizukuStatus.NOT_RUNNING,
            overlayGranted = true,
            notificationGranted = false,
            batteryOptimizationIgnored = true
        )
        assertFalse(twoMissing.allGranted)
        assertEquals(2, twoMissing.missingCount)
    }
}
