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
    val visibleRequested: Boolean = false,
    val focused: Boolean = false,
    val numActivities: Int = 0,
    val bounds: PixelRect = PixelRect(),
    val rootBounds: PixelRect = PixelRect(),
    val appBounds: PixelRect = PixelRect(),
    val zOrderIndex: Int = Int.MAX_VALUE,
    val screenWidth: Int = 0
) {
    val isEffectivelyVisible: Boolean
        get() = visible || (visibleRequested && focused)

    val effectiveBounds: PixelRect
        get() = when {
            bounds.isValidPositive -> bounds
            rootBounds.isValidPositive -> rootBounds
            else -> appBounds
        }
}

data class FreeformSelectionResult(
    val topFreeform: RawTaskSnapshot? = null,
    val visibleFreeforms: List<RawTaskSnapshot> = emptyList(),
    val inScreenFreeforms: List<RawTaskSnapshot> = emptyList(),
    val hasOpeningFreeform: Boolean = false,
    val topBackgroundPackage: String = "",
    val visibleBackgroundPackages: List<String> = emptyList()
) {
    val inScreenCount: Int get() = inScreenFreeforms.size
}

object FreeformTaskSelector {
    const val WINDOWING_MODE_FREEFORM = 5

    fun selectFreeforms(candidates: List<RawTaskSnapshot>): FreeformSelectionResult {
        val sorted = candidates
            .asSequence()
            .filter { it.windowingMode == WINDOWING_MODE_FREEFORM }
            .filter { it.displayId == 0 }
            .filter { it.isEffectivelyVisible }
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
            .distinctBy { it.taskId }
            .toList()

        val inScreen = sorted.filter {
            !MaskGeometryCalculator.isEdgeDocked(it.effectiveBounds, it.screenWidth)
        }
        val hasOpeningFreeform = candidates.any {
            it.windowingMode == WINDOWING_MODE_FREEFORM &&
                it.displayId == 0 &&
                !it.visible &&
                it.visibleRequested &&
                it.taskId > 0 &&
                it.effectiveBounds.isValidPositive &&
                (it.packageName.isNotBlank() || it.numActivities > 0)
        }
        return FreeformSelectionResult(
            topFreeform = sorted.firstOrNull(),
            visibleFreeforms = sorted,
            inScreenFreeforms = inScreen,
            hasOpeningFreeform = hasOpeningFreeform
        )
    }

    fun selectTopFreeform(candidates: List<RawTaskSnapshot>): RawTaskSnapshot? {
        return selectFreeforms(candidates).topFreeform
    }
}
