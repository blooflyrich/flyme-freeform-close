package com.flymeclose.s24.shizuku

import org.junit.Assert.assertEquals
import org.junit.Test

class FreeformProbeFallbackWidthTest {

    @Test
    fun resolvesFallbackWidthAcrossFullscreenSplitScreenAndDisplayInfo() {
        assertEquals(
            1440,
            FreeformProbeEngine.resolveFallbackScreenWidth(
                fullscreenMaxW = 1440,
                anyVisibleMaxW = 1440,
                splitUnionRight = 1440,
                displayLogicalWidth = 1440
            )
        )
        assertEquals(
            1440,
            FreeformProbeEngine.resolveFallbackScreenWidth(
                fullscreenMaxW = 0,
                anyVisibleMaxW = 1440,
                splitUnionRight = 1440,
                displayLogicalWidth = 1440
            )
        )
        assertEquals(
            3120,
            FreeformProbeEngine.resolveFallbackScreenWidth(
                fullscreenMaxW = 0,
                anyVisibleMaxW = 0,
                splitUnionRight = 3120,
                displayLogicalWidth = 3120
            )
        )
        assertEquals(
            1440,
            FreeformProbeEngine.resolveFallbackScreenWidth(
                fullscreenMaxW = 0,
                anyVisibleMaxW = 0,
                splitUnionRight = 0,
                displayLogicalWidth = 1440
            )
        )
        assertEquals(
            0,
            FreeformProbeEngine.resolveFallbackScreenWidth(0, 0, 0, 0)
        )
    }

    @Test
    fun appliesFallbackWidthToZeroOrCollapsedFreeformSnapshotsOverSplitScreen() {
        val edgeDockedWithMissingWidth = RawTaskSnapshot(
            taskId = 81,
            packageName = "com.tencent.mm",
            windowingMode = FreeformTaskSelector.WINDOWING_MODE_FREEFORM,
            displayId = 0,
            visible = true,
            focused = false,
            bounds = PixelRect(1320, 840, 2558, 2511),
            zOrderIndex = 0,
            screenWidth = 0
        )
        val collapsedMaxBoundsFreeform = RawTaskSnapshot(
            taskId = 82,
            packageName = "com.android.chrome",
            windowingMode = FreeformTaskSelector.WINDOWING_MODE_FREEFORM,
            displayId = 0,
            visible = true,
            focused = true,
            bounds = PixelRect(150, 400, 1250, 1800),
            zOrderIndex = 1,
            screenWidth = 1100
        )
        val validScreenWidthFreeform = RawTaskSnapshot(
            taskId = 83,
            packageName = "org.breezyweather",
            windowingMode = FreeformTaskSelector.WINDOWING_MODE_FREEFORM,
            displayId = 0,
            visible = true,
            focused = false,
            bounds = PixelRect(200, 500, 1200, 1700),
            zOrderIndex = 2,
            screenWidth = 1440
        )

        val resolved = FreeformProbeEngine.applyFallbackScreenWidth(
            listOf(edgeDockedWithMissingWidth, collapsedMaxBoundsFreeform, validScreenWidthFreeform),
            fallbackScreenW = 1440
        )
        assertEquals(1440, resolved[0].screenWidth)
        assertEquals(1440, resolved[1].screenWidth)
        assertEquals(1440, resolved[2].screenWidth)

        // With fallback screenWidth=1440 applied, edge-docked task (81) is excluded from in-screen count
        val selection = FreeformTaskSelector.selectFreeforms(resolved)
        assertEquals(82, selection.topFreeform?.taskId)
        assertEquals(2, selection.inScreenCount)
    }
}
