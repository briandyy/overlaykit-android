package dev.overlaykit.widgets

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CompoundButton
import dev.overlaykit.core.ColorScheme
import dev.overlaykit.platform.Platform
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Switch drawn the same way on every Android version (API 21–37), so the toolkit does not
 * inherit each OEM's framework Switch look.
 * Off: outlined track + small outline-colored thumb (≥ 3:1 non-text contrast, Material 3 style).
 * On: accent track + larger thumb. Extends CompoundButton, so checked state, click handling and
 * TalkBack semantics come from the platform.
 */
@SuppressLint("ViewConstructor")
internal class OkSwitch(context: Context, private val s: ColorScheme) : CompoundButton(context) {
    private val d = resources.displayMetrics.density
    private val trackW = 46 * d
    private val trackH = 28 * d
    private val track = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.6f * d }
    private val thumb = Paint(Paint.ANTI_ALIAS_FLAG)
    private var progress = 0f // 0 = off, 1 = on
    private var anim: ValueAnimator? = null

    init {
        buttonDrawable = null
        background = null
        minimumWidth = (52 * d).roundToInt()
        minimumHeight = (48 * d).roundToInt()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize((52 * d).roundToInt(), widthMeasureSpec), resolveSize((48 * d).roundToInt(), heightMeasureSpec))
    }

    override fun setChecked(checked: Boolean) {
        val changed = checked != isChecked
        super.setChecked(checked)
        val target = if (checked) 1f else 0f
        if (!changed && progress == target) return
        anim?.cancel()
        if (!isAttachedToWindow || width == 0 || Platform.animationsDisabled(context)) {
            progress = target
            invalidate()
            return
        }
        anim = ValueAnimator.ofFloat(progress, target).apply {
            duration = 140
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        progress = if (isChecked) 1f else 0f
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val left = (width - trackW) / 2f
        val top = (height - trackH) / 2f
        track.set(left, top, left + trackW, top + trackH)
        val r = trackH / 2f
        val enabledAlpha = if (isEnabled) 255 else 96
        fill.color = blend(s.sunken, s.accent, progress)
        fill.alpha = enabledAlpha
        canvas.drawRoundRect(track, r, r, fill)
        if (progress < 1f) {
            outline.color = s.borderStrong
            outline.alpha = ((1f - progress) * enabledAlpha).roundToInt()
            val inset = outline.strokeWidth / 2f
            canvas.drawRoundRect(track.left + inset, track.top + inset, track.right - inset, track.bottom - inset, r, r, outline)
        }
        val thumbR = (8f + 3f * progress) * d
        val cxOff = track.left + r
        val cxOn = track.right - r
        thumb.color = blend(s.borderStrong, s.onAccent, progress)
        thumb.alpha = enabledAlpha
        canvas.drawCircle(cxOff + (cxOn - cxOff) * progress, track.centerY(), thumbR, thumb)
    }

    /** User toggles get a light tick (follows the system "touch feedback" setting). */
    override fun toggle() {
        super.toggle()
        performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.Switch"
}

/** Rounded check box drawn identically on every version; CompoundButton semantics. */
@SuppressLint("ViewConstructor")
internal class OkCheck(context: Context, private val s: ColorScheme) : CompoundButton(context) {
    private val d = resources.displayMetrics.density
    private val box = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * d
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    init {
        buttonDrawable = null
        background = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = (48 * d).roundToInt()
        setMeasuredDimension(resolveSize(size, widthMeasureSpec), resolveSize(size, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val size = 20 * d
        val l = (width - size) / 2f
        val t = (height - size) / 2f
        box.set(l, t, l + size, t + size)
        val r = 6 * d
        val a = if (isEnabled) 255 else 96
        if (isChecked) {
            paint.style = Paint.Style.FILL
            paint.color = s.accent
            paint.alpha = a
            canvas.drawRoundRect(box, r, r, paint)
            mark.color = s.onAccent
            mark.alpha = a
            path.reset()
            path.moveTo(l + size * 0.27f, t + size * 0.52f)
            path.lineTo(l + size * 0.44f, t + size * 0.68f)
            path.lineTo(l + size * 0.74f, t + size * 0.34f)
            canvas.drawPath(path, mark)
        } else {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.8f * d
            paint.color = s.borderStrong
            paint.alpha = a
            val i = paint.strokeWidth / 2f
            canvas.drawRoundRect(box.left + i, box.top + i, box.right - i, box.bottom - i, r, r, paint)
        }
    }

    override fun toggle() {
        super.toggle()
        performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.CheckBox"
}

/**
 * Compact slider (6dp track, 20dp thumb, 40dp touch height) with SeekBar accessibility:
 * range info, scroll forward/backward, set-progress (API 24+) and D-pad adjustment.
 * Values are integer positions 0..[max]; mapping to real units is done by the caller.
 */
@SuppressLint("ViewConstructor")
internal class OkSlider(context: Context, private val s: ColorScheme) : View(context) {
    var max: Int = 100
        set(v) { field = v.coerceAtLeast(1); position = position.coerceIn(0, field); invalidate() }
    var position: Int = 0
        private set
    var onStart: (() -> Unit)? = null
    var onChange: ((Int, fromUser: Boolean) -> Unit)? = null
    var onStop: (() -> Unit)? = null
    var stateText: (() -> CharSequence)? = null

    private val d = resources.displayMetrics.density
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * d }
    private val rect = RectF()
    private val thumbR = 10 * d
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var dragging = false

    init {
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun setPosition(p: Int) {
        val v = p.coerceIn(0, max)
        if (v == position) return
        position = v
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize((200 * d).roundToInt(), widthMeasureSpec), resolveSize((36 * d).roundToInt(), heightMeasureSpec))
    }

    private fun usableLeft() = paddingLeft + thumbR
    private fun usableRight() = width - paddingRight - thumbR

    override fun onDraw(canvas: Canvas) {
        val cy = height / 2f
        val h = 6 * d
        val a = if (isEnabled) 255 else 96
        val left = usableLeft()
        val right = usableRight()
        val x = left + (right - left) * (position.toFloat() / max)
        trackPaint.color = s.sunken
        trackPaint.alpha = a
        rect.set(left - thumbR / 2, cy - h / 2, right + thumbR / 2, cy + h / 2)
        canvas.drawRoundRect(rect, h / 2, h / 2, trackPaint)
        trackPaint.color = s.accent
        trackPaint.alpha = a
        rect.set(left - thumbR / 2, cy - h / 2, x, cy + h / 2)
        canvas.drawRoundRect(rect, h / 2, h / 2, trackPaint)
        thumbPaint.color = if (s.isDark) s.textPrimary else s.card
        thumbPaint.alpha = a
        canvas.drawCircle(x, cy, thumbR, thumbPaint)
        thumbRing.color = if (isEnabled) s.accent else s.borderStrong
        canvas.drawCircle(x, cy, thumbR - thumbRing.strokeWidth / 2, thumbRing)
    }

    private fun positionAt(x: Float): Int {
        val f = ((x - usableLeft()) / (usableRight() - usableLeft())).coerceIn(0f, 1f)
        return (f * max).roundToInt()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.x - downX) > slop) {
                    dragging = true
                    onStart?.invoke()
                }
                if (dragging) update(positionAt(e.x))
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (!dragging) { onStart?.invoke(); update(positionAt(e.x)) }
                dragging = false
                onStop?.invoke()
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (dragging) onStop?.invoke()
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean = super.performClick()

    private fun update(p: Int) {
        val v = p.coerceIn(0, max)
        if (v == position) return
        position = v
        invalidate()
        onChange?.invoke(v, true)
    }

    private fun step() = (max / 20).coerceAtLeast(1)

    /** Discrete adjustment (keyboard / accessibility): one change, committed on release. */
    private fun nudge(delta: Int) {
        onStart?.invoke()
        update(position + delta)
        onStop?.invoke()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (isEnabled) when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { nudge(-step()); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { nudge(step()); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.SeekBar"

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 0f, max.toFloat(), position.toFloat(),
        )
        if (isEnabled) {
            if (position > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            if (position < max) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            if (Build.VERSION.SDK_INT >= 24) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS)
        }
        if (Build.VERSION.SDK_INT >= 30) stateText?.let { info.stateDescription = it() }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (!isEnabled) return super.performAccessibilityAction(action, arguments)
        when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { nudge(step()); return true }
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { nudge(-step()); return true }
        }
        if (Build.VERSION.SDK_INT >= 24 && action == android.R.id.accessibilityActionSetProgress) {
            val v = arguments?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE) ?: return false
            nudge(v.roundToInt() - position)
            return true
        }
        return super.performAccessibilityAction(action, arguments)
    }
}

internal fun blend(a: Int, b: Int, t: Float): Int {
    fun ch(x: Int, sh: Int) = (x shr sh) and 0xFF
    fun mix(sh: Int) = (ch(a, sh) + (ch(b, sh) - ch(a, sh)) * t).roundToInt().coerceIn(0, 255)
    return (mix(24) shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
}
