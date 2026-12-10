package com.flymeclose.s24.overlay

import com.flymeclose.s24.shizuku.PixelRect

data class MaskLayoutPlan(
    val top: PixelRect? = null,
    val bottom: PixelRect? = null,
    val left: PixelRect? = null,
    val right: PixelRect? = null,
    val hiddenForIme: Boolean = false,
    val imeClipped: Boolean = false,
    val hiddenForEdgeDock: Boolean = false
) {
    val activeCount: Int
        get() = listOf(top, bottom, left, right).count { it != null }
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
        imeSafetyBufferPx: Int = 0
    ): MaskLayoutPlan {
        if (screenWidth <= 0 || screenHeight <= 0 || !freeformBounds.isValidPositive) {
            return MaskLayoutPlan()
        }
        if (isEdgeDocked(freeformBounds, screenWidth)) {
            return MaskLayoutPlan(hiddenForEdgeDock = true)
        }

        val usableLeft = edgeGestureMarginPx.coerceIn(0, screenWidth / 3)
        val usableRight = (screenWidth - edgeGestureMarginPx).coerceIn(usableLeft, screenWidth)
        if (usableRight <= usableLeft) {
            return MaskLayoutPlan()
        }

        val usableBottom: Int
        val imeClipped: Boolean
        if (!imeVisible) {
            usableBottom = screenHeight
            imeClipped = false
        } else {
            val hasValidBounds = imeBounds.isValidPositive
            if (hasValidBounds) {
                val isFloatingIme =
                    imeBounds.width < (screenWidth * 0.75f).toInt() ||
                        imeBounds.bottom < screenHeight - (screenHeight / 8)
                if (isFloatingIme) {
                    return MaskLayoutPlan(hiddenForIme = true)
                }
                usableBottom = (imeBounds.top - imeSafetyBufferPx).coerceIn(0, screenHeight)
                imeClipped = true
            } else if (imeHeightPx > 0) {
                usableBottom = (screenHeight - imeHeightPx - imeSafetyBufferPx).coerceIn(0, screenHeight)
                imeClipped = true
            } else {
                // Soft keyboard is visible but exact height/bounds are unknown: hide masks safely.
                return MaskLayoutPlan(hiddenForIme = true)
            }
        }

        if (usableBottom <= 0) {
            return MaskLayoutPlan(hiddenForIme = imeVisible, imeClipped = imeClipped)
        }

        val safeMargin = freeformMarginPx.coerceAtLeast(0)
        val holeLeft = (freeformBounds.left - safeMargin).coerceIn(usableLeft, usableRight)
        val holeRight = (freeformBounds.right + safeMargin).coerceIn(holeLeft, usableRight)
        val holeTop = (freeformBounds.top - safeMargin).coerceIn(0, usableBottom)
        val holeBottom = (freeformBounds.bottom + safeMargin).coerceIn(holeTop, usableBottom)

        val topStrip = nonEmptyOrNull(usableLeft, 0, usableRight, holeTop)
        val bottomStrip = nonEmptyOrNull(usableLeft, holeBottom, usableRight, usableBottom)
        val leftStrip = nonEmptyOrNull(usableLeft, holeTop, holeLeft, holeBottom)
        val rightStrip = nonEmptyOrNull(holeRight, holeTop, usableRight, holeBottom)

        return MaskLayoutPlan(
            top = topStrip,
            bottom = bottomStrip,
            left = leftStrip,
            right = rightStrip,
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
