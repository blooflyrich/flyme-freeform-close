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

    @Test
    fun pausesAllMasksWhenRightOrLeftEdgeDockedInPortraitOrLandscape() {
        // Real S24 Ultra portrait right-docked capture (90.3% width off-screen)
        val rightDockedPortrait = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(1320, 840, 2558, 2511),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect()
        )
        assertTrue(rightDockedPortrait.hiddenForEdgeDock)
        assertEquals(0, rightDockedPortrait.activeCount)

        // Symmetric portrait left-docked
        val leftDockedPortrait = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(-1118, 840, 120, 2511),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect()
        )
        assertTrue(leftDockedPortrait.hiddenForEdgeDock)
        assertEquals(0, leftDockedPortrait.activeCount)

        // Landscape right-docked & left-docked (3120x1440)
        val rightDockedLandscape = MaskGeometryCalculator.compute(
            screenWidth = 3120,
            screenHeight = 1440,
            freeformBounds = PixelRect(3000, 120, 4238, 1320),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect()
        )
        assertTrue(rightDockedLandscape.hiddenForEdgeDock)
        assertEquals(0, rightDockedLandscape.activeCount)

        val leftDockedLandscape = MaskGeometryCalculator.compute(
            screenWidth = 3120,
            screenHeight = 1440,
            freeformBounds = PixelRect(-1118, 120, 120, 1320),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect()
        )
        assertTrue(leftDockedLandscape.hiddenForEdgeDock)
        assertEquals(0, leftDockedLandscape.activeCount)
    }

    @Test
    fun keepsMasksActiveWhenWindowIsFlushWithEdgeOrSlightlyProtruding() {
        // Flush with right screen edge (0% overflow)
        val flushRight = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(202, 840, 1440, 2511),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect()
        )
        assertFalse(flushRight.hiddenForEdgeDock)
        assertTrue(flushRight.activeCount > 0)

        // Slight 15% protrusion past left edge (width = 1000, overflow = 150)
        val slightLeftOverflow = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(-150, 840, 850, 2511),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect()
        )
        assertFalse(slightLeftOverflow.hiddenForEdgeDock)
        assertTrue(slightLeftOverflow.activeCount > 0)
    }

    @Test
    fun keepsTopAndSideMasksActiveWithRealS24UCyImeBoundsAndGuardsFullscreenContainer() {
        val cyImePlan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(150, 250, 1290, 1900),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = true,
            imeHeightPx = 1091,
            imeBounds = PixelRect(0, 2029, 1440, 3120),
            imeSafetyBufferPx = 30
        )
        assertFalse(cyImePlan.hiddenForIme)
        assertTrue(cyImePlan.imeClipped)
        assertEquals(4, cyImePlan.activeCount)
        assertEquals(PixelRect(72, 0, 1368, 190), cyImePlan.top)
        assertEquals(PixelRect(72, 1960, 1368, 1999), cyImePlan.bottom)
        assertNoOverlap(listOfNotNull(cyImePlan.top, cyImePlan.bottom, cyImePlan.left, cyImePlan.right))

        // Defensive guard if a fullscreen IME container frame [0,129,1440,3120] ever slips through
        val fallbackFromHeightPlan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(150, 250, 1290, 1900),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = true,
            imeHeightPx = 1091,
            imeBounds = PixelRect(0, 129, 1440, 3120),
            imeSafetyBufferPx = 30
        )
        assertFalse(fallbackFromHeightPlan.hiddenForIme)
        assertTrue(fallbackFromHeightPlan.imeClipped)
        assertEquals(PixelRect(72, 0, 1368, 190), fallbackFromHeightPlan.top)
        assertEquals(PixelRect(72, 1960, 1368, 1999), fallbackFromHeightPlan.bottom)
    }

    @Test
    fun activeRectsMatchesActiveCountAcrossPlans() {
        val fourStripPlan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(220, 500, 1220, 1900),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect()
        )
        assertEquals(4, fourStripPlan.activeCount)
        assertEquals(
            listOf(
                fourStripPlan.top!!,
                fourStripPlan.bottom!!,
                fourStripPlan.left!!,
                fourStripPlan.right!!
            ),
            fourStripPlan.activeRects()
        )
        assertNoOverlap(fourStripPlan.activeRects())

        val singleStripPlan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(50, 20, 1400, 2000),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect()
        )
        assertEquals(1, singleStripPlan.activeCount)
        assertEquals(listOf(singleStripPlan.bottom!!), singleStripPlan.activeRects())

        val dockedPlan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(1320, 840, 2558, 2511),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect()
        )
        assertEquals(0, dockedPlan.activeCount)
        assertTrue(dockedPlan.activeRects().isEmpty())
    }

    @Test
    fun avoidsTopStatusBarAndBottomNavigationOrGestureBarsInPortraitAndLandscape() {
        // Portrait with status bar (112px) and 3-button nav bar (144px)
        val portraitPlan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(220, 500, 1220, 1900),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect(),
            systemBarInsetTopPx = 112,
            systemBarInsetBottomPx = 144
        )
        assertEquals(4, portraitPlan.activeCount)
        assertEquals(PixelRect(72, 112, 1368, 440), portraitPlan.top)
        assertEquals(PixelRect(72, 1960, 1368, 2976), portraitPlan.bottom)
        assertNoOverlap(portraitPlan.activeRects())

        // Freeform extending into status bar / nav bar clamps safely inside system bar insets
        val overlappingBarsPlan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(220, 40, 1220, 3050),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect(),
            systemBarInsetTopPx = 112,
            systemBarInsetBottomPx = 144
        )
        assertNull(overlappingBarsPlan.top)
        assertNull(overlappingBarsPlan.bottom)
        assertEquals(PixelRect(72, 112, 160, 2976), overlappingBarsPlan.left)
        assertEquals(PixelRect(1280, 112, 1368, 2976), overlappingBarsPlan.right)
        assertNoOverlap(overlappingBarsPlan.activeRects())

        // Landscape with side nav bar (144px > edgeGestureMarginPx 72px) and bottom gesture bar (64px)
        val landscapePlan = MaskGeometryCalculator.compute(
            screenWidth = 3120,
            screenHeight = 1440,
            freeformBounds = PixelRect(600, 260, 2200, 1100),
            freeformMarginPx = 40,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect(),
            systemBarInsetTopPx = 80,
            systemBarInsetBottomPx = 64,
            systemBarInsetLeftPx = 0,
            systemBarInsetRightPx = 144
        )
        assertEquals(4, landscapePlan.activeCount)
        assertEquals(PixelRect(72, 80, 2976, 220), landscapePlan.top)
        assertEquals(PixelRect(72, 1140, 2976, 1376), landscapePlan.bottom)
        assertNoOverlap(landscapePlan.activeRects())

        // IME visible with bottom nav inset still clamps usableBottom to min(imeTop, navSafeBottom)
        val imeWithNavPlan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(220, 400, 1220, 1800),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = true,
            imeHeightPx = 1091,
            imeBounds = PixelRect(0, 2029, 1440, 3120),
            imeSafetyBufferPx = 30,
            systemBarInsetTopPx = 112,
            systemBarInsetBottomPx = 144
        )
        assertEquals(PixelRect(72, 112, 1368, 340), imeWithNavPlan.top)
        assertEquals(PixelRect(72, 1860, 1368, 1999), imeWithNavPlan.bottom)
        assertNoOverlap(imeWithNavPlan.activeRects())
    }

    @Test
    fun tallFreeformWithGesturalNoHintCoversFullBottomBar() {
        val plan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(61, 130, 1454, 2887),
            freeformMarginPx = 0,
            edgeGestureMarginPx = 30,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect(),
            systemBarInsetTopPx = 129,
            systemBarInsetBottomPx = 0
        )

        assertEquals(3, plan.activeCount)
        assertEquals(PixelRect(30, 129, 1410, 130), plan.top)
        assertEquals(PixelRect(30, 130, 61, 2887), plan.left)
        assertEquals(PixelRect(30, 2887, 1410, 3120), plan.bottom)
        assertNull(plan.right)
        assertNoOverlap(plan.activeRects())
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
