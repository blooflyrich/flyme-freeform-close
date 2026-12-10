package com.flymeclose.s24.shizuku

import com.flymeclose.s24.overlay.MaskGeometryCalculator

data class PixelRect(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val isValidPositive: Boolean get() = width > 0 && height > 0
}

data class RawTaskSnapshot(
    val taskId: Int,
    val childTaskIds: IntArray = IntArray(0),
    val packageName: String = "",
    val activityName: String = "",
    val windowingMode: Int = 0,
    val displayId: Int = 0,
    val visible: Boolean = false,
    val focused: Boolean = false,
    val numActivities: Int = 0,
    val bounds: PixelRect = PixelRect(),
    val rootBounds: PixelRect = PixelRect(),
    val appBounds: PixelRect = PixelRect(),
    val zOrderIndex: Int = Int.MAX_VALUE,
    val screenWidth: Int = 0
) {
    val effectiveBounds: PixelRect
        get() = when {
            bounds.isValidPositive -> bounds
            rootBounds.isValidPositive -> rootBounds
            else -> appBounds
        }
}

object FreeformTaskSelector {
    const val WINDOWING_MODE_FREEFORM = 5

    fun selectTopFreeform(candidates: List<RawTaskSnapshot>): RawTaskSnapshot? {
        return candidates
            .asSequence()
            .filter { it.windowingMode == WINDOWING_MODE_FREEFORM }
            .filter { it.displayId == 0 }
            .filter { it.visible }
            .filter { it.taskId > 0 }
            .filter { it.effectiveBounds.isValidPositive }
            .filter { it.packageName.isNotBlank() || it.numActivities > 0 }
            .sortedWith(
                compareBy<RawTaskSnapshot> {
                    MaskGeometryCalculator.isEdgeDocked(it.effectiveBounds, it.screenWidth)
                }
                    .thenByDescending { it.focused }
                    .thenBy { it.zOrderIndex }
            )
            .firstOrNull()
    }
}
