package com.flymeclose.s24.aidl

import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeformWindowInfoTest {

    private class FakeParcelBuffer : FreeformWindowInfo.ParcelWriter, FreeformWindowInfo.ParcelReader {
        private val items = ArrayDeque<Any?>()

        override fun writeInt(value: Int) {
            items.addLast(value)
        }

        override fun writeLong(value: Long) {
            items.addLast(value)
        }

        override fun writeString(value: String?) {
            items.addLast(value)
        }

        override fun writeStringList(value: List<String>) {
            items.addLast(ArrayList(value))
        }

        override fun readInt(): Int = items.removeFirst() as Int
        override fun readLong(): Long = items.removeFirst() as Long
        override fun readString(): String? = items.removeFirst() as String?

        @Suppress("UNCHECKED_CAST")
        override fun readStringList(): List<String> = items.removeFirst() as List<String>

        fun isEmpty(): Boolean = items.isEmpty()
    }

    private fun rect(l: Int, t: Int, r: Int, b: Int): Rect {
        return Rect().apply {
            left = l
            top = t
            right = r
            bottom = b
        }
    }

    private fun assertRectEquals(expected: Rect, actual: Rect) {
        assertEquals(expected.left, actual.left)
        assertEquals(expected.top, actual.top)
        assertEquals(expected.right, actual.right)
        assertEquals(expected.bottom, actual.bottom)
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
        imeTouchableBounds: Rect = rect(0, 0, 0, 0),
        imeSource: String = "none",
        sourceApi: String = "getAllRootTaskInfosOnDisplay(0)",
        timestampMs: Long = 1000L,
        inScreenFreeformCount: Int = 1,
        inScreenFreeformPackages: List<String> = listOf("com.tencent.mm"),
        overlayForceHidden: Boolean = false,
        overlayHiddenByPackage: String = ""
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
            imeTouchableBounds = imeTouchableBounds,
            imeSource = imeSource,
            sourceApi = sourceApi,
            timestampMs = timestampMs,
            inScreenFreeformCount = inScreenFreeformCount,
            inScreenFreeformPackages = inScreenFreeformPackages,
            overlayForceHidden = overlayForceHidden,
            overlayHiddenByPackage = overlayHiddenByPackage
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
        assertFalse(base.sameOverlayGeometryAs(base.copy(imeTouchableBounds = rect(0, 2029, 1440, 3075))))
        assertFalse(base.sameVisualStateAs(base.copy(imeTouchableBounds = rect(0, 2029, 1440, 3075))))
        assertFalse(base.sameOverlayGeometryAs(base.copy(inScreenFreeformCount = 2)))
        assertFalse(base.sameOverlayGeometryAs(base.copy(overlayForceHidden = true)))
        assertFalse(base.sameOverlayGeometryAs(base.copy(overlayHiddenByPackage = "com.android.settings")))
        assertTrue(base.sameOverlayGeometryAs(base.copy(inScreenFreeformPackages = listOf("com.tencent.mm", "com.android.chrome"))))
        assertFalse(base.sameVisualStateAs(base.copy(inScreenFreeformPackages = listOf("com.tencent.mm", "com.android.chrome"))))
        assertFalse(base.sameVisualStateAs(base.copy(overlayForceHidden = true)))
        assertFalse(base.sameVisualStateAs(base.copy(overlayHiddenByPackage = "com.android.settings")))
    }

    @Test
    fun parcelRoundTripPreservesAllFieldsIncludingImeTouchableBounds() {
        val populated = sampleInfo(
            imeVisible = true,
            imeHeight = 1091,
            imeBounds = rect(0, 2029, 1440, 3120),
            imeTouchableBounds = rect(0, 2029, 1440, 3075),
            imeSource = "WindowDisplay.imeInsets",
            sourceApi = "getAllRootTaskInfosOnDisplay(0)",
            timestampMs = 123456789L,
            inScreenFreeformCount = 2,
            inScreenFreeformPackages = listOf("com.tencent.mm", "com.android.chrome"),
            overlayForceHidden = true,
            overlayHiddenByPackage = "com.android.settings"
        )
        val buffer = FakeParcelBuffer()
        populated.writeTo(buffer)
        val restored = FreeformWindowInfo(buffer)

        assertTrue(buffer.isEmpty())
        assertEquals(populated.hasFreeform, restored.hasFreeform)
        assertEquals(populated.taskId, restored.taskId)
        assertEquals(populated.packageName, restored.packageName)
        assertEquals(populated.activityName, restored.activityName)
        assertRectEquals(populated.bounds, restored.bounds)
        assertRectEquals(populated.rootBounds, restored.rootBounds)
        assertRectEquals(populated.appBounds, restored.appBounds)
        assertEquals(populated.windowingMode, restored.windowingMode)
        assertEquals(populated.displayId, restored.displayId)
        assertEquals(populated.visible, restored.visible)
        assertEquals(populated.focused, restored.focused)
        assertEquals(populated.imeVisible, restored.imeVisible)
        assertEquals(populated.imeHeight, restored.imeHeight)
        assertRectEquals(populated.imeBounds, restored.imeBounds)
        assertRectEquals(populated.imeTouchableBounds, restored.imeTouchableBounds)
        assertEquals(populated.imeSource, restored.imeSource)
        assertEquals(populated.sourceApi, restored.sourceApi)
        assertEquals(populated.timestampMs, restored.timestampMs)
        assertEquals(populated.inScreenFreeformCount, restored.inScreenFreeformCount)
        assertEquals(populated.inScreenFreeformPackages, restored.inScreenFreeformPackages)
        assertEquals(populated.overlayForceHidden, restored.overlayForceHidden)
        assertEquals(populated.overlayHiddenByPackage, restored.overlayHiddenByPackage)
        assertTrue(populated.sameVisualStateAs(restored))
        assertTrue(populated.sameOverlayGeometryAs(restored))

        val withEmptyTouchable = sampleInfo(
            imeVisible = true,
            imeHeight = 1091,
            imeBounds = rect(0, 2029, 1440, 3120),
            imeTouchableBounds = rect(0, 0, 0, 0)
        )
        val buffer2 = FakeParcelBuffer()
        withEmptyTouchable.writeTo(buffer2)
        val restored2 = FreeformWindowInfo(buffer2)
        assertTrue(buffer2.isEmpty())
        assertRectEquals(rect(0, 0, 0, 0), restored2.imeTouchableBounds)
        assertTrue(withEmptyTouchable.sameVisualStateAs(restored2))
        assertTrue(withEmptyTouchable.sameOverlayGeometryAs(restored2))
    }
}
