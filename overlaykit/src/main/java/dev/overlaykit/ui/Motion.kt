package dev.overlaykit.ui

import android.view.View
import android.view.animation.DecelerateInterpolator
import dev.overlaykit.platform.Platform

/**
 * Functional motion only (spec §40): short, interruptible, skipped when the user turned
 * animations off. Nothing loops and nothing runs while idle.
 */
internal object Motion {
    private val decelerate = DecelerateInterpolator(1.6f)

    private fun enabled(v: View) = !Platform.animationsDisabled(v.context)

    /** Window appears: quick fade + slight scale from its pivot. */
    fun appear(v: View, pivotX: Float? = null, pivotY: Float? = null, durationMs: Long = 160) {
        if (!enabled(v)) return
        v.animate().cancel()
        v.alpha = 0f
        v.scaleX = 0.96f
        v.scaleY = 0.96f
        v.post {
            v.pivotX = pivotX ?: (v.width / 2f)
            v.pivotY = pivotY ?: 0f
            v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(durationMs).setInterpolator(decelerate).start()
        }
    }

    /** Sub-page enters from the trailing side. */
    fun slideIn(v: View) {
        if (!enabled(v)) return
        val d = v.resources.displayMetrics.density
        v.alpha = 0f
        v.translationX = 24 * d
        v.animate().alpha(1f).translationX(0f).setDuration(150).setInterpolator(decelerate).start()
    }

    /** Content returning from a sub-page. */
    fun fadeIn(v: View) {
        if (!enabled(v)) return
        v.alpha = 0f
        v.animate().alpha(1f).setDuration(120).start()
    }
}
