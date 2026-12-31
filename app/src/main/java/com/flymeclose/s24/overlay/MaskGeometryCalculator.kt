package com.flymeclose.s24.overlay

import com.flymeclose.s24.shizuku.PixelRect

data class MaskLayoutPlan(
    val top: PixelRect? = null,
    val bottom: PixelRect? = null,
    val left: PixelRect? = null,
    val right: PixelRect? = null,
    val handleBar: PixelRect? = null,
    val hiddenForIme: Boolean = false,
    val imeClipped: Boolean = false,
    val hiddenForEdgeDock: Boolean = false
) {
    val activeCount: Int
        get() = (if (top != null) 1 else 0) +
            (if (bottom != null) 1 else 0) +
            (if (left != null) 1 else 0) +
            (if (right != null) 1 else 0)

    fun activeRects(): List<PixelRect> {
        val list = ArrayList<PixelRect>(4)
        top?.takeIf { it.isValidPositive }?.let { list.add(it) }
        bottom?.takeIf { it.isValidPositive }?.let { list.add(it) }
        left?.takeIf { it.isValidPositive }?.let { list.add(it) }
        right?.takeIf { it.isValidPositive }?.let { list.add(it) }
        return list
    }
}

object MaskGeometryCalculator {
    const val EDGE_DOCK_OVERFLOW_RATIO = 0.40f

    fun isEdgeDocked(freeformBounds: PixelRect, screenWidth: Int): Boolean {
        if (screenWidth <= 0 || freeformBounds.width <= 0) return false
        val overflowLeft = (-freeformBounds.left).coerceAtLeast(0)
        val overflowRight = (freeformBounds.right - screenWidth).coerceAtLeast(0)
        val maxOverflow = maxOf(overflowLeft, overflowRight)
        return maxOverflow >= freeformBounds.width * EDGE_DOCK_OVERFLOW_RATIO
    }

    fun compute(
        screenWidth: Int,
        screenHeight: Int,
        freeformBounds: PixelRect,
        freeformMarginPx: Int,
        edgeGestureMarginPx: Int,
        imeVisible: Boolean,
        imeHeightPx: Int,
        imeBounds: PixelRect,
        imeSafetyBufferPx: Int = 0,
        imeTouchableBounds: PixelRect = PixelRect(),
        imePreciseSafetyBufferPx: Int = imeSafetyBufferPx,
        systemBarInsetTopPx: Int = 0,
        systemBarInsetBottomPx: Int = 0,
        systemBarInsetLeftPx: Int = 0,
        systemBarInsetRightPx: Int = 0,
        bottomHandleEnabled: Boolean = false,
        bottomGestureInsetPx: Int = 0,
        handleGapTopPx: Int = 0,
        handleTouchWidthPx: Int = 0,
        handleTouchHeightPx: Int = 0,
        handleMinVisibleFreeformWidthPx: Int = 0
    ): MaskLayoutPlan {
        if (screenWidth <= 0 || screenHeight <= 0 || !freeformBounds.isValidPositive) {
            return MaskLayoutPlan()
        }
        if (isEdgeDocked(freeformBounds, screenWidth)) {
            return MaskLayoutPlan(hiddenForEdgeDock = true)
        }

        val leftAvoid = maxOf(edgeGestureMarginPx.coerceAtLeast(0), systemBarInsetLeftPx.coerceAtLeast(0))
        val rightAvoid = maxOf(edgeGestureMarginPx.coerceAtLeast(0), systemBarInsetRightPx.coerceAtLeast(0))
        val usableLeft = leftAvoid.coerceIn(0, screenWidth / 3)
        val usableRight = (screenWidth - rightAvoid).coerceIn(usableLeft, screenWidth)
        if (usableRight <= usableLeft) {
            return MaskLayoutPlan()
        }

        val usableTop = systemBarInsetTopPx.coerceIn(0, screenHeight / 3)
        val navSafeBottom = (screenHeight - systemBarInsetBottomPx.coerceIn(0, screenHeight / 3))
            .coerceIn(usableTop, screenHeight)

        val usableBottom: Int
        val imeClipped: Boolean
        var preciseTouchableBottomGapTop: Int? = null
        if (!imeVisible) {
            usableBottom = navSafeBottom
            imeClipped = false
        } else {
            val conservativeBuffer = imeSafetyBufferPx.coerceAtLeast(0)
            val preciseBuffer = imePreciseSafetyBufferPx.coerceAtLeast(0)
            val hasValidTouchable = imeTouchableBounds.isValidPositive &&
                imeTouchableBounds.top in 0 until screenHeight &&
                imeTouchableBounds.right > 0 &&
                imeTouchableBounds.left < screenWidth
            val touchableIsFullscreenContainer =
                hasValidTouchable && imeTouchableBounds.height >= (screenHeight * 0.85f).toInt()
            val touchableIsFloating =
                hasValidTouchable && !touchableIsFullscreenContainer && (
                    imeTouchableBounds.width < (screenWidth * 0.75f).toInt() ||
                        imeTouchableBounds.bottom < screenHeight - (screenHeight / 8)
                )

            val imeUsableBottom: Int
            if (hasValidTouchable && !touchableIsFullscreenContainer) {
                if (touchableIsFloating) {
                    return MaskLayoutPlan(hiddenForIme = true)
                }
                imeUsableBottom = (imeTouchableBounds.top - preciseBuffer).coerceIn(0, screenHeight)
                imeClipped = true
                if (imeTouchableBounds.bottom < navSafeBottom) {
                    preciseTouchableBottomGapTop = imeTouchableBounds.bottom
                }
            } else if (imeBounds.isValidPositive) {
                val isFullScreenContainerBounds = imeBounds.height >= (screenHeight * 0.85f).toInt()
                if (isFullScreenContainerBounds) {
                    if (imeHeightPx in 1 until (screenHeight * 0.85f).toInt()) {
                        imeUsableBottom = (screenHeight - imeHeightPx - conservativeBuffer).coerceIn(0, screenHeight)
                        imeClipped = true
                    } else {
                        return MaskLayoutPlan(hiddenForIme = true)
                    }
                } else {
                    val isFloatingIme =
                        imeBounds.width < (screenWidth * 0.75f).toInt() ||
                            imeBounds.bottom < screenHeight - (screenHeight / 8)
                    if (isFloatingIme) {
                        return MaskLayoutPlan(hiddenForIme = true)
                    }
                    imeUsableBottom = (imeBounds.top - conservativeBuffer).coerceIn(0, screenHeight)
                    imeClipped = true
                }
            } else if (imeHeightPx > 0) {
                imeUsableBottom = (screenHeight - imeHeightPx - conservativeBuffer).coerceIn(0, screenHeight)
                imeClipped = true
            } else {
                // Soft keyboard is visible but exact height/bounds are unknown: hide masks safely.
                return MaskLayoutPlan(hiddenForIme = true)
            }
            usableBottom = minOf(imeUsableBottom, navSafeBottom)
        }

        if (usableBottom <= usableTop) {
            return MaskLayoutPlan(hiddenForIme = imeVisible, imeClipped = imeClipped)
        }

        val safeMargin = freeformMarginPx.coerceAtLeast(0)
        val holeLeft = (freeformBounds.left - safeMargin).coerceIn(usableLeft, usableRight)
        val holeRight = (freeformBounds.right + safeMargin).coerceIn(holeLeft, usableRight)
        val holeTop = (freeformBounds.top - safeMargin).coerceIn(usableTop, usableBottom)
        val holeBottom = (freeformBounds.bottom + safeMargin).coerceIn(holeTop, usableBottom)

        val topStrip = nonEmptyOrNull(usableLeft, usableTop, usableRight, holeTop)
        val aboveImeBottomStrip = nonEmptyOrNull(usableLeft, holeBottom, usableRight, usableBottom)
        val belowImeBottomStrip = preciseTouchableBottomGapTop?.let { gapTop ->
            nonEmptyOrNull(usableLeft, gapTop, usableRight, navSafeBottom)
        }
        val bottomStrip = aboveImeBottomStrip ?: belowImeBottomStrip
        val leftStrip = nonEmptyOrNull(usableLeft, holeTop, holeLeft, holeBottom)
        val rightStrip = nonEmptyOrNull(holeRight, holeTop, usableRight, holeBottom)

        val handleRect = if (
            bottomHandleEnabled &&
            !imeVisible &&
            handleTouchWidthPx > 0 &&
            handleTouchHeightPx > 0 &&
            freeformBounds.bottom < screenHeight
        ) {
            val handleSafeBottom = minOf(
                usableBottom,
                (screenHeight - bottomGestureInsetPx.coerceAtLeast(0)).coerceIn(usableTop, screenHeight)
            )
            val handleTop = freeformBounds.bottom + handleGapTopPx.coerceAtLeast(0)
            val handleBottom = handleTop + handleTouchHeightPx
            if (handleTop >= usableTop && handleBottom <= handleSafeBottom) {
                val visibleLeft = maxOf(freeformBounds.left, usableLeft)
                val visibleRight = minOf(freeformBounds.right, usableRight)
                val visibleWidth = visibleRight - visibleLeft
                val minWidth = handleMinVisibleFreeformWidthPx.coerceAtLeast(1)
                if (visibleWidth >= minWidth) {
                    val targetWidth = minOf(handleTouchWidthPx, visibleWidth)
                    val centerX = (visibleLeft + visibleRight) / 2
                    val maxLeft = (usableRight - targetWidth).coerceAtLeast(usableLeft)
                    val left = (centerX - targetWidth / 2).coerceIn(usableLeft, maxLeft)
                    nonEmptyOrNull(left, handleTop, left + targetWidth, handleBottom)
                } else {
                    null
                }
            } else {
                null
            }
        } else {
            null
        }

        return MaskLayoutPlan(
            top = topStrip,
            bottom = bottomStrip,
            left = leftStrip,
            right = rightStrip,
            handleBar = handleRect,
            hiddenForIme = false,
            imeClipped = imeClipped
        )
    }

    private fun nonEmptyOrNull(left: Int, top: Int, right: Int, bottom: Int): PixelRect? {
        return if (right > left && bottom > top) {
            PixelRect(left, top, right, bottom)
        } else {
            null
        }
    }
}
