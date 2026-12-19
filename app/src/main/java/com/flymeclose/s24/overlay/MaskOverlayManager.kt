package com.flymeclose.s24.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import com.flymeclose.s24.R
import com.flymeclose.s24.aidl.FreeformWindowInfo
import com.flymeclose.s24.data.OverlaySettings
import com.flymeclose.s24.shizuku.PixelRect
import com.flymeclose.s24.shizuku.ShizukuFreeformClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.reflect.Field
import java.util.EnumMap
import kotlin.math.roundToInt

enum class MaskPauseReason {
    NONE,
    EDGE_DOCKED,
    WHITELISTED,
    MULTI_FREEFORM,
    IME_HIDDEN,
    SYSTEM_OVERLAY_HIDDEN
}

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
    private val vibrator: Vibrator? = appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
    private val mainHandler = Handler(Looper.getMainLooper())
    private val viewConfig = ViewConfiguration.get(appContext)
    private val touchSlop = viewConfig.scaledTouchSlop.toFloat()
    private val doubleTapGate = DoubleTapGate(viewConfig.scaledDoubleTapSlop.toFloat())

    private val views = EnumMap<Slot, View>(Slot::class.java)
    private val layoutParams = EnumMap<Slot, WindowManager.LayoutParams>(Slot::class.java)
    private val lastBgColors = EnumMap<Slot, Int>(Slot::class.java)

    private var activeTaskId: Int = -1
    private val cooldownTracker = CloseCooldownTracker(CLOSE_COOLDOWN_MS)
    private val postDismissShield = PostDismissShieldTracker(POST_DISMISS_SHIELD_MS)
    private var lastPendingInfo: FreeformWindowInfo? = null
    private var lastPendingSettings: OverlaySettings? = null
    private var lastPlanImeClipped: Boolean = false
    private var pendingCooldownRetry: Runnable? = null
    private var pendingDismissShieldRelease: Runnable? = null
    private var cachedOverlayGranted: Boolean = Settings.canDrawOverlays(appContext)
    private var lastOverlayPermCheckMs: Long = SystemClock.uptimeMillis()

    @Volatile
    private var doubleTapToClose: Boolean = false

    @Volatile
    private var hapticFeedbackEnabled: Boolean = false

    private val _overlayStatus = MutableStateFlow(appContext.getString(R.string.mask_status_removed))
    val overlayStatus: StateFlow<String> = _overlayStatus.asStateFlow()

    private val _pauseReason = MutableStateFlow(MaskPauseReason.NONE)
    val pauseReason: StateFlow<MaskPauseReason> = _pauseReason.asStateFlow()

    fun update(info: FreeformWindowInfo, settings: OverlaySettings) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            updateOnMain(info, settings)
        } else {
            mainHandler.post { updateOnMain(info, settings) }
        }
    }

    fun hideAll(reason: String = appContext.getString(R.string.mask_status_removed)) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            hideAllInternal(reason)
        } else {
            mainHandler.post { hideAllInternal(reason) }
        }
    }

    fun clearCloseCooldown(taskId: Int) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cancelCooldownRetry()
            cooldownTracker.clear(taskId)
            cancelDismissShield(taskId)
        } else {
            mainHandler.post {
                cancelCooldownRetry()
                cooldownTracker.clear(taskId)
                cancelDismissShield(taskId)
            }
        }
    }

    private fun cancelCooldownRetry() {
        pendingCooldownRetry?.let { mainHandler.removeCallbacks(it) }
        pendingCooldownRetry = null
    }

    private fun cancelDismissShield(taskId: Int = -1) {
        if (taskId <= 0 || postDismissShield.isShieldingTask(taskId)) {
            pendingDismissShieldRelease?.let { mainHandler.removeCallbacks(it) }
            pendingDismissShieldRelease = null
            postDismissShield.clear(taskId)
        }
    }

    private fun armDismissShield(taskId: Int, nowMs: Long) {
        cancelCooldownRetry()
        cancelDismissShield()
        lastPendingInfo = null
        lastPendingSettings = null
        doubleTapGate.reset()
        activeTaskId = -1
        postDismissShield.arm(taskId, nowMs)
        _pauseReason.value = MaskPauseReason.NONE
        _overlayStatus.value = appContext.getString(R.string.mask_status_dismissing)
        val release = Runnable {
            pendingDismissShieldRelease = null
            postDismissShield.clear()
            val latestInfo = lastPendingInfo
            val latestSettings = lastPendingSettings
            if (latestInfo != null && latestInfo.hasFreeform && latestSettings != null) {
                updateOnMain(latestInfo, latestSettings)
            } else {
                hideAllInternal(appContext.getString(R.string.mask_status_no_freeform))
            }
        }
        pendingDismissShieldRelease = release
        mainHandler.postDelayed(release, POST_DISMISS_SHIELD_MS)
    }

    private fun hasOverlayPermission(nowMs: Long): Boolean {
        if (views.isEmpty() ||
            !cachedOverlayGranted ||
            nowMs - lastOverlayPermCheckMs >= OVERLAY_PERM_RECHECK_MS
        ) {
            cachedOverlayGranted = Settings.canDrawOverlays(appContext)
            lastOverlayPermCheckMs = nowMs
        }
        return cachedOverlayGranted
    }

    private fun updateOnMain(
        info: FreeformWindowInfo,
        settings: OverlaySettings
    ) {
        cancelCooldownRetry()
        doubleTapToClose = settings.doubleTapToClose
        hapticFeedbackEnabled = settings.hapticFeedbackEnabled

        val now = SystemClock.uptimeMillis()
        if (!hasOverlayPermission(now)) {
            hideAllInternal(appContext.getString(R.string.mask_status_no_overlay_perm))
            return
        }
        if (postDismissShield.shouldDeferUpdate(info.hasFreeform, info.taskId, now)) {
            if (info.hasFreeform && info.taskId > 0) {
                lastPendingInfo = info
                lastPendingSettings = settings
            } else {
                lastPendingInfo = null
                lastPendingSettings = null
            }
            return
        }
        cancelDismissShield()
        if (!info.hasFreeform || info.taskId <= 0) {
            hideAllInternal(appContext.getString(R.string.mask_status_no_freeform))
            return
        }
        val remainingCooldownMs = cooldownTracker.remainingMs(info.taskId, now)
        if (remainingCooldownMs > 0L) {
            hideAllInternal(
                reason = appContext.getString(R.string.mask_status_cooldown, info.taskId),
                clearPendingCooldownState = false
            )
            lastPendingInfo = info
            lastPendingSettings = settings
            val expectedTaskId = info.taskId
            val retry = Runnable {
                pendingCooldownRetry = null
                val latestInfo = lastPendingInfo ?: return@Runnable
                val latestSettings = lastPendingSettings ?: return@Runnable
                if (latestInfo.hasFreeform && latestInfo.taskId == expectedTaskId) {
                    updateOnMain(latestInfo, latestSettings)
                }
            }
            pendingCooldownRetry = retry
            mainHandler.postDelayed(retry, remainingCooldownMs + COOLDOWN_RETRY_BUFFER_MS)
            return
        }
        lastPendingInfo = info
        lastPendingSettings = settings
        if (settings.pauseOnMultiFreeform && info.inScreenFreeformCount >= 2) {
            hideAllInternal(
                appContext.getString(R.string.mask_status_multi_freeform, info.inScreenFreeformCount),
                pauseReason = MaskPauseReason.MULTI_FREEFORM
            )
            return
        }
        if (info.packageName.isNotBlank() && info.packageName in settings.excludedPackages) {
            hideAllInternal(
                appContext.getString(R.string.mask_status_whitelisted, info.packageName),
                pauseReason = MaskPauseReason.WHITELISTED
            )
            return
        }

        val metrics = windowManager.maximumWindowMetrics
        val screenBounds = metrics.bounds
        val screenW = screenBounds.width()
        val screenH = screenBounds.height()
        val windowInsets = metrics.windowInsets
        val systemBars = windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
        )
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
            imeSafetyBufferPx = imeBufferPx,
            systemBarInsetTopPx = systemBars.top,
            // Exclude only navigationBars.bottom (not mandatorySystemGestures.bottom): in gestural
            // no-hint mode navigationBars.bottom is 0 while mandatorySystemGestures.bottom is ~31dp,
            // carving a dead zone over bottom tab bars, whereas swipe-up gestures are intercepted
            // by the system SPY gesture monitor above overlays and drags are ignored by the mask.
            systemBarInsetBottomPx = systemBars.bottom,
            systemBarInsetLeftPx = systemBars.left,
            systemBarInsetRightPx = systemBars.right
        )

        if (plan.hiddenForEdgeDock) {
            hideAllInternal(
                appContext.getString(R.string.mask_status_edge_docked),
                pauseReason = MaskPauseReason.EDGE_DOCKED
            )
            return
        }
        if (plan.hiddenForIme) {
            hideAllInternal(
                appContext.getString(R.string.mask_status_ime_hidden),
                pauseReason = MaskPauseReason.IME_HIDDEN
            )
            return
        }
        if (activeTaskId != info.taskId || !settings.doubleTapToClose) {
            doubleTapGate.reset()
        }

        activeTaskId = info.taskId
        val tintColor = if (settings.debugRedOverlay) DEBUG_RED_COLOR else Color.TRANSPARENT
        val keepWarmWhenEmpty = info.imeVisible
        val prioritizeBottomFirst = lastPlanImeClipped && !plan.imeClipped
        if (!applyFourWindowSlots(
                plan = plan,
                tintColor = tintColor,
                keepWarmWhenEmpty = keepWarmWhenEmpty,
                prioritizeBottomFirst = prioritizeBottomFirst
            )
        ) {
            return
        }
        lastPlanImeClipped = plan.imeClipped

        val count = plan.activeCount
        if (info.overlayForceHidden) {
            _pauseReason.value = MaskPauseReason.SYSTEM_OVERLAY_HIDDEN
            _overlayStatus.value = if (info.overlayHiddenByPackage.isNotBlank()) {
                appContext.getString(R.string.mask_status_system_restricted_pkg, info.overlayHiddenByPackage)
            } else {
                appContext.getString(R.string.mask_status_system_restricted)
            }
            return
        }

        _pauseReason.value = MaskPauseReason.NONE
        _overlayStatus.value = when {
            count == 0 -> appContext.getString(R.string.mask_status_no_usable_area)
            plan.imeClipped -> appContext.getString(R.string.mask_status_active_ime_clipped, count)
            else -> appContext.getString(R.string.mask_status_active, count, info.taskId)
        }
    }

    // Use 4 separate non-overlapping perimeter windows instead of a fullscreen overlay with
    // TOUCHABLE_INSETS_REGION: Android 16 marks touches inside the cutout hole with
    // FLAG_WINDOW_IS_OBSCURED and drops low-alpha outside taps as untrusted.
    private fun applyFourWindowSlots(
        plan: MaskLayoutPlan,
        tintColor: Int,
        keepWarmWhenEmpty: Boolean,
        prioritizeBottomFirst: Boolean
    ): Boolean {
        val slots = if (prioritizeBottomFirst) {
            arrayOf(
                Slot.BOTTOM to plan.bottom,
                Slot.RIGHT to plan.right,
                Slot.LEFT to plan.left,
                Slot.TOP to plan.top
            )
        } else {
            arrayOf(
                Slot.TOP to plan.top,
                Slot.BOTTOM to plan.bottom,
                Slot.LEFT to plan.left,
                Slot.RIGHT to plan.right
            )
        }
        for ((slot, rect) in slots) {
            if (!applySlot(slot, rect, tintColor, keepWarmWhenEmpty)) {
                return false
            }
        }
        return true
    }

    private fun applySlot(
        slot: Slot,
        rect: PixelRect?,
        bgColor: Int,
        keepWarmWhenEmpty: Boolean
    ): Boolean {
        if (rect == null || !rect.isValidPositive) {
            val existing = views[slot]
            if (keepWarmWhenEmpty && existing != null) {
                if (existing.visibility != View.GONE) {
                    existing.visibility = View.GONE
                }
            } else {
                removeSlot(slot)
            }
            return true
        }

        val existingView = views[slot]
        val existingParams = layoutParams[slot]
        if (existingView == null || existingParams == null) {
            val view = createMaskView(slot, bgColor)
            val params = createOverlayParams(slot, rect)
            val result = runCatching {
                windowManager.addView(view, params)
                views[slot] = view
                layoutParams[slot] = params
                lastBgColors[slot] = bgColor
            }
            result.onFailure { err ->
                ShizukuFreeformClient.appendClientLog(
                    "MaskOverlay addView($slot) failed: ${err.javaClass.simpleName}: ${err.message}"
                )
                if (err is WindowManager.BadTokenException || err is SecurityException) {
                    cachedOverlayGranted = Settings.canDrawOverlays(appContext)
                    lastOverlayPermCheckMs = SystemClock.uptimeMillis()
                    if (!cachedOverlayGranted) {
                        hideAllInternal(appContext.getString(R.string.mask_status_no_overlay_perm))
                        return false
                    }
                }
            }
        } else {
            if (lastBgColors[slot] != bgColor) {
                applyMaskBackground(existingView, bgColor)
                lastBgColors[slot] = bgColor
            }
            if (existingView.visibility != View.VISIBLE) {
                existingView.visibility = View.VISIBLE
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
        return true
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

    private fun hideAllInternal(
        reason: String,
        pauseReason: MaskPauseReason = MaskPauseReason.NONE,
        clearPendingCooldownState: Boolean = true
    ) {
        cancelCooldownRetry()
        cancelDismissShield()
        if (clearPendingCooldownState) {
            lastPendingInfo = null
            lastPendingSettings = null
        }
        lastPlanImeClipped = false
        doubleTapGate.reset()
        if (views.isEmpty() &&
            activeTaskId == -1 &&
            _pauseReason.value == pauseReason &&
            _overlayStatus.value == reason
        ) {
            return
        }
        activeTaskId = -1
        for (slot in Slot.entries) {
            removeSlot(slot)
        }
        _pauseReason.value = pauseReason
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
            windowAnimations = 0
            applyNoMoveAnimationFlag(this)
            title = "FlymeCloseMask_${slot.name}"
        }
    }

    private fun applyNoMoveAnimationFlag(params: WindowManager.LayoutParams) {
        if (!privateFlagsProbeDone) {
            privateFlagsProbeDone = true
            privateFlagsField = runCatching {
                WindowManager.LayoutParams::class.java.getDeclaredField("privateFlags").apply {
                    isAccessible = true
                }
            }.getOrNull()
        }
        val field = privateFlagsField ?: return
        runCatching {
            val current = field.getInt(params)
            field.setInt(params, current or PRIVATE_FLAG_NO_MOVE_ANIMATION)
        }
    }

    private inner class MaskTapTouchListener(private val slotLabel: String) : View.OnTouchListener {
        private val recognizer = MaskTapGestureRecognizer(touchSlop, MAX_TAP_DURATION_MS)

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            if (postDismissShield.isShielding(SystemClock.uptimeMillis())) {
                recognizer.onCancel()
                return true
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    recognizer.onDown(event.rawX, event.rawY, SystemClock.uptimeMillis())
                    return true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    recognizer.onPointerDown()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    recognizer.onMove(event.rawX, event.rawY)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val nowMs = SystemClock.uptimeMillis()
                    val tap = recognizer.onUp(event.rawX, event.rawY, nowMs, activeTaskId)
                    if (tap != null) {
                        val confirmed = doubleTapGate.onCleanTap(
                            taskId = tap.taskId,
                            x = event.rawX,
                            y = event.rawY,
                            nowMs = nowMs,
                            requireDoubleTap = doubleTapToClose
                        )
                        if (!confirmed) {
                            ShizukuFreeformClient.appendClientLog(
                                "Mask($slotLabel) first tap armed for double-tap (taskId=${tap.taskId})"
                            )
                            return true
                        }
                        cooldownTracker.markClosed(tap.taskId, nowMs)
                        // Dispatch the dismiss Binder IPC immediately and keep masks briefly as a
                        // silent touch shield so rapid follow-up taps during the OEM close animation
                        // do not pass through to the newly focused underlying app.
                        onOutsideTapClose(tap.taskId)
                        performDismissHaptic(v)
                        ShizukuFreeformClient.appendClientLog(
                            "Mask($slotLabel) clean tap (${tap.elapsedMs}ms, d=${tap.distancePx}px) -> dismiss taskId=${tap.taskId}"
                        )
                        armDismissShield(tap.taskId, nowMs)
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    recognizer.onCancel()
                    return true
                }
                else -> return true
            }
        }
    }

    private fun performDismissHaptic(view: View) {
        if (!hapticFeedbackEnabled) return
        val vib = vibrator
        if (vib != null && vib.hasVibrator()) {
            val played = runCatching {
                val effect = VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                val attrs = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
                vib.vibrate(effect, attrs)
                true
            }.getOrDefault(false)
            if (played) return
        }
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }

    companion object {
        private const val DEBUG_RED_COLOR = 0x33FF0000
        private const val MAX_TAP_DURATION_MS = MaskTapGestureRecognizer.DEFAULT_MAX_TAP_DURATION_MS
        private const val CLOSE_COOLDOWN_MS = CloseCooldownTracker.DEFAULT_CLOSE_COOLDOWN_MS
        private const val POST_DISMISS_SHIELD_MS = PostDismissShieldTracker.DEFAULT_POST_DISMISS_SHIELD_MS
        private const val COOLDOWN_RETRY_BUFFER_MS = 15L
        private const val OVERLAY_PERM_RECHECK_MS = 5000L
        private const val IME_SAFETY_BUFFER_DP = 10
        private const val PRIVATE_FLAG_NO_MOVE_ANIMATION = 0x00000040

        @Volatile
        private var privateFlagsProbeDone = false

        @Volatile
        private var privateFlagsField: Field? = null
    }
}
