package com.flymeclose.s24.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FreeformTaskSelectorTest {

    @Test
    fun selectsVisibleFocusedFreeformOverFullscreenAndUnfocused() {
        val candidates = listOf(
            RawTaskSnapshot(
                taskId = 10,
                packageName = "com.sec.android.app.launcher",
                windowingMode = 1,
                displayId = 0,
                visible = true,
                focused = false,
                bounds = PixelRect(0, 0, 1440, 3120),
                zOrderIndex = 0
            ),
            RawTaskSnapshot(
                taskId = 21,
                packageName = "com.tencent.mm",
                windowingMode = FreeformTaskSelector.WINDOWING_MODE_FREEFORM,
                displayId = 0,
                visible = true,
                focused = false,
                bounds = PixelRect(100, 300, 1000, 1500),
                zOrderIndex = 1
            ),
            RawTaskSnapshot(
                taskId = 22,
                packageName = "com.eg.android.AlipayGphone",
                windowingMode = FreeformTaskSelector.WINDOWING_MODE_FREEFORM,
                displayId = 0,
                visible = true,
                focused = true,
                bounds = PixelRect(200, 400, 1100, 1600),
                zOrderIndex = 2
            )
        )

        val selected = FreeformTaskSelector.selectTopFreeform(candidates)
        assertEquals(22, selected?.taskId)
        assertEquals("com.eg.android.AlipayGphone", selected?.packageName)
    }

    @Test
    fun ignoresInvisibleSecondaryDisplayAndZeroBoundsTasks() {
        val candidates = listOf(
            RawTaskSnapshot(
                taskId = 30,
                packageName = "com.example.hidden",
                windowingMode = 5,
                displayId = 0,
                visible = false,
                focused = true,
                bounds = PixelRect(100, 100, 800, 900),
                zOrderIndex = 0
            ),
            RawTaskSnapshot(
                taskId = 31,
                packageName = "com.example.dex",
                windowingMode = 5,
                displayId = 2,
                visible = true,
                focused = true,
                bounds = PixelRect(100, 100, 800, 900),
                zOrderIndex = 1
            ),
            RawTaskSnapshot(
                taskId = 32,
                packageName = "com.example.empty",
                windowingMode = 5,
                displayId = 0,
                visible = true,
                focused = true,
                bounds = PixelRect(0, 0, 0, 0),
                zOrderIndex = 2
            )
        )

        assertNull(FreeformTaskSelector.selectTopFreeform(candidates))
    }

    @Test
    fun fallsBackToRootBoundsWhenWinConfigBoundsEmpty() {
        val candidates = listOf(
            RawTaskSnapshot(
                taskId = 44,
                packageName = "com.samsung.android.messaging",
                windowingMode = 5,
                displayId = 0,
                visible = true,
                focused = false,
                bounds = PixelRect(0, 0, 0, 0),
                rootBounds = PixelRect(180, 260, 1260, 1780),
                zOrderIndex = 3
            )
        )

        val selected = FreeformTaskSelector.selectTopFreeform(candidates)
        assertEquals(44, selected?.taskId)
        assertEquals(PixelRect(180, 260, 1260, 1780), selected?.effectiveBounds)
    }

    @Test
    fun retainsLoneEdgeDockedTaskAndPrioritizesInScreenTaskWhenCoexisting() {
        val edgeDockedOnly = listOf(
            RawTaskSnapshot(
                taskId = 51,
                packageName = "com.tencent.mm",
                windowingMode = FreeformTaskSelector.WINDOWING_MODE_FREEFORM,
                displayId = 0,
                visible = true,
                focused = false,
                bounds = PixelRect(1320, 840, 2558, 2511),
                zOrderIndex = 0,
                screenWidth = 1440
            )
        )
        // Must NOT drop lone edge-docked task so UserService keeps active tracking alive
        assertEquals(51, FreeformTaskSelector.selectTopFreeform(edgeDockedOnly)?.taskId)

        val mixed = listOf(
            RawTaskSnapshot(
                taskId = 51,
                packageName = "com.tencent.mm",
                windowingMode = FreeformTaskSelector.WINDOWING_MODE_FREEFORM,
                displayId = 0,
                visible = true,
                focused = true,
                bounds = PixelRect(1320, 840, 2558, 2511),
                zOrderIndex = 0,
                screenWidth = 1440
            ),
            RawTaskSnapshot(
                taskId = 52,
                packageName = "com.android.chrome",
                windowingMode = FreeformTaskSelector.WINDOWING_MODE_FREEFORM,
                displayId = 0,
                visible = true,
                focused = false,
                bounds = PixelRect(101, 841, 1339, 2512),
                zOrderIndex = 1,
                screenWidth = 1440
            )
        )
        // Normal in-screen freeform window must win over an edge-docked one
        assertEquals(52, FreeformTaskSelector.selectTopFreeform(mixed)?.taskId)
        val mixedSelection = FreeformTaskSelector.selectFreeforms(mixed)
        assertEquals(2, mixedSelection.visibleFreeforms.size)
        assertEquals(1, mixedSelection.inScreenCount)
        assertEquals(listOf(52), mixedSelection.inScreenFreeforms.map { it.taskId })
    }

    @Test
    fun countsInScreenFreeformsAndDeduplicatesSameTaskId() {
        val twoInScreen = listOf(
            RawTaskSnapshot(
                taskId = 61,
                packageName = "com.tencent.mm",
                windowingMode = FreeformTaskSelector.WINDOWING_MODE_FREEFORM,
                displayId = 0,
                visible = true,
                focused = true,
                bounds = PixelRect(100, 300, 1000, 1400),
                zOrderIndex = 0,
                screenWidth = 1440
            ),
            RawTaskSnapshot(
                taskId = 61,
                packageName = "com.tencent.mm",
                windowingMode = FreeformTaskSelector.WINDOWING_MODE_FREEFORM,
                displayId = 0,
                visible = true,
                focused = true,
                bounds = PixelRect(100, 300, 1000, 1400),
                zOrderIndex = 1,
                screenWidth = 1440
            ),
            RawTaskSnapshot(
                taskId = 62,
                packageName = "com.eg.android.AlipayGphone",
                windowingMode = FreeformTaskSelector.WINDOWING_MODE_FREEFORM,
                displayId = 0,
                visible = true,
                focused = false,
                bounds = PixelRect(250, 500, 1200, 1700),
                zOrderIndex = 2,
                screenWidth = 1440
            )
        )
        val multiSelection = FreeformTaskSelector.selectFreeforms(twoInScreen)
        assertEquals(61, multiSelection.topFreeform?.taskId)
        assertEquals(2, multiSelection.inScreenCount)
        assertEquals(listOf("com.tencent.mm", "com.eg.android.AlipayGphone"), multiSelection.inScreenFreeforms.map { it.packageName })

        val loneEdgeDocked = listOf(
            RawTaskSnapshot(
                taskId = 71,
                packageName = "com.tencent.mm",
                windowingMode = FreeformTaskSelector.WINDOWING_MODE_FREEFORM,
                displayId = 0,
                visible = true,
                focused = false,
                bounds = PixelRect(1320, 840, 2558, 2511),
                zOrderIndex = 0,
                screenWidth = 1440
            )
        )
        val dockedSelection = FreeformTaskSelector.selectFreeforms(loneEdgeDocked)
        assertEquals(71, dockedSelection.topFreeform?.taskId)
        assertEquals(0, dockedSelection.inScreenCount)
    }

    @Test
    fun handlesOpeningFreeformTransitionVisibility() {
        val focusedOpening = RawTaskSnapshot(
            taskId = 91,
            packageName = "com.tencent.mobileqq",
            windowingMode = FreeformTaskSelector.WINDOWING_MODE_FREEFORM,
            displayId = 0,
            visible = false,
            visibleRequested = true,
            focused = true,
            bounds = PixelRect(101, 403, 1226, 2531),
            zOrderIndex = 0,
            screenWidth = 1440
        )
        val focusedOpeningSelection = FreeformTaskSelector.selectFreeforms(listOf(focusedOpening))
        assertEquals(91, focusedOpeningSelection.topFreeform?.taskId)
        assertEquals(1, focusedOpeningSelection.inScreenCount)
        assertEquals(true, focusedOpeningSelection.hasOpeningFreeform)

        val unfocusedOpening = focusedOpening.copy(focused = false)
        val unfocusedOpeningSelection = FreeformTaskSelector.selectFreeforms(listOf(unfocusedOpening))
        assertNull(unfocusedOpeningSelection.topFreeform)
        assertEquals(0, unfocusedOpeningSelection.inScreenCount)
        assertEquals(true, unfocusedOpeningSelection.hasOpeningFreeform)

        val hiddenTask = focusedOpening.copy(visibleRequested = false, focused = true)
        val hiddenSelection = FreeformTaskSelector.selectFreeforms(listOf(hiddenTask))
        assertNull(hiddenSelection.topFreeform)
        assertEquals(0, hiddenSelection.inScreenCount)
        assertEquals(false, hiddenSelection.hasOpeningFreeform)
    }
}
