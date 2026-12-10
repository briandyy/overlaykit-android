package dev.overlaykit.sample

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.overlaykit.OverlayHostService
import dev.overlaykit.OverlayPreferences
import dev.overlaykit.core.ColorScheme
import dev.overlaykit.core.Themes
import dev.overlaykit.engine.NativeEngine
import kotlin.math.roundToInt

/**
 * Launcher Activity: setup, permissions, start/hide/stop, recovery and an authorized test
 * harness (touch counter, text field, bright/dark/busy backgrounds) that only observes touches
 * delivered to THIS app. Styled with the same tokens as the overlay.
 */
class MainActivity : Activity() {
    private lateinit var s: ColorScheme
    private lateinit var permValue: TextView
    private lateinit var permAction: TextView
    private lateinit var notifValue: TextView
    private lateinit var serviceValue: TextView
    private lateinit var message: TextView
    private lateinit var touchArea: TouchCounterView
    private var notifRequested = false
    private val d by lazy { resources.displayMetrics.density }

    private fun px(v: Int) = (v * d).roundToInt()

    private fun shape(fill: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        cornerRadius = px(radius).toFloat()
        setColor(fill)
        if (stroke != null) setStroke(px(1).coerceAtLeast(1), stroke)
    }

    private fun pressable(content: GradientDrawable?, radius: Int) =
        RippleDrawable(ColorStateList.valueOf(s.pressed), content, shape(Color.WHITE, radius))

    private fun text(t: CharSequence?, sp: Float, color: Int, medium: Boolean = false): TextView = TextView(this).apply {
        this.text = t
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        includeFontPadding = false
        setLineSpacing(px(2).toFloat(), 1f)
    }

    private fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, weight: Float = 0f) =
        LinearLayout.LayoutParams(w, h, weight)

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(s.card, 16)
        clipToOutline = true
    }

    private fun caption(t: String) = text(t, 13f, s.textSecondary, medium = true).apply { setPadding(px(4), px(20), px(4), px(8)) }

    private fun divider() = View(this).apply {
        setBackgroundColor(s.divider)
        layoutParams = lp(h = px(1).coerceAtLeast(1)).apply { marginStart = px(16) }
    }

    /** Status row: label, live value, optional trailing action. */
    private fun statusRow(label: String, value: TextView, action: TextView? = null) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = px(56)
        setPadding(px(16), px(8), px(8), px(8))
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(label, 15f, s.textPrimary))
        col.addView(value, lp().apply { topMargin = px(3) })
        addView(col, lp(0, weight = 1f))
        action?.let { addView(it) }
    }

    private fun button(label: String, filled: Boolean, onClick: () -> Unit) =
        text(label, 15f, if (filled) s.onAccent else s.accentText, medium = true).apply {
            gravity = Gravity.CENTER
            minHeight = px(48)
            setPadding(px(16), 0, px(16), 0)
            background = pressable(shape(if (filled) s.accent else s.sunken, 12), 12)
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun smallAction(label: String, onClick: () -> Unit) = text(label, 14f, s.accentText, medium = true).apply {
        gravity = Gravity.CENTER
        minHeight = px(40)
        setPadding(px(12), 0, px(12), 0)
        background = pressable(null, 10)
        isClickable = true
        setOnClickListener { onClick() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        s = if (night) Themes.GRAPHITE else Themes.PAPER
        window.decorView.setBackgroundColor(s.background)

        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(20), px(16), px(28))
        }
        scroll.addView(col)

        col.addView(text(getString(R.string.app_name), 28f, s.textPrimary, medium = true).apply { setPadding(px(4), px(8), px(4), px(6)) })
        col.addView(text(getString(R.string.tagline), 15f, s.textSecondary).apply { setPadding(px(4), 0, px(4), px(4)) })

        // Status
        col.addView(caption(getString(R.string.sec_status)))
        val status = card()
        permValue = text(null, 13f, s.textSecondary)
        permAction = smallAction(getString(R.string.btn_grant)) {
            if (Build.VERSION.SDK_INT >= 23) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        }
        status.addView(statusRow(getString(R.string.row_overlay_perm), permValue, permAction))
        status.addView(divider())
        notifValue = text(null, 13f, s.textSecondary)
        val notifAction = if (Build.VERSION.SDK_INT >= 33) smallAction(getString(R.string.btn_allow)) {
            notifRequested = true
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        } else null
        status.addView(statusRow(getString(R.string.row_notifications), notifValue, notifAction))
        status.addView(divider())
        serviceValue = text(null, 13f, s.textSecondary)
        status.addView(statusRow(getString(R.string.row_service), serviceValue))
        status.addView(divider())
        val nativePing = NativeEngine.nativePing()
        val engineStatus = nativePing ?: getString(R.string.val_engine_unavailable, NativeEngine.loadError())
        status.addView(statusRow(
            getString(R.string.row_native_engine),
            text(engineStatus, 13f, if (nativePing == null) s.error else s.textSecondary),
        ))
        col.addView(status, lp())

        // Actions
        col.addView(button(getString(R.string.btn_start), filled = true) {
            val error = OverlayHostService.start(this, DemoOverlayService::class.java)
            message.text = error ?: getString(R.string.msg_started)
            message.setTextColor(if (error != null) s.error else s.textSecondary)
            refresh()
        }, lp().apply { topMargin = px(16) })
        val pair = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pair.addView(button(getString(R.string.btn_hide), filled = false) {
            OverlayHostService.send(this, DemoOverlayService::class.java, OverlayHostService.ACTION_HIDE)
        }, lp(0, weight = 1f))
        pair.addView(button(getString(R.string.btn_stop), filled = false) {
            OverlayHostService.send(this, DemoOverlayService::class.java, OverlayHostService.ACTION_STOP)
            message.text = getString(R.string.msg_stopped)
            message.setTextColor(s.textSecondary)
            col.postDelayed({ refresh() }, 300)
        }, lp(0, weight = 1f).apply { marginStart = px(10) })
        col.addView(pair, lp().apply { topMargin = px(10) })
        message = text(null, 13f, s.textSecondary).apply { setPadding(px(4), px(10), px(4), 0) }
        col.addView(message)

        // How it works
        col.addView(caption(getString(R.string.sec_how)))
        val how = card().apply { setPadding(0, px(4), 0, px(4)) }
        listOf(R.string.how_main, R.string.how_mini, R.string.how_bubble, R.string.how_hide).forEachIndexed { i, res ->
            if (i > 0) how.addView(divider())
            how.addView(text(getString(res), 14f, s.textPrimary).apply { setPadding(px(16), px(12), px(16), px(12)) })
        }
        col.addView(how, lp())
        col.addView(text(getString(R.string.sim_disclaimer), 12.5f, s.textSecondary).apply { setPadding(px(4), px(8), px(4), 0) })

        // Recovery
        col.addView(smallAction(getString(R.string.btn_reset)) {
            OverlayPreferences.resetLayoutAndAppearance(this)
            message.text = getString(R.string.msg_reset)
        }, lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(8) })

        // Harness
        col.addView(caption(getString(R.string.harness_title)))
        val harness = card().apply { setPadding(px(16), px(14), px(16), px(16)) }
        harness.addView(text(getString(R.string.harness_desc), 13f, s.textSecondary))
        harness.addView(EditText(this).apply {
            hint = getString(R.string.harness_field)
            setTextColor(s.textPrimary)
            setHintTextColor(s.textSecondary)
            textSize = 15f
            background = shape(s.sunken, 12)
            setPadding(px(14), px(10), px(14), px(10))
            minHeight = px(48)
        }, lp().apply { topMargin = px(12) })
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        touchArea = TouchCounterView(this, s)
        listOf(R.string.bg_bright to TouchCounterView.Mode.BRIGHT, R.string.bg_dark to TouchCounterView.Mode.DARK,
            R.string.bg_busy to TouchCounterView.Mode.BUSY).forEachIndexed { i, (label, mode) ->
            chips.addView(smallAction(getString(label)) { touchArea.mode = mode }.apply {
                background = pressable(shape(s.sunken, 10), 10)
            }, lp(0, weight = 1f).apply { if (i > 0) marginStart = px(8) })
        }
        harness.addView(chips, lp().apply { topMargin = px(12) })
        harness.addView(touchArea, lp(h = px(280)).apply { topMargin = px(12) })
        col.addView(harness, lp())

        // Edge-to-edge is enforced for apps targeting API 35+: pad content by system bar insets.
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val canDraw = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this)
        permValue.text = getString(if (canDraw) R.string.val_allowed else R.string.val_required)
        permValue.setTextColor(if (canDraw) s.success else s.warning)
        permAction.visibility = if (canDraw || Build.VERSION.SDK_INT < 23) View.GONE else View.VISIBLE
        val granted = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        notifValue.text = getString(when {
            Build.VERSION.SDK_INT < 33 -> R.string.val_not_needed
            granted -> R.string.val_allowed
            notifRequested -> R.string.val_denied
            else -> R.string.val_optional
        })
        serviceValue.text = getString(if (OverlayHostService.running) R.string.val_running else R.string.val_stopped)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }
}

/** Counts touches that actually reach this app (i.e. were not consumed by overlay windows). */
class TouchCounterView(context: Context, private val s: ColorScheme) : View(context) {
    enum class Mode { BRIGHT, DARK, BUSY }

    var mode = Mode.BRIGHT
        set(v) { field = v; invalidate() }
    private var count = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = android.graphics.Path()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics)
        textAlign = Paint.Align.CENTER
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            count++
            invalidate()
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDraw(canvas: Canvas) {
        val r = 12 * resources.displayMetrics.density
        clip.reset()
        clip.addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, android.graphics.Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        when (mode) {
            Mode.BRIGHT -> canvas.drawColor(Color.WHITE)
            Mode.DARK -> canvas.drawColor(Color.BLACK)
            Mode.BUSY -> {
                val stripe = 24f * resources.displayMetrics.density
                var i = 0
                var x = -height.toFloat()
                while (x < width) {
                    paint.color = when (i % 3) { 0 -> 0xFFE53935.toInt(); 1 -> 0xFFFFEB3B.toInt(); else -> 0xFF1E88E5.toInt() }
                    paint.strokeWidth = stripe
                    canvas.drawLine(x, height.toFloat(), x + height, 0f, paint)
                    x += stripe
                    i++
                }
            }
        }
        canvas.restore()
        textPaint.color = if (mode == Mode.DARK) Color.WHITE else s.textPrimary
        canvas.drawText(context.getString(R.string.touch_count, count), width / 2f, height / 2f, textPaint)
    }
}
