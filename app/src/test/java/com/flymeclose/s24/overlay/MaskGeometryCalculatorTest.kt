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

    @Test
    fun bottomHandleBarCentersBelowFreeformAndHidesWhenDisabledOrImeVisible() {
        val disabled = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(220, 500, 1220, 1900),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect(),
            bottomHandleEnabled = false,
            handleGapTopPx = 8,
            handleTouchWidthPx = 390,
            handleTouchHeightPx = 90,
            handleMinVisibleFreeformWidthPx = 270
        )
        assertNull(disabled.handleBar)

        val enabled = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(220, 500, 1220, 1900),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect(),
            bottomHandleEnabled = true,
            bottomGestureInsetPx = 52,
            handleGapTopPx = 8,
            handleTouchWidthPx = 390,
            handleTouchHeightPx = 90,
            handleMinVisibleFreeformWidthPx = 270
        )
        // centerX = (220 + 1220) / 2 = 720, width = 390 -> [525, 1908, 915, 1998]
        assertEquals(PixelRect(525, 1908, 915, 1998), enabled.handleBar)
        // Perimeter activeCount stays 4
        assertEquals(4, enabled.activeCount)

        val withIme = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(220, 400, 1220, 1800),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = true,
            imeHeightPx = 1140,
            imeBounds = PixelRect(0, 1980, 1440, 3120),
            imeSafetyBufferPx = 30,
            bottomHandleEnabled = true,
            bottomGestureInsetPx = 52,
            handleGapTopPx = 8,
            handleTouchWidthPx = 390,
            handleTouchHeightPx = 90,
            handleMinVisibleFreeformWidthPx = 270
        )
        assertNull(withIme.handleBar)
    }

    @Test
    fun bottomHandleBarShowsOnRealS24UPopupAndHidesNearBottomOffScreenOrNavBar() {
        // Real S24U org.breezyweather default popup bounds [115, 1399, 1339, 2959]
        // With 14dp (~52px) gesture reserve -> safeBottom = 3068; handle = [2967, 3057] <= 3068
        val s24uDefault = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(115, 1399, 1339, 2959),
            freeformMarginPx = 75,
            edgeGestureMarginPx = 90,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect(),
            systemBarInsetTopPx = 129,
            systemBarInsetBottomPx = 0,
            bottomHandleEnabled = true,
            bottomGestureInsetPx = 52,
            handleGapTopPx = 8,
            handleTouchWidthPx = 390,
            handleTouchHeightPx = 90,
            handleMinVisibleFreeformWidthPx = 270
        )
        // visibleLeft = 115, visibleRight = 1339, centerX = 727 -> [532, 2967, 922, 3057]
        assertEquals(PixelRect(532, 2967, 922, 3057), s24uDefault.handleBar)

        // Near bottom (bottom = 3040 -> handleBottom = 3138 > 3068)
        val nearBottom = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(115, 1399, 1339, 3040),
            freeformMarginPx = 75,
            edgeGestureMarginPx = 90,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect(),
            systemBarInsetTopPx = 129,
            systemBarInsetBottomPx = 0,
            bottomHandleEnabled = true,
            bottomGestureInsetPx = 52,
            handleGapTopPx = 8,
            handleTouchWidthPx = 390,
            handleTouchHeightPx = 90,
            handleMinVisibleFreeformWidthPx = 270
        )
        assertNull(nearBottom.handleBar)

        // Off-screen bottom (bottom = 3250 > 3120)
        val offScreen = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(115, 1399, 1339, 3250),
            freeformMarginPx = 75,
            edgeGestureMarginPx = 90,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect(),
            systemBarInsetTopPx = 129,
            systemBarInsetBottomPx = 0,
            bottomHandleEnabled = true,
            bottomGestureInsetPx = 52,
            handleGapTopPx = 8,
            handleTouchWidthPx = 390,
            handleTouchHeightPx = 90,
            handleMinVisibleFreeformWidthPx = 270
        )
        assertNull(offScreen.handleBar)

        // 3-button nav bar collision (navBottom = 144 -> safeBottom = 2976; handleBottom = 3057 > 2976)
        val navBarCollision = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(115, 1399, 1339, 2959),
            freeformMarginPx = 75,
            edgeGestureMarginPx = 90,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect(),
            systemBarInsetTopPx = 129,
            systemBarInsetBottomPx = 144,
            bottomHandleEnabled = true,
            bottomGestureInsetPx = 144,
            handleGapTopPx = 8,
            handleTouchWidthPx = 390,
            handleTouchHeightPx = 90,
            handleMinVisibleFreeformWidthPx = 270
        )
        assertNull(navBarCollision.handleBar)
    }

    @Test
    fun bottomHandleBarCentersOnVisibleHorizontalSpanWhenSlightlyProtruding() {
        // Freeform protrudes 150px left (below edge-dock threshold of 40%): [-150, 500, 850, 1900]
        // usableLeft = 72, visible span = [72, 850] (width = 778), centerX = 461 -> [266, 1908, 656, 1998]
        val plan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(-150, 500, 850, 1900),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 72,
            imeVisible = false,
            imeHeightPx = 0,
            imeBounds = PixelRect(),
            bottomHandleEnabled = true,
            bottomGestureInsetPx = 52,
            handleGapTopPx = 8,
            handleTouchWidthPx = 390,
            handleTouchHeightPx = 90,
            handleMinVisibleFreeformWidthPx = 270
        )
        assertEquals(PixelRect(266, 1908, 656, 1998), plan.handleBar)
    }

    @Test
    fun preciseImeTouchableBoundsUses2dpBufferAndFillsBelowImeBottomGap() {
        // Real S24U CyIME metrics: 1440x3120 @ 600dpi (2dp = 8px, 10dp = 38px)
        val plan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(120, 200, 1320, 2050),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 15,
            imeVisible = true,
            imeHeightPx = 1091,
            imeBounds = PixelRect(0, 2029, 1440, 3120),
            imeSafetyBufferPx = 38,
            imeTouchableBounds = PixelRect(0, 2029, 1440, 3075),
            imePreciseSafetyBufferPx = 8,
            systemBarInsetTopPx = 129,
            systemBarInsetBottomPx = 0,
            bottomHandleEnabled = true,
            bottomGestureInsetPx = 52,
            handleGapTopPx = 8,
            handleTouchWidthPx = 390,
            handleTouchHeightPx = 90,
            handleMinVisibleFreeformWidthPx = 270
        )

        assertFalse(plan.hiddenForIme)
        assertTrue(plan.imeClipped)
        assertEquals(PixelRect(15, 129, 1425, 140), plan.top)
        assertEquals(PixelRect(15, 140, 60, 2021), plan.left)
        assertEquals(PixelRect(1380, 140, 1425, 2021), plan.right)
        assertEquals(PixelRect(15, 3075, 1425, 3120), plan.bottom)
        assertNull(plan.handleBar)
        assertNoOverlap(plan.activeRects())
    }

    @Test
    fun preciseImeTouchableBoundsWithoutBottomGapOmitsBottomStrip() {
        val flushBottom = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(120, 200, 1320, 2050),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 15,
            imeVisible = true,
            imeHeightPx = 1091,
            imeBounds = PixelRect(0, 2029, 1440, 3120),
            imeSafetyBufferPx = 38,
            imeTouchableBounds = PixelRect(0, 2029, 1440, 3120),
            imePreciseSafetyBufferPx = 8,
            systemBarInsetTopPx = 129,
            systemBarInsetBottomPx = 0
        )
        assertFalse(flushBottom.hiddenForIme)
        assertTrue(flushBottom.imeClipped)
        assertEquals(PixelRect(15, 140, 60, 2021), flushBottom.left)
        assertEquals(PixelRect(1380, 140, 1425, 2021), flushBottom.right)
        assertNull(flushBottom.bottom)

        val coveredByNavBar = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(120, 200, 1320, 2050),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 15,
            imeVisible = true,
            imeHeightPx = 1091,
            imeBounds = PixelRect(0, 2029, 1440, 3120),
            imeSafetyBufferPx = 38,
            imeTouchableBounds = PixelRect(0, 2029, 1440, 3075),
            imePreciseSafetyBufferPx = 8,
            systemBarInsetTopPx = 129,
            systemBarInsetBottomPx = 144
        )
        // navSafeBottom = 2976 <= 3075, so no below-IME gap strip is generated
        assertFalse(coveredByNavBar.hiddenForIme)
        assertEquals(PixelRect(15, 140, 60, 2021), coveredByNavBar.left)
        assertEquals(PixelRect(1380, 140, 1425, 2021), coveredByNavBar.right)
        assertNull(coveredByNavBar.bottom)
    }

    @Test
    fun hidesMasksForFloatingTouchableBoundsAndKeeps10dpFallbackWhenMissingOrFullscreen() {
        val floatingTouchable = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(120, 200, 1320, 2050),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 15,
            imeVisible = true,
            imeHeightPx = 1091,
            imeBounds = PixelRect(0, 2029, 1440, 3120),
            imeSafetyBufferPx = 38,
            imeTouchableBounds = PixelRect(300, 1500, 1100, 2300),
            imePreciseSafetyBufferPx = 8,
            systemBarInsetTopPx = 129,
            systemBarInsetBottomPx = 0
        )
        assertTrue(floatingTouchable.hiddenForIme)
        assertEquals(0, floatingTouchable.activeCount)

        val missingTouchable = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(120, 200, 1320, 2050),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 15,
            imeVisible = true,
            imeHeightPx = 1091,
            imeBounds = PixelRect(0, 2029, 1440, 3120),
            imeSafetyBufferPx = 38,
            imeTouchableBounds = PixelRect(),
            imePreciseSafetyBufferPx = 8,
            systemBarInsetTopPx = 129,
            systemBarInsetBottomPx = 0
        )
        assertFalse(missingTouchable.hiddenForIme)
        assertTrue(missingTouchable.imeClipped)
        assertEquals(PixelRect(15, 140, 60, 1991), missingTouchable.left)
        assertEquals(PixelRect(1380, 140, 1425, 1991), missingTouchable.right)
        assertNull(missingTouchable.bottom)

        val fullscreenTouchable = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(120, 200, 1320, 2050),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 15,
            imeVisible = true,
            imeHeightPx = 1091,
            imeBounds = PixelRect(0, 2029, 1440, 3120),
            imeSafetyBufferPx = 38,
            imeTouchableBounds = PixelRect(0, 129, 1440, 3120),
            imePreciseSafetyBufferPx = 8,
            systemBarInsetTopPx = 129,
            systemBarInsetBottomPx = 0
        )
        assertFalse(fullscreenTouchable.hiddenForIme)
        assertTrue(fullscreenTouchable.imeClipped)
        assertEquals(PixelRect(15, 140, 60, 1991), fullscreenTouchable.left)
        assertEquals(PixelRect(1380, 140, 1425, 1991), fullscreenTouchable.right)
        assertNull(fullscreenTouchable.bottom)
    }

    @Test
    fun highPopupWithPreciseTouchableBoundsKeepsAboveImeBottomStrip() {
        val plan = MaskGeometryCalculator.compute(
            screenWidth = 1440,
            screenHeight = 3120,
            freeformBounds = PixelRect(150, 250, 1290, 1600),
            freeformMarginPx = 60,
            edgeGestureMarginPx = 15,
            imeVisible = true,
            imeHeightPx = 1091,
            imeBounds = PixelRect(0, 2029, 1440, 3120),
            imeSafetyBufferPx = 38,
            imeTouchableBounds = PixelRect(0, 2029, 1440, 3075),
            imePreciseSafetyBufferPx = 8,
            systemBarInsetTopPx = 129,
            systemBarInsetBottomPx = 0
        )
        assertFalse(plan.hiddenForIme)
        assertTrue(plan.imeClipped)
        // usableBottom = 2029 - 8 = 2021; holeBottom = 1660 < 2021 -> keeps above-IME bottom strip
        assertEquals(PixelRect(15, 1660, 1425, 2021), plan.bottom)
        assertEquals(PixelRect(15, 190, 90, 1660), plan.left)
        assertEquals(PixelRect(1350, 190, 1425, 1660), plan.right)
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
