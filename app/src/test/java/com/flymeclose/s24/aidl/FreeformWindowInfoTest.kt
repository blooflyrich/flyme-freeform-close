package com.flymeclose.s24.aidl

import android.graphics.Rect
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeformWindowInfoTest {

    private fun rect(l: Int, t: Int, r: Int, b: Int): Rect {
        return Rect().apply {
            left = l
            top = t
            right = r
            bottom = b
        }
    }

    private fun sampleInfo(
        activityName: String = ".MainActivity",
        focused: Boolean = true,
        bounds: Rect = rect(150, 300, 1290, 2000),
        rootBounds: Rect = rect(150, 300, 1290, 2000),
        appBounds: Rect = rect(150, 350, 1290, 2000),
        imeVisible: Boolean = false,
        imeHeight: Int = 0,
        imeBounds: Rect = rect(0, 0, 0, 0),
        imeSource: String = "none",
        sourceApi: String = "getAllRootTaskInfosOnDisplay(0)",
        timestampMs: Long = 1000L,
        inScreenFreeformCount: Int = 1,
        inScreenFreeformPackages: List<String> = listOf("com.tencent.mm")
    ): FreeformWindowInfo {
        return FreeformWindowInfo(
            hasFreeform = true,
            taskId = 42,
            packageName = "com.tencent.mm",
            activityName = activityName,
            bounds = bounds,
            rootBounds = rootBounds,
            appBounds = appBounds,
            windowingMode = 5,
            displayId = 0,
            visible = true,
            focused = focused,
            imeVisible = imeVisible,
            imeHeight = imeHeight,
            imeBounds = imeBounds,
            imeSource = imeSource,
            sourceApi = sourceApi,
            timestampMs = timestampMs,
            inScreenFreeformCount = inScreenFreeformCount,
            inScreenFreeformPackages = inScreenFreeformPackages
        )
    }

    @Test
    fun sameOverlayGeometryAsIgnoresNonGeometryMetadata() {
        val base = sampleInfo()
        val navigatedInsideFreeform = sampleInfo(
            activityName = ".ui.chatting.ChattingUI",
            focused = false,
            rootBounds = rect(140, 290, 1300, 2010),
            appBounds = rect(140, 360, 1300, 2010),
            imeSource = "IMM.getVisibleHeight(0)",
            sourceApi = "getTasks",
            timestampMs = 9999L
        )

        assertTrue(base.sameOverlayGeometryAs(navigatedInsideFreeform))
        assertFalse(base.sameVisualStateAs(navigatedInsideFreeform))
    }

    @Test
    fun sameOverlayGeometryAsDetectsAllGeometryAndVisibilityChanges() {
        val base = sampleInfo()

        assertFalse(base.sameOverlayGeometryAs(base.copy(hasFreeform = false)))
        assertFalse(base.sameOverlayGeometryAs(base.copy(taskId = 43)))
        assertFalse(base.sameOverlayGeometryAs(base.copy(packageName = "com.eg.android.AlipayGphone")))
        assertFalse(base.sameOverlayGeometryAs(base.copy(bounds = rect(200, 300, 1290, 2000))))
        assertFalse(base.sameOverlayGeometryAs(base.copy(imeVisible = true)))
        assertFalse(base.sameOverlayGeometryAs(base.copy(imeHeight = 1091)))
        assertFalse(base.sameOverlayGeometryAs(base.copy(imeBounds = rect(0, 2029, 1440, 3120))))
        assertFalse(base.sameOverlayGeometryAs(base.copy(inScreenFreeformCount = 2)))
        assertFalse(base.sameOverlayGeometryAs(base.copy(overlayForceHidden = true)))
        assertFalse(base.sameOverlayGeometryAs(base.copy(overlayHiddenByPackage = "com.android.settings")))
        assertTrue(base.sameOverlayGeometryAs(base.copy(inScreenFreeformPackages = listOf("com.tencent.mm", "com.android.chrome"))))
        assertFalse(base.sameVisualStateAs(base.copy(inScreenFreeformPackages = listOf("com.tencent.mm", "com.android.chrome"))))
        assertFalse(base.sameVisualStateAs(base.copy(overlayForceHidden = true)))
        assertFalse(base.sameVisualStateAs(base.copy(overlayHiddenByPackage = "com.android.settings")))
    }
}
