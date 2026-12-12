package com.flymeclose.s24.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Region
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.view.WindowManager
import com.flymeclose.s24.aidl.FreeformWindowInfo
import com.flymeclose.s24.data.OverlaySettings
import com.flymeclose.s24.shizuku.PixelRect
import com.flymeclose.s24.shizuku.ShizukuFreeformClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.EnumMap
import kotlin.math.roundToInt
import kotlin.math.sqrt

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
    private val touchSlopSq = touchSlop * touchSlop
    private val maxObscuringOpacity: Float = runCatching {
        appContext.getSystemService(InputManager::class.java)
            ?.maximumObscuringOpacityForTouch
            ?.coerceIn(0.05f, MAX_OBSCURING_OPACITY_CAP)
    }.getOrNull() ?: MAX_OBSCURING_OPACITY_CAP

    private var useSingleWindowMode: Boolean =
        ENABLE_SINGLE_WINDOW_MODE && SingleWindowInsetsReflection.isAvailable

    private var singleView: SingleMaskView? = null
    private var singleParams: WindowManager.LayoutParams? = null
    private var singleInsetsListenerProxy: Any? = null
    private var lastInfo: FreeformWindowInfo? = null
    private var lastSettings: OverlaySettings? = null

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
        lastInfo = info
        lastSettings = settings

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

        if (useSingleWindowMode) {
            applySingleWindow(plan, screenW, screenH, tintColor, settings.debugRedOverlay)
        } else {
            removeSingleWindow()
            applyFourWindowSlots(plan, tintColor)
        }

        val count = plan.activeCount
        _overlayStatus.value = when {
            count == 0 -> "已移除 (无可用遮罩区域)"
            useSingleWindowMode && plan.imeClipped -> "已激活 (单窗·${count}区 · 键盘避让中)"
            useSingleWindowMode -> "已激活 (单窗·${count}区 · taskId=${info.taskId})"
            plan.imeClipped -> "已激活 ($count 条 · 键盘避让中)"
            else -> "已激活 ($count 条 · taskId=${info.taskId})"
        }
    }

    private fun applySingleWindow(
        plan: MaskLayoutPlan,
        screenW: Int,
        screenH: Int,
        tintColor: Int,
        debugRedOverlay: Boolean
    ) {
        if (plan.activeCount == 0 || screenW <= 0 || screenH <= 0) {
            removeSingleWindow()
            return
        }
        for (slot in Slot.entries) {
            removeSlot(slot)
        }

        val targetAlpha = if (debugRedOverlay) {
            maxObscuringOpacity
        } else {
            TRANSPARENT_SINGLE_ALPHA.coerceAtMost(maxObscuringOpacity)
        }

        val existingView = singleView
        val existingParams = singleParams
        if (existingView == null || existingParams == null) {
            val view = SingleMaskView(appContext).apply {
                update(plan.top, plan.bottom, plan.left, plan.right, tintColor)
                setOnTouchListener(MaskTapTouchListener("SINGLE"))
            }
            val params = createSingleOverlayParams(screenW, screenH, targetAlpha)
            var loggedFirstInsets = false
            val listenerProxy = SingleWindowInsetsReflection.createListenerProxy { insetsInfo ->
                val ok = SingleWindowInsetsReflection.applyTouchableRegion(insetsInfo) { region ->
                    view.fillTouchableRegion(region)
                }
                if (ok) {
                    view.insetsCallbackCount++
                    if (!loggedFirstInsets) {
                        loggedFirstInsets = true
                        ShizukuFreeformClient.appendClientLog(
                            "SingleMaskView insets applied (regions=${plan.activeCount}, alpha=$targetAlpha)"
                        )
                    }
                } else {
                    mainHandler.post {
                        fallbackToFourWindowMode("applyTouchableRegion failed")
                    }
                }
            }
            if (listenerProxy == null) {
                fallbackToFourWindowMode("createListenerProxy returned null")
                applyFourWindowSlots(plan, tintColor)
                return
            }

            val vto = view.viewTreeObserver
            if (!SingleWindowInsetsReflection.addListener(vto, listenerProxy)) {
                fallbackToFourWindowMode("addOnComputeInternalInsetsListener failed")
                applyFourWindowSlots(plan, tintColor)
                return
            }

            runCatching {
                windowManager.addView(view, params)
                singleView = view
                singleParams = params
                singleInsetsListenerProxy = listenerProxy
            }.onFailure {
                SingleWindowInsetsReflection.removeListener(vto, listenerProxy)
                ShizukuFreeformClient.appendClientLog(
                    "SingleMaskView addView failed: ${it.javaClass.simpleName}: ${it.message}"
                )
                useSingleWindowMode = false
                applyFourWindowSlots(plan, tintColor)
            }
        } else {
            val rectsChanged = existingView.update(plan.top, plan.bottom, plan.left, plan.right, tintColor)
            val layoutParamsChanged =
                existingParams.width != screenW ||
                    existingParams.height != screenH ||
                    existingParams.alpha != targetAlpha
            if (layoutParamsChanged) {
                existingParams.width = screenW
                existingParams.height = screenH
                existingParams.alpha = targetAlpha
                runCatching {
                    windowManager.updateViewLayout(existingView, existingParams)
                }.onFailure {
                    ShizukuFreeformClient.appendClientLog(
                        "SingleMaskView updateViewLayout failed: ${it.message}"
                    )
                }
                existingView.requestLayout()
            } else if (rectsChanged) {
                existingView.requestLayout()
            }
        }
    }

    private fun removeSingleWindow() {
        val view = singleView
        val proxy = singleInsetsListenerProxy
        singleView = null
        singleParams = null
        singleInsetsListenerProxy = null
        if (view != null) {
            if (proxy != null) {
                SingleWindowInsetsReflection.removeListener(view.viewTreeObserver, proxy)
            }
            runCatching {
                windowManager.removeViewImmediate(view)
            }.onFailure {
                runCatching { windowManager.removeView(view) }
            }
        }
    }

    private fun fallbackToFourWindowMode(reason: String) {
        if (!useSingleWindowMode) return
        useSingleWindowMode = false
        ShizukuFreeformClient.appendClientLog("MaskOverlay fallback to 4-window mode: $reason")
        removeSingleWindow()
        val info = lastInfo
        val settings = lastSettings
        if (info != null && settings != null && activeTaskId > 0) {
            updateOnMain(info, settings)
        }
    }

    private fun applyFourWindowSlots(plan: MaskLayoutPlan, tintColor: Int) {
        applySlot(Slot.TOP, plan.top, tintColor)
        applySlot(Slot.BOTTOM, plan.bottom, tintColor)
        applySlot(Slot.LEFT, plan.left, tintColor)
        applySlot(Slot.RIGHT, plan.right, tintColor)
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
                applyMaskBackground(existingView, bgColor)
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
        if (singleView == null &&
            views.isEmpty() &&
            activeTaskId == -1 &&
            _isEdgeDockedPaused.value == edgeDocked &&
            _overlayStatus.value == reason
        ) {
            return
        }
        activeTaskId = -1
        removeSingleWindow()
        for (slot in Slot.entries) {
            removeSlot(slot)
        }
        _isEdgeDockedPaused.value = edgeDocked
        _overlayStatus.value = reason
    }

    private fun applyMaskBackground(view: View, bgColor: Int) {
        if (bgColor == Color.TRANSPARENT) {
            view.background = null
            view.setWillNotDraw(true)
        } else {
            view.setBackgroundColor(bgColor)
            view.setWillNotDraw(false)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createMaskView(slot: Slot, bgColor: Int): View {
        return View(appContext).apply {
            applyMaskBackground(this, bgColor)
            isClickable = true
            isFocusable = false
            setOnTouchListener(MaskTapTouchListener(slot.name))
        }
    }

    private fun createSingleOverlayParams(
        screenW: Int,
        screenH: Int,
        targetAlpha: Float
    ): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            screenW,
            screenH,
            0,
            0,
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
            alpha = targetAlpha
            title = "FlymeCloseMask_SINGLE"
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

    private class SingleMaskView(context: Context) : View(context) {
        private var topRect: PixelRect? = null
        private var bottomRect: PixelRect? = null
        private var leftRect: PixelRect? = null
        private var rightRect: PixelRect? = null
        private var debugColor: Int = Color.TRANSPARENT
        private val debugPaint = Paint().apply {
            style = Paint.Style.FILL
        }

        @Volatile
        var insetsCallbackCount: Int = 0

        init {
            background = null
            setWillNotDraw(true)
            isClickable = true
            isFocusable = false
        }

        fun update(
            top: PixelRect?,
            bottom: PixelRect?,
            left: PixelRect?,
            right: PixelRect?,
            bgColor: Int
        ): Boolean {
            val rectsChanged =
                top != topRect ||
                    bottom != bottomRect ||
                    left != leftRect ||
                    right != rightRect
            val colorChanged = bgColor != debugColor
            topRect = top
            bottomRect = bottom
            leftRect = left
            rightRect = right
            debugColor = bgColor
            if (colorChanged) {
                background = null
                if (bgColor == Color.TRANSPARENT) {
                    setWillNotDraw(true)
                } else {
                    debugPaint.color = bgColor
                    setWillNotDraw(false)
                }
                invalidate()
            } else if (rectsChanged && bgColor != Color.TRANSPARENT) {
                invalidate()
            }
            return rectsChanged
        }

        fun fillTouchableRegion(region: Region) {
            region.setEmpty()
            unionIfPositive(region, topRect)
            unionIfPositive(region, bottomRect)
            unionIfPositive(region, leftRect)
            unionIfPositive(region, rightRect)
        }

        override fun onDraw(canvas: Canvas) {
            if (debugColor == Color.TRANSPARENT) return
            drawRectIfPositive(canvas, topRect)
            drawRectIfPositive(canvas, bottomRect)
            drawRectIfPositive(canvas, leftRect)
            drawRectIfPositive(canvas, rightRect)
        }

        private fun unionIfPositive(region: Region, rect: PixelRect?) {
            if (rect != null && rect.isValidPositive) {
                region.op(rect.left, rect.top, rect.right, rect.bottom, Region.Op.UNION)
            }
        }

        private fun drawRectIfPositive(canvas: Canvas, rect: PixelRect?) {
            if (rect != null && rect.isValidPositive) {
                canvas.drawRect(
                    rect.left.toFloat(),
                    rect.top.toFloat(),
                    rect.right.toFloat(),
                    rect.bottom.toFloat(),
                    debugPaint
                )
            }
        }
    }

    private object SingleWindowInsetsReflection {
        private val listenerClass: Class<*>?
        private val addListenerMethod: Method?
        private val removeListenerMethod: Method?
        private val setTouchableInsetsMethod: Method?
        private val touchableRegionField: Field?
        private val touchableInsetsRegionConst: Int

        init {
            var lClass: Class<*>? = null
            var addM: Method? = null
            var remM: Method? = null
            var setM: Method? = null
            var regionF: Field? = null
            var regionConst = 3
            runCatching {
                lClass = Class.forName("android.view.ViewTreeObserver\$OnComputeInternalInsetsListener")
                val infoClass = Class.forName("android.view.ViewTreeObserver\$InternalInsetsInfo")
                addM = ViewTreeObserver::class.java.getMethod("addOnComputeInternalInsetsListener", lClass)
                remM = ViewTreeObserver::class.java.getMethod("removeOnComputeInternalInsetsListener", lClass)
                setM = infoClass.getMethod("setTouchableInsets", Int::class.javaPrimitiveType)
                regionF = infoClass.getDeclaredField("touchableRegion").apply { isAccessible = true }
                regionConst = runCatching {
                    infoClass.getField("TOUCHABLE_INSETS_REGION").getInt(null)
                }.getOrDefault(3)
            }
            listenerClass = lClass
            addListenerMethod = addM
            removeListenerMethod = remM
            setTouchableInsetsMethod = setM
            touchableRegionField = regionF
            touchableInsetsRegionConst = regionConst
        }

        val isAvailable: Boolean
            get() = listenerClass != null &&
                addListenerMethod != null &&
                removeListenerMethod != null &&
                setTouchableInsetsMethod != null &&
                touchableRegionField != null

        fun createListenerProxy(onCompute: (Any) -> Unit): Any? {
            val cls = listenerClass ?: return null
            return runCatching {
                Proxy.newProxyInstance(cls.classLoader, arrayOf(cls)) { proxy, method, args ->
                    when (method.name) {
                        "onComputeInternalInsets" -> {
                            val info = args?.firstOrNull()
                            if (info != null) {
                                onCompute(info)
                            }
                            null
                        }
                        "toString" -> "FlymeCloseInternalInsetsListener"
                        "hashCode" -> System.identityHashCode(proxy)
                        "equals" -> args?.firstOrNull() === proxy
                        else -> null
                    }
                }
            }.getOrNull()
        }

        fun addListener(vto: ViewTreeObserver, listenerProxy: Any): Boolean {
            if (!vto.isAlive) return false
            val method = addListenerMethod ?: return false
            return runCatching {
                method.invoke(vto, listenerProxy)
                true
            }.getOrDefault(false)
        }

        fun removeListener(vto: ViewTreeObserver, listenerProxy: Any) {
            if (!vto.isAlive) return
            val method = removeListenerMethod ?: return
            runCatching {
                method.invoke(vto, listenerProxy)
            }
        }

        fun applyTouchableRegion(insetsInfo: Any, fillRegion: (Region) -> Unit): Boolean {
            val field = touchableRegionField ?: return false
            val method = setTouchableInsetsMethod ?: return false
            return runCatching {
                val region = field.get(insetsInfo) as? Region ?: return false
                fillRegion(region)
                method.invoke(insetsInfo, touchableInsetsRegionConst)
                true
            }.getOrDefault(false)
        }
    }

    private inner class MaskTapTouchListener(private val slotLabel: String) : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var downTimeMs = 0L
        private var isTapCandidate = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (v is SingleMaskView && v.insetsCallbackCount == 0) {
                        fallbackToFourWindowMode("insets callback never fired before touch")
                        return false
                    }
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
                        val dx = event.rawX - downX
                        val dy = event.rawY - downY
                        if (dx * dx + dy * dy > touchSlopSq) {
                            isTapCandidate = false
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val elapsed = SystemClock.uptimeMillis() - downTimeMs
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    val distSq = dx * dx + dy * dy
                    val isCleanTap = isTapCandidate &&
                        distSq <= touchSlopSq &&
                        elapsed < MAX_TAP_DURATION_MS
                    isTapCandidate = false

                    val targetTaskId = activeTaskId
                    if (isCleanTap && targetTaskId > 0) {
                        val distPx = sqrt(distSq).roundToInt()
                        recentlyClosedTaskId = targetTaskId
                        recentlyClosedUntilMs = SystemClock.uptimeMillis() + CLOSE_COOLDOWN_MS
                        ShizukuFreeformClient.appendClientLog(
                            "Mask($slotLabel) clean tap (${elapsed}ms, d=${distPx}px) -> close taskId=$targetTaskId"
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
        // Disabled on Android 16: full-screen overlay frame triggers FLAG_WINDOW_IS_OBSCURED (f=0x1)
        // on touches inside the freeform hole, and low alpha (< threshold) drops outside taps.
        private const val ENABLE_SINGLE_WINDOW_MODE = false
        private const val TRANSPARENT_SINGLE_ALPHA = 0.01f
        private const val MAX_OBSCURING_OPACITY_CAP = 0.8f
        private const val DEBUG_RED_COLOR = 0x33FF0000
        private const val MAX_TAP_DURATION_MS = 300L
        private const val CLOSE_COOLDOWN_MS = 450L
        private const val IME_SAFETY_BUFFER_DP = 10
    }
}
