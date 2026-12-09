package com.flymeclose.s24.overlay

import com.flymeclose.s24.shizuku.PixelRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MaskGeometryCalculatorTest {

    @Test
    fun computesFourNonOverlappingStripsWithSafetyAndEdgeMargins() {
        val plan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(220, 500, 1220, 1900),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect()
        )

        assertFalse(plan.hiddenForIme)
        assertFalse(plan.imeClipped)
        assertEquals(4, plan.activeCount)
        assertEquals(PixelRect(72, 0, 1368, 440), plan.top)
        assertEquals(PixelRect(72, 1960, 1368, 3120), plan.bottom)
        assertEquals(PixelRect(72, 440, 160, 1960), plan.left)
        assertEquals(PixelRect(1280, 440, 1368, 1960), plan.right)

        assertNoOverlap(listOfNotNull(plan.top, plan.bottom, plan.left, plan.right))
    }

    @Test
    fun omitsZeroWidthOrZeroHeightStripsWhenFreeformReachesUsableEdges() {
        val plan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(50, 20, 1400, 2000),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect()
        )

        assertNull(plan.top)
        assertNull(plan.left)
        assertNull(plan.right)
        assertNotNull(plan.bottom)
        assertEquals(PixelRect(72, 2060, 1368, 3120), plan.bottom)
    }

    @Test
    fun clipsBottomAboveDockedKeyboardAndShrinksSideStrips() {
        val plan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(220, 400, 1220, 1800),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = true,
            imeHeightPx = 1140,
            imeBounds = PixelRect(0, 1980, 1440, 3120),
            imeSafetyBufferPx = 30
        )

        assertFalse(plan.hiddenForIme)
        assertTrue(plan.imeClipped)
        // usableBottom = 1980 - 30 = 1950; holeBottom = min(1860, 1950) = 1860
        assertEquals(PixelRect(72, 0, 1368, 340), plan.top)
        assertEquals(PixelRect(72, 1860, 1368, 1950), plan.bottom)
        assertEquals(PixelRect(72, 340, 160, 1860), plan.left)
        assertEquals(PixelRect(1280, 340, 1368, 1860), plan.right)
        assertNoOverlap(listOfNotNull(plan.top, plan.bottom, plan.left, plan.right))
    }

    @Test
    fun hidesAllStripsWhenKeyboardOverlapsBottomOrIsFloatingOrUnknown() {
        val floatingPlan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(220, 400, 1220, 1800),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = true,
            imeHeightPx = 800,
            imeBounds = PixelRect(300, 1500, 1100, 2300)
        )
        assertTrue(floatingPlan.hiddenForIme)
        assertEquals(0, floatingPlan.activeCount)

        val unknownImePlan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(220, 400, 1220, 1800),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = true,
            imeHeightPx = 0,
            imeBounds = PixelRect()
        )
        assertTrue(unknownImePlan.hiddenForIme)
        assertEquals(0, unknownImePlan.activeCount)
    }

    private fun assertNoOverlap(rects: List<PixelRect>) {
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                val a = rects[i]
                val b = rects[j]
                val intersects = a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
                assertFalse("Strips $a and $b should not overlap", intersects)
            }
        }
    }
}
