package com.flymeclose.s24.service

import com.flymeclose.s24.aidl.FreeformWindowInfo
import com.flymeclose.s24.shizuku.ServiceConnectionState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeformGuardStatusTest {

    @Test
    fun resumesOnScreenOnOnlyWhenKeyguardIsUnlocked() {
        assertFalse(FreeformGuardService.shouldResumeOnScreenOn(isKeyguardLocked = true))
        assertTrue(FreeformGuardService.shouldResumeOnScreenOn(isKeyguardLocked = false))
    }

    @Test
    fun resolvesNotificationSummaryAcrossScreenConnectionAndFreeformStates() {
        val idleInfo = FreeformWindowInfo(hasFreeform = false)
        val activeInfo = FreeformWindowInfo(hasFreeform = true, taskId = 15, packageName = "com.tencent.mm")
        val imeInfo = activeInfo.copy(imeVisible = true)

        assertTrue(
            FreeformGuardService.resolveGuardSummary(
                connectionState = ServiceConnectionState.CONNECTED,
                info = activeInfo,
                isEdgeDockedPaused = false,
                screenPaused = true
            ).contains("息屏/锁屏已暂停")
        )

        assertTrue(
            FreeformGuardService.resolveGuardSummary(
                connectionState = ServiceConnectionState.SHIZUKU_NOT_RUNNING,
                info = idleInfo,
                isEdgeDockedPaused = false,
                screenPaused = false
            ).contains("Shizuku 未运行")
        )

        assertTrue(
            FreeformGuardService.resolveGuardSummary(
                connectionState = ServiceConnectionState.DISCONNECTED,
                info = idleInfo,
                isEdgeDockedPaused = false,
                screenPaused = false
            ).contains("等待重连")
        )

        assertTrue(
            FreeformGuardService.resolveGuardSummary(
                connectionState = ServiceConnectionState.CONNECTED,
                info = activeInfo,
                isEdgeDockedPaused = true,
                screenPaused = false
            ).contains("贴边暂停")
        )

        assertTrue(
            FreeformGuardService.resolveGuardSummary(
                connectionState = ServiceConnectionState.CONNECTED,
                info = imeInfo,
                isEdgeDockedPaused = false,
                screenPaused = false
            ).contains("键盘避让")
        )

        assertTrue(
            FreeformGuardService.resolveGuardSummary(
                connectionState = ServiceConnectionState.CONNECTED,
                info = activeInfo,
                isEdgeDockedPaused = false,
                screenPaused = false
            ).contains("已开启外部拦截 (com.tencent.mm)")
        )
    }
}
