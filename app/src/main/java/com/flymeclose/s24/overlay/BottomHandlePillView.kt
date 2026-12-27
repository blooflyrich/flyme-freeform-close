package com.flymeclose.s24.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Lightweight dual-contrast Flyme-style pill indicator rendered inside the
 * optional bottom handle bar overlay window.
 *
 * Uses internal paint-level [visualAlpha] modulation rather than View/Window alpha
 * so Android 16 InputDispatcher always sees window alpha = 1.0 and never drops
 * direct touches on the handle as untrusted low-opacity overlays.
 */
class BottomHandlePillView(context: Context) : View(context) {

    private val density = context.resources.displayMetrics.density
    private val restWidthPx = REST_WIDTH_DP * density
    private val armedExtraWidthPx = ARMED_EXTRA_WIDTH_DP * density
    private val minWidthPx = MIN_WIDTH_DP * density
    private val horizontalPaddingPx = HORIZONTAL_PADDING_DP * density
    private val pillHeightPx = PILL_HEIGHT_DP * density
    private val restTopPx = REST_TOP_DP * density
    private val maxOffsetUpPx = MAX_OFFSET_UP_DP * density
    private val maxOffsetDownPx = MAX_OFFSET_DOWN_DP * density
    private val strokeWidthPx = STROKE_WIDTH_DP * density

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokeWidthPx
    }
    private val pillRect = RectF()
    private val strokeRect = RectF()
    private val interpolator = DecelerateInterpolator()

    private var pressed = false
    private var armed = false
    private var dragOffsetYPx = 0f
    private var visualAlpha = 1f
    private var lastFillColor = 0
    private var lastFillAlpha = -1
    private var lastStrokeColor = 0
    private var lastStrokeAlpha = -1
    private var visualAlphaAnimator: ValueAnimator? = null
    private var debugTintEnabled = false

    init {
        isClickable = true
        isFocusable = false
        setWillNotDraw(false)
        applyPaintColors()
    }

    fun setVisualAlphaImmediate(alpha: Float) {
        cancelAnimations()
        val clamped = alpha.coerceIn(0f, 1f)
        if (visualAlpha == clamped) return
        visualAlpha = clamped
        if (applyPaintColors()) {
            invalidate()
        }
    }

    fun fadeVisualAlphaTo(targetAlpha: Float, durationMs: Long) {
        val clamped = targetAlpha.coerceIn(0f, 1f)
        cancelAnimations()
        if (abs(visualAlpha - clamped) <= 0.01f || durationMs <= 0L) {
            if (visualAlpha != clamped) {
                visualAlpha = clamped
                if (applyPaintColors()) {
                    invalidate()
                }
            }
            return
        }
        val start = visualAlpha
        visualAlphaAnimator = ValueAnimator.ofFloat(start, clamped).apply {
            duration = durationMs
            this.interpolator = this@BottomHandlePillView.interpolator
            addUpdateListener { anim ->
                visualAlpha = anim.animatedValue as Float
                if (applyPaintColors()) {
                    invalidate()
                }
            }
            start()
        }
    }

    fun cancelAnimations() {
        visualAlphaAnimator?.cancel()
        visualAlphaAnimator = null
    }

    fun setDragVisual(pressed: Boolean, dragOffsetYPx: Float, armed: Boolean) {
        val clampedOffset = dragOffsetYPx.coerceIn(-maxOffsetUpPx, maxOffsetDownPx)
        if (this.pressed == pressed &&
            this.armed == armed &&
            this.dragOffsetYPx == clampedOffset
        ) {
            return
        }
        this.pressed = pressed
        this.armed = armed
        this.dragOffsetYPx = clampedOffset
        applyPaintColors()
        invalidate()
    }

    fun resetDragVisual() {
        setDragVisual(pressed = false, dragOffsetYPx = 0f, armed = false)
    }

    fun setDebugTint(enabled: Boolean) {
        if (debugTintEnabled == enabled) return
        debugTintEnabled = enabled
        if (enabled) {
            setBackgroundColor(DEBUG_BLUE_COLOR)
        } else {
            background = null
        }
        invalidate()
    }

    private fun applyPaintColors(): Boolean {
        val baseFill = when {
            armed -> FILL_COLOR_ARMED
            pressed -> FILL_COLOR_PRESSED
            else -> FILL_COLOR_REST
        }
        val baseStroke = if (armed) STROKE_COLOR_ARMED else STROKE_COLOR_REST
        val newFillAlpha = (Color.alpha(baseFill) * visualAlpha).roundToInt().coerceIn(0, 255)
        val newStrokeAlpha = (Color.alpha(baseStroke) * visualAlpha).roundToInt().coerceIn(0, 255)
        if (baseFill == lastFillColor &&
            newFillAlpha == lastFillAlpha &&
            baseStroke == lastStrokeColor &&
            newStrokeAlpha == lastStrokeAlpha
        ) {
            return false
        }
        lastFillColor = baseFill
        lastFillAlpha = newFillAlpha
        lastStrokeColor = baseStroke
        lastStrokeAlpha = newStrokeAlpha
        fillPaint.color = baseFill
        fillPaint.alpha = newFillAlpha
        strokePaint.color = baseStroke
        strokePaint.alpha = newStrokeAlpha
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visualAlpha <= 0.005f) return

        val availableWidth = (width - horizontalPaddingPx * 2f).coerceAtLeast(0f)
        if (availableWidth <= 0f || height <= 0) return

        val desiredWidth = restWidthPx + if (armed) armedExtraWidthPx else 0f
        val pillWidth = desiredWidth.coerceAtMost(availableWidth).coerceAtLeast(
            minWidthPx.coerceAtMost(availableWidth)
        )
        val left = (width - pillWidth) * 0.5f
        val maxTop = (height - pillHeightPx - strokeWidthPx).coerceAtLeast(strokeWidthPx)
        val top = (restTopPx + dragOffsetYPx).coerceIn(strokeWidthPx, maxTop)
        val right = left + pillWidth
        val bottom = top + pillHeightPx
        val radius = pillHeightPx * 0.5f

        val halfStroke = strokeWidthPx * 0.5f
        strokeRect.set(left - halfStroke, top - halfStroke, right + halfStroke, bottom + halfStroke)
        canvas.drawRoundRect(strokeRect, radius + halfStroke, radius + halfStroke, strokePaint)

        pillRect.set(left, top, right, bottom)
        canvas.drawRoundRect(pillRect, radius, radius, fillPaint)
    }

    companion object {
        private const val REST_WIDTH_DP = 56f
        private const val ARMED_EXTRA_WIDTH_DP = 10f
        private const val MIN_WIDTH_DP = 28f
        private const val HORIZONTAL_PADDING_DP = 8f
        private const val PILL_HEIGHT_DP = 3.2f
        private const val REST_TOP_DP = 5.5f
        private const val MAX_OFFSET_UP_DP = 5f
        private const val MAX_OFFSET_DOWN_DP = 6f
        private const val STROKE_WIDTH_DP = 0.75f

        private const val FILL_COLOR_REST = 0x99FFFFFF.toInt()
        private const val FILL_COLOR_PRESSED = 0xEBFFFFFF.toInt()
        private const val FILL_COLOR_ARMED = Color.WHITE
        private const val STROKE_COLOR_REST = 0x26000000
        private const val STROKE_COLOR_ARMED = 0x4D000000
        private const val DEBUG_BLUE_COLOR = 0x330088FF
    }
}
