package dev.overlaykit.platform

import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import dev.overlaykit.core.Box
import dev.overlaykit.core.Disposable
import dev.overlaykit.core.Scheduler

/**
 * All Android-version branching lives here so the rest of the toolkit stays readable.
 * Supported range: API 21 (Android 5.0) through API 37 (Android 17); runs on Android 18 (API 38).
 */
internal object Platform {
    val sdk: Int get() = Build.VERSION.SDK_INT

    /** API < 23: SYSTEM_ALERT_WINDOW is granted at install time. */
    fun canDrawOverlays(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 23) Settings.canDrawOverlays(context) else true

    /** TYPE_APPLICATION_OVERLAY on API 26+; the pre-Oreo equivalent TYPE_PHONE before that. */
    @Suppress("DEPRECATION")
    val overlayType: Int
        get() = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

    fun windowManager(context: Context): WindowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    fun setPaneTitle(view: View, title: CharSequence?) {
        if (Build.VERSION.SDK_INT >= 28) view.accessibilityPaneTitle = title
    }

    /**
     * API 30+: a window context of TYPE_APPLICATION_OVERLAY, which is the supported way to add
     * overlay windows from a non-Activity context (avoids StrictMode incorrect-context violations
     * and gives correct per-display resources). API 21–29: the application context.
     */
    fun overlayWindowContext(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 30) {
            val dm = base.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            if (display != null) {
                return base.createDisplayContext(display)
                    .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            }
        }
        return base
    }

    /** Usable area in screen coordinates, excluding system bars and display cutouts. */
    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    fun usableBounds(context: Context, wm: WindowManager): Box {
        if (Build.VERSION.SDK_INT >= 30) {
            val metrics = wm.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            val b = metrics.bounds
            return Box(b.left + insets.left, b.top + insets.top, b.right - insets.right, b.bottom - insets.bottom)
        }
        // API 21–29 fallback: real display size minus system bar dimensions. Landscape side
        // navigation bars and side cutouts are approximated (documented in COMPATIBILITY.md).
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        val res = context.resources
        fun dimen(name: String): Int {
            val id = res.getIdentifier(name, "dimen", "android")
            return if (id > 0) res.getDimensionPixelSize(id) else 0
        }
        val status = dimen("status_bar_height")
        val landscape = res.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val navBottom = if (!landscape) dimen("navigation_bar_height") else 0
        val navRight = if (landscape && dm.widthPixels > dm.heightPixels) dimen("navigation_bar_width") else 0
        return Box(0, status, dm.widthPixels - navRight, dm.heightPixels - navBottom)
    }

    @Suppress("DEPRECATION")
    fun overlayParams(width: Int, height: Int, title: String, focusable: Boolean = false, touchable: Boolean = true) =
        WindowManager.LayoutParams(
            width, height,
            overlayType,
            baseFlags(focusable, touchable),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT // physical edges, independent of RTL
            this.title = title
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
            if (Build.VERSION.SDK_INT >= 30) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0 // we clamp to usable bounds ourselves
            if (!touchable && Build.VERSION.SDK_INT >= 31) alpha = 0.8f // ≤ max obscuring opacity: touches pass through
        }

    @Suppress("DEPRECATION")
    fun baseFlags(focusable: Boolean, touchable: Boolean): Int {
        var f = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        if (!focusable) f = f or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (!touchable) f = f or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return f
    }

    fun startForegroundCompat(service: Service, id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            service.startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            service.startForeground(id, notification)
        }
    }

    fun setStateDescription(view: View, text: CharSequence?) {
        if (Build.VERSION.SDK_INT >= 30) view.stateDescription = text
    }

    /** True when the user disabled animations (Developer options / accessibility "Remove animations"). */
    fun animationsDisabled(context: Context): Boolean =
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

    fun orientationKey(context: Context): String =
        if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "land" else "port"
}

internal class HandlerScheduler(private val handler: Handler) : Scheduler {
    override fun post(task: () -> Unit) {
        handler.post { task() }
    }

    override fun postDelayed(delayMs: Long, task: () -> Unit): Disposable {
        val r = Runnable { task() }
        handler.postDelayed(r, delayMs)
        return Disposable { handler.removeCallbacks(r) }
    }

    override fun nowMs(): Long = SystemClock.uptimeMillis()
}
