package com.flymeclose.s24.service

import com.flymeclose.s24.aidl.FreeformWindowInfo
import com.flymeclose.s24.overlay.MaskPauseReason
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
    fun resolvesNotificationSummaryAcrossScreenConnectionAndPauseStates() {
        val idleInfo = FreeformWindowInfo(hasFreeform = false)
        val activeInfo = FreeformWindowInfo(
            hasFreeform = true,
            taskId = 15,
            packageName = "com.tencent.mm",
            inScreenFreeformCount = 1
        )
        val multiInfo = activeInfo.copy(inScreenFreeformCount = 2)
        val imeInfo = activeInfo.copy(imeVisible = true)

        assertTrue(
            FreeformGuardService.resolveGuardSummary(
                connectionState = ServiceConnectionState.CONNECTED,
                info = activeInfo,
                pauseReason = MaskPauseReason.NONE,
                screenPaused = true
            ).contains("息屏/锁屏已暂停")
        )

        assertTrue(
            FreeformGuardService.resolveGuardSummary(
                connectionState = ServiceConnectionState.SHIZUKU_NOT_RUNNING,
                info = idleInfo,
                pauseReason = MaskPauseReason.NONE,
                screenPaused = false
            ).contains("Shizuku 未运行")
        )

        assertTrue(
            FreeformGuardService.resolveGuardSummary(
                connectionState = ServiceConnectionState.DISCONNECTED,
                info = idleInfo,
                pauseReason = MaskPauseReason.NONE,
                screenPaused = false
            ).contains("等待重连")
        )

        assertTrue(
            FreeformGuardService.resolveGuardSummary(
                connectionState = ServiceConnectionState.CONNECTED,
                info = multiInfo,
                pauseReason = MaskPauseReason.MULTI_FREEFORM,
                screenPaused = false
            ).contains("多小窗共存 (2 个)")
        )

        assertTrue(
            FreeformGuardService.resolveGuardSummary(
                connectionState = ServiceConnectionState.CONNECTED,
                info = activeInfo,
                pauseReason = MaskPauseReason.WHITELISTED,
                screenPaused = false
            ).contains("白名单跳过 (com.tencent.mm)")
        )

        assertTrue(
            FreeformGuardService.resolveGuardSummary(
                connectionState = ServiceConnectionState.CONNECTED,
                info = activeInfo,
                pauseReason = MaskPauseReason.EDGE_DOCKED,
                screenPaused = false
            ).contains("贴边暂停")
        )

        assertTrue(
            FreeformGuardService.resolveGuardSummary(
                connectionState = ServiceConnectionState.CONNECTED,
                info = imeInfo,
                pauseReason = MaskPauseReason.NONE,
                screenPaused = false
            ).contains("键盘避让")
        )

        assertTrue(
            FreeformGuardService.resolveGuardSummary(
                connectionState = ServiceConnectionState.CONNECTED,
                info = activeInfo,
                pauseReason = MaskPauseReason.NONE,
                screenPaused = false
            ).contains("已开启外部拦截 (com.tencent.mm)")
        )
    }

    @Test
    fun evaluatesAutoStartEligibilityAcrossPreferencesAndPermissions() {
        assertTrue(
            FreeformGuardService.shouldAutoStartGuardService(
                guardDesiredEnabled = true,
                autoStartOnShizukuReady = true,
                serviceAlreadyRunning = false,
                shizukuGranted = true,
                overlayGranted = true
            )
        )
        assertFalse(
            FreeformGuardService.shouldAutoStartGuardService(
                guardDesiredEnabled = false,
                autoStartOnShizukuReady = true,
                serviceAlreadyRunning = false,
                shizukuGranted = true,
                overlayGranted = true
            )
        )
        assertFalse(
            FreeformGuardService.shouldAutoStartGuardService(
                guardDesiredEnabled = true,
                autoStartOnShizukuReady = false,
                serviceAlreadyRunning = false,
                shizukuGranted = true,
                overlayGranted = true
            )
        )
        assertFalse(
            FreeformGuardService.shouldAutoStartGuardService(
                guardDesiredEnabled = true,
                autoStartOnShizukuReady = true,
                serviceAlreadyRunning = true,
                shizukuGranted = true,
                overlayGranted = true
            )
        )
        assertFalse(
            FreeformGuardService.shouldAutoStartGuardService(
                guardDesiredEnabled = true,
                autoStartOnShizukuReady = true,
                serviceAlreadyRunning = false,
                shizukuGranted = false,
                overlayGranted = true
            )
        )
        assertFalse(
            FreeformGuardService.shouldAutoStartGuardService(
                guardDesiredEnabled = true,
                autoStartOnShizukuReady = true,
                serviceAlreadyRunning = false,
                shizukuGranted = true,
                overlayGranted = false
            )
        )
    }
}
