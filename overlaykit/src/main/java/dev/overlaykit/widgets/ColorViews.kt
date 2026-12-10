package dev.overlaykit.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import dev.overlaykit.core.ColorMath
import kotlin.math.roundToInt

/** Checkerboard paint for previewing transparency (built once per view size). */
internal fun checkerPaint(cellPx: Int, light: Int = 0xFFFFFFFF.toInt(), dark: Int = 0xFFCCCCCC.toInt()): Paint {
    val size = cellPx.coerceAtLeast(2)
    val bmp = Bitmap.createBitmap(size * 2, size * 2, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint()
    p.color = light
    c.drawRect(0f, 0f, size * 2f, size * 2f, p)
    p.color = dark
    c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
    c.drawRect(size.toFloat(), size.toFloat(), size * 2f, size * 2f, p)
    return Paint().apply { shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
}

/**
 * Base for draggable color strips/planes. Exposes slider semantics (range info + scroll actions)
 * so TalkBack users can adjust without fine gestures; HEX entry is the numeric alternative.
 */
internal abstract class ColorControl(context: Context) : View(context) {
    var onChange: (() -> Unit)? = null
    var onRelease: (() -> Unit)? = null
    protected val density = resources.displayMetrics.density
    protected val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = 0xFFFFFFFF.toInt()
    }
    protected val thumbShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4.5f * density
        color = 0x99000000.toInt()
    }

    /** Value exposed to accessibility, 0..100. */
    abstract fun a11yValue(): Float
    abstract fun a11yStep(forward: Boolean)
    abstract fun a11yText(): String
    protected abstract fun touchAt(x: Float, y: Float)

    init {
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                touchAt(e.x, e.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> { touchAt(e.x, e.y); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                onRelease?.invoke()
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.SeekBar"

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT, 0f, 100f, a11yValue(),
        )
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        if (android.os.Build.VERSION.SDK_INT >= 30) info.stateDescription = a11yText()
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> a11yStep(true)
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> a11yStep(false)
            else -> return super.performAccessibilityAction(action, arguments)
        }
        invalidate()
        onChange?.invoke()
        onRelease?.invoke()
        return true
    }
}

internal class SaturationValuePlane(context: Context) : ColorControl(context) {
    var hue = 0f
        set(v) { field = v; rebuildShaders(); invalidate() }
    var sat = 1f
    var value = 1f
    private val satPaint = Paint()
    private val valPaint = Paint()
    private val rect = RectF()
    private val radius = 6f * density

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        rebuildShaders()
    }

    private fun rebuildShaders() {
        if (width == 0) return
        val pure = ColorMath.fromHsv(hue, 1f, 1f)
        satPaint.shader = LinearGradient(0f, 0f, width.toFloat(), 0f, 0xFFFFFFFF.toInt(), pure, Shader.TileMode.CLAMP)
        valPaint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), 0x00000000, 0xFF000000.toInt(), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRoundRect(rect, radius, radius, satPaint)
        canvas.drawRoundRect(rect, radius, radius, valPaint)
        val r = 9f * density
        val cx = (sat * width).coerceIn(r, width - r)
        val cy = ((1f - value) * height).coerceIn(r, height - r)
        canvas.drawCircle(cx, cy, 9f * density, thumbShadow)
        canvas.drawCircle(cx, cy, 9f * density, thumbPaint)
    }

    override fun touchAt(x: Float, y: Float) {
        sat = (x / width).coerceIn(0f, 1f)
        value = 1f - (y / height).coerceIn(0f, 1f)
        invalidate()
        onChange?.invoke()
    }

    override fun a11yValue() = value * 100f
    override fun a11yStep(forward: Boolean) { value = (value + if (forward) 0.05f else -0.05f).coerceIn(0f, 1f) }
    override fun a11yText() = "Saturation ${(sat * 100).roundToInt()}%, brightness ${(value * 100).roundToInt()}%"
}

internal class HueStrip(context: Context) : ColorControl(context) {
    var hue = 0f
    private val paint = Paint()
    private val rect = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        val colors = IntArray(7) { ColorMath.fromHsv(it * 60f, 1f, 1f) }
        paint.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, colors, null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        canvas.drawRoundRect(rect, r, r, paint)
        val x = (hue / 360f) * width
        canvas.drawCircle(x.coerceIn(r, width - r), r, r - 2 * density, thumbShadow)
        canvas.drawCircle(x.coerceIn(r, width - r), r, r - 2 * density, thumbPaint)
    }

    override fun touchAt(x: Float, y: Float) {
        hue = ((x / width).coerceIn(0f, 1f) * 360f).coerceAtMost(359.9f)
        invalidate()
        onChange?.invoke()
    }

    override fun a11yValue() = hue / 3.6f
    override fun a11yStep(forward: Boolean) { hue = (hue + if (forward) 10f else -10f).coerceIn(0f, 359.9f) }
    override fun a11yText() = "Hue ${hue.roundToInt()}°"
}

internal class AlphaStrip(context: Context) : ColorControl(context) {
    var color: Int = 0xFF000000.toInt()
        set(v) { field = v; rebuild(); invalidate() }
    var alpha255 = 255
    private val gradPaint = Paint()
    private var checker: Paint? = null
    private val rect = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        checker = checkerPaint((6 * density).roundToInt())
        rebuild()
    }

    private fun rebuild() {
        if (width == 0) return
        gradPaint.shader = LinearGradient(0f, 0f, width.toFloat(), 0f,
            ColorMath.withAlpha(color, 0), ColorMath.withAlpha(color, 255), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        checker?.let { canvas.drawRoundRect(rect, r, r, it) }
        canvas.drawRoundRect(rect, r, r, gradPaint)
        val x = (alpha255 / 255f) * width
        canvas.drawCircle(x.coerceIn(r, width - r), r, r - 2 * density, thumbShadow)
        canvas.drawCircle(x.coerceIn(r, width - r), r, r - 2 * density, thumbPaint)
    }

    override fun touchAt(x: Float, y: Float) {
        alpha255 = ((x / width).coerceIn(0f, 1f) * 255f).roundToInt()
        invalidate()
        onChange?.invoke()
    }

    override fun a11yValue() = alpha255 / 2.55f
    override fun a11yStep(forward: Boolean) { alpha255 = (alpha255 + if (forward) 13 else -13).coerceIn(0, 255) }
    override fun a11yText() = "Opacity ${(alpha255 / 2.55f).roundToInt()}%"
}

/** Small swatch that shows transparency over a checkerboard. */
internal class SwatchView(context: Context, sizeDp: Int = 28) : View(context) {
    var color: Int = 0xFF000000.toInt()
        set(v) { field = v; fill.color = v; invalidate() }
    var strokeColor: Int = 0xFF888888.toInt()
        set(v) { field = v; stroke.color = v; invalidate() }
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density }
    private var checker: Paint? = null
    private val rect = RectF()
    private val sizePx = (sizeDp * density).roundToInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize(sizePx, widthMeasureSpec), resolveSize(sizePx, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        rect.set(density, density, w - density, h - density)
        checker = checkerPaint((4 * density).roundToInt())
    }

    override fun onDraw(canvas: Canvas) {
        val r = 6 * density
        checker?.let { canvas.drawRoundRect(rect, r, r, it) }
        canvas.drawRoundRect(rect, r, r, fill)
        canvas.drawRoundRect(rect, r, r, stroke)
    }
}
