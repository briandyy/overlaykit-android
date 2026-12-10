package dev.overlaykit.ui

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot

/**
 * Separates tap, long-press and drag on a drag region using platform touch slop and
 * long-press timing. Child controls inside the region consume their own touches, so tapping
 * a button never moves the window and dragging never activates a control.
 */
internal class DragGesture(
    view: View,
    private val onLongPress: (() -> Unit)? = null,
    private val onDragStart: () -> Unit = {},
    private val onDrag: (dx: Int, dy: Int) -> Unit,
    private val onDragEnd: (cancelled: Boolean, velocityX: Float) -> Unit,
) : View.OnTouchListener {
    private val slop = ViewConfiguration.get(view.context).scaledTouchSlop
    private val longPressMs = ViewConfiguration.getLongPressTimeout().toLong()
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var longFired = false
    private var activePointer = -1
    private var tracker: VelocityTracker? = null
    private var target: View? = null
    private val longPressRunnable = Runnable {
        if (!dragging && onLongPress != null) {
            longFired = true
            target?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            onLongPress.invoke()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: View, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                target = v
                activePointer = e.getPointerId(0)
                downX = e.rawX
                downY = e.rawY
                dragging = false
                longFired = false
                tracker?.recycle()
                tracker = VelocityTracker.obtain().also { it.addMovement(e) }
                if (onLongPress != null) v.postDelayed(longPressRunnable, longPressMs)
                v.isPressed = true
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.findPointerIndex(activePointer) != 0) return true // ignore secondary fingers
                tracker?.addMovement(e)
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                if (!dragging && !longFired && hypot(dx, dy) > slop) {
                    dragging = true
                    v.removeCallbacks(longPressRunnable)
                    v.isPressed = false
                    onDragStart()
                }
                if (dragging) onDrag(dx.toInt(), dy.toInt())
                return true
            }
            MotionEvent.ACTION_UP -> {
                v.removeCallbacks(longPressRunnable)
                v.isPressed = false
                tracker?.addMovement(e)
                tracker?.computeCurrentVelocity(1000)
                val vx = tracker?.xVelocity ?: 0f
                tracker?.recycle()
                tracker = null
                when {
                    dragging -> onDragEnd(false, vx)
                    !longFired -> v.performClick() // tap = the view's OnClickListener (also used by TalkBack)
                }
                dragging = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                v.removeCallbacks(longPressRunnable)
                v.isPressed = false
                tracker?.recycle()
                tracker = null
                if (dragging) onDragEnd(true, 0f)
                dragging = false
                return true
            }
        }
        return true
    }

    /** Called when the window is removed mid-gesture. */
    fun cancel() {
        target?.removeCallbacks(longPressRunnable)
        tracker?.recycle()
        tracker = null
        dragging = false
    }
}
