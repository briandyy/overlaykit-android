package dev.overlaykit.platform

import android.content.Context
import android.os.Build
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import dev.overlaykit.core.Box

/** Thin, exception-safe wrapper around WindowManager. */
internal class WindowHost(val windowContext: Context, private val onError: (String) -> Unit) {
    val wm: WindowManager = Platform.windowManager(windowContext)

    fun bounds(): Box = Platform.usableBounds(windowContext, wm)

    fun add(view: View, params: WindowManager.LayoutParams): Boolean = try {
        wm.addView(view, params)
        true
    } catch (e: WindowManager.BadTokenException) {
        onError("Overlay window rejected: ${e.message}")
        false
    } catch (e: SecurityException) {
        onError("Overlay permission missing")
        false
    } catch (e: IllegalStateException) {
        onError("Overlay window already added")
        false
    } catch (e: RuntimeException) {
        onError("Could not add overlay window: ${e.javaClass.simpleName}")
        false
    }

    fun update(view: View, params: WindowManager.LayoutParams) {
        if (!view.isAttachedToWindow) return
        try {
            wm.updateViewLayout(view, params)
        } catch (_: IllegalArgumentException) {
        }
    }

    fun remove(view: View) {
        try {
            wm.removeViewImmediate(view)
        } catch (_: IllegalArgumentException) {
        }
    }
}

/**
 * One overlay window. Windows are sized to their visible content (no full-screen touch blockers)
 * and are non-focusable except while an editor explicitly needs the keyboard.
 */
internal class OverlayWindow(
    private val host: WindowHost,
    val root: View,
    val params: WindowManager.LayoutParams,
) {
    var attached = false
        private set
    var focusable = false
        private set
    var onBack: (() -> Unit)? = null
    private var backCallback: Any? = null // OnBackInvokedCallback on API 33+
    /** Flags set by the creator (e.g. WATCH_OUTSIDE_TOUCH) that focus changes must keep. */
    private val preservedFlags = params.flags and WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH

    fun attach(): Boolean {
        if (attached) return true
        attached = host.add(root, params)
        return attached
    }

    fun detach() {
        if (!attached) return
        setFocusable(false)
        attached = false
        host.remove(root)
    }

    fun move(x: Int, y: Int) {
        if (params.x == x && params.y == y) return
        params.x = x
        params.y = y
        host.update(root, params)
    }

    fun resize(w: Int, h: Int) {
        if (params.width == w && params.height == h) return
        params.width = w
        params.height = h
        host.update(root, params)
    }

    fun update() = host.update(root, params)

    /** Switches between the default non-focusable policy and explicit editing mode. */
    fun setFocusable(value: Boolean) {
        if (focusable == value) return
        focusable = value
        params.flags = Platform.baseFlags(focusable = value, touchable = true) or preservedFlags
        if (attached) host.update(root, params)
        if (value) registerBack() else unregisterBack()
    }

    fun showKeyboard(edit: EditText) {
        setFocusable(true)
        edit.post {
            edit.requestFocus()
            if (Build.VERSION.SDK_INT >= 30) {
                edit.windowInsetsController?.show(android.view.WindowInsets.Type.ime())
            } else {
                val imm = edit.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    fun hideKeyboard() {
        val imm = root.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(root.windowToken, 0)
        root.findFocus()?.clearFocus()
        setFocusable(false)
    }

    private fun registerBack() {
        if (Build.VERSION.SDK_INT < 33 || backCallback != null) return
        val dispatcher = root.findOnBackInvokedDispatcher() ?: return
        val cb = OnBackInvokedCallback { onBack?.invoke() }
        dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
        backCallback = cb
    }

    private fun unregisterBack() {
        if (Build.VERSION.SDK_INT < 33) return
        val cb = backCallback as? OnBackInvokedCallback ?: return
        root.findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(cb)
        backCallback = null
    }
}
