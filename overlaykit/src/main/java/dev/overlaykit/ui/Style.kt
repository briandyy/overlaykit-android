package dev.overlaykit.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.overlaykit.core.ResolvedTheme
import kotlin.math.roundToInt

/** Where a component is mounted. Renderers adapt (Mini is denser and hides descriptions). */
enum class Surface { MAIN, MINI, POPUP, SEARCH }

/**
 * Styling primitives bound to one resolved theme. Every color and size comes from tokens.
 * Grouping is done with tone and spacing; outlines are used only where they identify a control.
 */
class Styler internal constructor(base: Context, val theme: ResolvedTheme) {
    val context: Context = ContextThemeWrapper(
        base,
        if (theme.scheme.isDark) android.R.style.Theme_Material_NoActionBar
        else android.R.style.Theme_Material_Light_NoActionBar,
    )
    val s get() = theme.scheme
    private val density = context.resources.displayMetrics.density

    fun dp(v: Int): Int = (v * density).roundToInt()
    fun dp(v: Float): Float = v * density

    val pad: Int get() = dp(theme.density.paddingDp)
    val gap: Int get() = dp(theme.density.gapDp)
    val rowMin: Int get() = dp(theme.density.rowMinHeightDp)
    val touch: Int get() = dp(48)

    private val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    fun shape(fill: Int, radiusDp: Int, stroke: Int? = null, strokeDp: Float = theme.strokeDp.toFloat()) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp.toFloat())
            setColor(fill)
            if (stroke != null) setStroke(dp(strokeDp).roundToInt().coerceAtLeast(1), stroke)
        }

    fun oval(fill: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fill)
    }

    /** State layer (Material 3 style) over optional content; bounded by the content shape. */
    fun pressable(content: Drawable?, radiusDp: Int = theme.controlRadiusDp): Drawable =
        RippleDrawable(ColorStateList.valueOf(s.pressed), content, shape(0xFFFFFFFF.toInt(), radiusDp))

    fun text(
        value: CharSequence? = null,
        sizeSp: Float = theme.labelSp,
        color: Int = s.textPrimary,
        medium: Boolean = false,
        maxLines: Int = Int.MAX_VALUE,
    ): TextView = TextView(context).apply {
        this.text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        if (medium) typeface = this@Styler.medium
        if (maxLines != Int.MAX_VALUE) {
            this.maxLines = maxLines
            ellipsize = TextUtils.TruncateAt.END
        }
        includeFontPadding = false
        setLineSpacing(dp(2f), 1f)
    }

    fun secondary(value: CharSequence? = null, maxLines: Int = Int.MAX_VALUE) =
        text(value, theme.secondarySp, s.textSecondary, maxLines = maxLines)

    fun caption(value: CharSequence?) = text(value, theme.captionSp, s.textSecondary, medium = true, maxLines = 2)

    enum class ButtonKind { TONAL, FILLED, TEXT, DESTRUCTIVE }

    /** Pill-free, compact buttons: tonal by default, filled only for the single primary action. */
    fun button(label: CharSequence, kind: ButtonKind = ButtonKind.TONAL, onClick: () -> Unit): TextView =
        text(label, theme.valueSp + 1, when (kind) {
            ButtonKind.FILLED -> s.onAccent
            ButtonKind.DESTRUCTIVE -> s.error
            else -> s.accentText
        }, medium = true, maxLines = 2).apply {
            gravity = Gravity.CENTER
            minHeight = dp(44)
            minWidth = dp(64)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            val fill = when (kind) {
                ButtonKind.FILLED -> s.accent
                ButtonKind.TEXT -> 0
                else -> s.sunken
            }
            background = pressable(if (fill == 0) null else shape(fill, theme.controlRadiusDp))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    /** Icon button with a 44dp target and a circular state layer. Always labelled. */
    fun iconButton(iconRes: Int, description: CharSequence, sizeDp: Int = 44, iconDp: Int = 22, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(iconRes)
        imageTintList = ColorStateList.valueOf(s.textSecondary)
        scaleType = ImageView.ScaleType.FIT_CENTER
        val inset = dp((sizeDp - iconDp) / 2f).roundToInt()
        setPadding(inset, inset, inset, inset)
        contentDescription = description
        background = RippleDrawable(ColorStateList.valueOf(s.pressed), null, oval(0xFFFFFFFF.toInt()))
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        setOnClickListener { onClick() }
    }

    fun icon(iconRes: Int, color: Int = s.textSecondary, sizeDp: Int = 18) = ImageView(context).apply {
        setImageResource(iconRes)
        imageTintList = ColorStateList.valueOf(color)
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    fun divider(insetStartDp: Int = 0): View = View(context).apply {
        setBackgroundColor(s.divider)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1)).apply {
            marginStart = dp(insetStartDp)
        }
    }

    fun vertical() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    fun horizontal() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    /** Grouped card for rows (tone only, no outline). */
    fun card(): LinearLayout = vertical().apply { background = shape(s.card, theme.cardRadiusDp) }

    fun panelBackground() = shape(s.background, theme.panelRadiusDp, stroke = s.hairline)

    /** Small grabber that signals "this panel can be dragged". */
    fun dragHandle(): View = View(context).apply {
        background = shape(s.borderStrong, 2).apply { alpha = 110 }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(dp(32), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL }
    }
}

fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, weight: Float = 0f) =
    LinearLayout.LayoutParams(w, h, weight)

const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

/**
 * Root for every overlay window: clips to its rounded background, caps its own height and
 * routes Back (API ≤ 32 key events; newer versions also use OnBackInvokedCallback).
 */
class OverlayRoot(context: Context) : FrameLayout(context) {
    var maxHeightPx: Int = Int.MAX_VALUE
    var onBackKey: (() -> Boolean)? = null
    var onOutsideTouch: (() -> Unit)? = null

    /**
     * An in-window overlay (menu + scrim) that must cover the window but never decide its size.
     * Without this, a MATCH_PARENT layer inside a wrap-content window grows it to its max height.
     */
    var layerView: View? = null

    init {
        clipToOutline = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        var hSpec = heightMeasureSpec
        if (maxHeightPx != Int.MAX_VALUE) {
            val mode = MeasureSpec.getMode(heightMeasureSpec)
            val size = MeasureSpec.getSize(heightMeasureSpec)
            hSpec = when (mode) {
                MeasureSpec.UNSPECIFIED -> MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST)
                else -> MeasureSpec.makeMeasureSpec(minOf(size, maxHeightPx), mode)
            }
        }
        val layer = layerView?.takeIf { it.parent === this && it.visibility != GONE }
        if (layer == null) {
            super.onMeasure(widthMeasureSpec, hSpec)
            return
        }
        // Size from the real content only, then stretch the layer over it.
        var contentW = 0
        var contentH = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child === layer || child.visibility == GONE) continue
            measureChildWithMargins(child, widthMeasureSpec, 0, hSpec, 0)
            val p = child.layoutParams as MarginLayoutParams
            contentW = maxOf(contentW, child.measuredWidth + p.leftMargin + p.rightMargin)
            contentH = maxOf(contentH, child.measuredHeight + p.topMargin + p.bottomMargin)
        }
        val w = resolveSize(maxOf(contentW + paddingLeft + paddingRight, suggestedMinimumWidth), widthMeasureSpec)
        val h = resolveSize(maxOf(contentH + paddingTop + paddingBottom, suggestedMinimumHeight), hSpec)
        setMeasuredDimension(w, h)
        layer.measure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
        )
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && onBackKey != null) {
            if (event.action == KeyEvent.ACTION_UP) return onBackKey?.invoke() ?: false
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            onOutsideTouch?.invoke()
            return true
        }
        return super.dispatchTouchEvent(event)
    }
}
