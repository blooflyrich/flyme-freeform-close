package com.flymeclose.s24.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import com.flymeclose.s24.aidl.FreeformWindowInfo
import com.flymeclose.s24.data.OverlaySettings
import com.flymeclose.s24.shizuku.PixelRect
import com.flymeclose.s24.shizuku.ShizukuFreeformClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.EnumMap
import kotlin.math.hypot
import kotlin.math.roundToInt

class MaskOverlayManager(
    context: Context,
    private val onOutsideTapClose: (taskId: Int) -> Unit
) {
    private enum class Slot {
        TOP,
        BOTTOM,
        LEFT,
        RIGHT
    }

    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(appContext).scaledTouchSlop.toFloat()

    private val views = EnumMap<Slot, View>(Slot::class.java)
    private val layoutParams = EnumMap<Slot, WindowManager.LayoutParams>(Slot::class.java)
    private val lastBgColors = EnumMap<Slot, Int>(Slot::class.java)

    private var activeTaskId: Int = -1
    private var recentlyClosedTaskId: Int = -1
    private var recentlyClosedUntilMs: Long = 0L

    private val _overlayStatus = MutableStateFlow("已移除 (零占用)")
    val overlayStatus: StateFlow<String> = _overlayStatus.asStateFlow()

    private val _isEdgeDockedPaused = MutableStateFlow(false)
    val isEdgeDockedPaused: StateFlow<Boolean> = _isEdgeDockedPaused.asStateFlow()

    fun update(info: FreeformWindowInfo, settings: OverlaySettings) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            updateOnMain(info, settings)
        } else {
            mainHandler.post { updateOnMain(info, settings) }
        }
    }

    fun hideAll(reason: String = "已移除 (零占用)") {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            hideAllInternal(reason)
        } else {
            mainHandler.post { hideAllInternal(reason) }
        }
    }

    private fun updateOnMain(info: FreeformWindowInfo, settings: OverlaySettings) {
        if (!Settings.canDrawOverlays(appContext)) {
            hideAllInternal("已暂停 (缺少悬浮窗权限)")
            return
        }
        if (!info.hasFreeform || info.taskId <= 0) {
            hideAllInternal("已移除 (当前无小窗 · 零占用)")
            return
        }

        val now = SystemClock.uptimeMillis()
        if (info.taskId == recentlyClosedTaskId && now < recentlyClosedUntilMs) {
            hideAllInternal("已关闭冷却中 (taskId=${info.taskId})")
            return
        }

        val screenBounds = windowManager.maximumWindowMetrics.bounds
        val screenW = screenBounds.width()
        val screenH = screenBounds.height()
        val density = appContext.resources.displayMetrics.density

        val freeformMarginPx = (settings.freeformMarginDp * density).roundToInt()
        val edgeMarginPx = (settings.edgeGestureMarginDp * density).roundToInt()
        val imeBufferPx = (IME_SAFETY_BUFFER_DP * density).roundToInt()

        val plan = MaskGeometryCalculator.compute(
            screenWidth = screenW,
            screenHeight = screenH,
            freeformBounds = PixelRect(
                info.bounds.left,
                info.bounds.top,
                info.bounds.right,
                info.bounds.bottom
            ),
            freeformMarginPx = freeformMarginPx,
            edgeGestureMarginPx = edgeMarginPx,
            imeVisible = info.imeVisible,
            imeHeightPx = info.imeHeight,
            imeBounds = PixelRect(
                info.imeBounds.left,
                info.imeBounds.top,
                info.imeBounds.right,
                info.imeBounds.bottom
            ),
            imeSafetyBufferPx = imeBufferPx
        )

        if (plan.hiddenForEdgeDock) {
            hideAllInternal("已暂停 (小窗贴边)", edgeDocked = true)
            return
        }
        if (plan.hiddenForIme) {
            hideAllInternal("已暂停 (避让软键盘)", edgeDocked = false)
            return
        }
        _isEdgeDockedPaused.value = false

        activeTaskId = info.taskId
        val tintColor = if (settings.debugRedOverlay) DEBUG_RED_COLOR else Color.TRANSPARENT

        applySlot(Slot.TOP, plan.top, tintColor)
        applySlot(Slot.BOTTOM, plan.bottom, tintColor)
        applySlot(Slot.LEFT, plan.left, tintColor)
        applySlot(Slot.RIGHT, plan.right, tintColor)

        val count = plan.activeCount
        _overlayStatus.value = when {
            count == 0 -> "已移除 (无可用遮罩区域)"
            plan.imeClipped -> "已激活 ($count 条 · 键盘避让中)"
            else -> "已激活 ($count 条 · taskId=${info.taskId})"
        }
    }

    private fun applySlot(slot: Slot, rect: PixelRect?, bgColor: Int) {
        if (rect == null || !rect.isValidPositive) {
            removeSlot(slot)
            return
        }

        val existingView = views[slot]
        val existingParams = layoutParams[slot]
        if (existingView == null || existingParams == null) {
            val view = createMaskView(slot, bgColor)
            val params = createOverlayParams(slot, rect)
            runCatching {
                windowManager.addView(view, params)
                views[slot] = view
                layoutParams[slot] = params
                lastBgColors[slot] = bgColor
            }.onFailure {
                ShizukuFreeformClient.appendClientLog(
                    "MaskOverlay addView($slot) failed: ${it.javaClass.simpleName}: ${it.message}"
                )
            }
        } else {
            if (lastBgColors[slot] != bgColor) {
                existingView.setWillNotDraw(bgColor == Color.TRANSPARENT)
                existingView.setBackgroundColor(bgColor)
                lastBgColors[slot] = bgColor
            }
            val changed =
                existingParams.x != rect.left ||
                    existingParams.y != rect.top ||
                    existingParams.width != rect.width ||
                    existingParams.height != rect.height
            if (changed) {
                existingParams.x = rect.left
                existingParams.y = rect.top
                existingParams.width = rect.width
                existingParams.height = rect.height
                runCatching {
                    windowManager.updateViewLayout(existingView, existingParams)
                }.onFailure {
                    ShizukuFreeformClient.appendClientLog(
                        "MaskOverlay updateViewLayout($slot) failed: ${it.message}"
                    )
                }
            }
        }
    }

    private fun removeSlot(slot: Slot) {
        val view = views.remove(slot)
        layoutParams.remove(slot)
        lastBgColors.remove(slot)
        if (view != null) {
            runCatching {
                windowManager.removeViewImmediate(view)
            }.onFailure {
                runCatching { windowManager.removeView(view) }
            }
        }
    }

    private fun hideAllInternal(reason: String, edgeDocked: Boolean = false) {
        activeTaskId = -1
        for (slot in Slot.entries) {
            removeSlot(slot)
        }
        _isEdgeDockedPaused.value = edgeDocked
        _overlayStatus.value = reason
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createMaskView(slot: Slot, bgColor: Int): View {
        return View(appContext).apply {
            setWillNotDraw(bgColor == Color.TRANSPARENT)
            setBackgroundColor(bgColor)
            isClickable = true
            isFocusable = false
            setOnTouchListener(MaskTapTouchListener(slot))
        }
    }

    private fun createOverlayParams(slot: Slot, rect: PixelRect): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            rect.width,
            rect.height,
            rect.left,
            rect.top,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            fitInsetsTypes = 0
            isFitInsetsIgnoringVisibility = true
            title = "FlymeCloseMask_${slot.name}"
        }
    }

    private inner class MaskTapTouchListener(private val slot: Slot) : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var downTimeMs = 0L
        private var isTapCandidate = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    downTimeMs = SystemClock.uptimeMillis()
                    isTapCandidate = true
                    return true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    isTapCandidate = false
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isTapCandidate) {
                        val dist = hypot(event.rawX - downX, event.rawY - downY)
                        if (dist > touchSlop) {
                            isTapCandidate = false
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val elapsed = SystemClock.uptimeMillis() - downTimeMs
                    val dist = hypot(event.rawX - downX, event.rawY - downY)
                    val isCleanTap = isTapCandidate && dist <= touchSlop && elapsed < MAX_TAP_DURATION_MS
                    isTapCandidate = false

                    val targetTaskId = activeTaskId
                    if (isCleanTap && targetTaskId > 0) {
                        recentlyClosedTaskId = targetTaskId
                        recentlyClosedUntilMs = SystemClock.uptimeMillis() + CLOSE_COOLDOWN_MS
                        ShizukuFreeformClient.appendClientLog(
                            "Mask($slot) clean tap (${elapsed}ms, d=${dist.roundToInt()}px) -> close taskId=$targetTaskId"
                        )
                        hideAllInternal("已移除 (点击外部关闭中)")
                        onOutsideTapClose(targetTaskId)
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    isTapCandidate = false
                    return true
                }
                else -> return true
            }
        }
    }

    companion object {
        private const val DEBUG_RED_COLOR = 0x33FF0000
        private const val MAX_TAP_DURATION_MS = 300L
        private const val CLOSE_COOLDOWN_MS = 450L
        private const val IME_SAFETY_BUFFER_DP = 10
    }
}
