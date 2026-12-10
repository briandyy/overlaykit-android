package dev.overlaykit.ui

import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.overlaykit.ComponentHandle
import dev.overlaykit.OverlaySdk
import dev.overlaykit.R
import dev.overlaykit.ValueHandle
import dev.overlaykit.core.Availability
import dev.overlaykit.core.BindingKind
import dev.overlaykit.core.BindingSnapshot
import dev.overlaykit.core.CompositeDisposable
import dev.overlaykit.core.OpOutcome
import dev.overlaykit.core.Trust

/** A live view for one handle. Disposing removes every subscription it created. */
internal interface Mounted {
    val view: View
    fun dispose()
}

internal class SimpleMounted(override val view: View, val bag: CompositeDisposable = CompositeDisposable()) : Mounted {
    override fun dispose() = bag.dispose()
}

internal fun interface Renderer {
    fun render(handle: ComponentHandle, ctx: MountContext): Mounted
}

internal class MountContext(
    val sdk: OverlaySdk,
    val st: Styler,
    val surface: Surface,
    /** The window-local page/menu host. Editors open here, never as separate windows. */
    val panel: PanelController,
) {
    fun mount(handle: ComponentHandle): Mounted = sdk.registry.mount(handle, this)
    fun str(id: Int, vararg args: Any): String = st.context.getString(id, *args)
    val compact: Boolean get() = surface == Surface.MINI
}

/**
 * Typed component registry: stable type id → versioned renderer. Initialized before any widget.
 * Unknown types render a controlled fallback with the reason instead of crashing.
 */
internal class ComponentRegistry {
    data class Entry(val typeId: String, val version: Int, val renderer: Renderer)

    private val entries = HashMap<String, Entry>()

    fun register(typeId: String, version: Int, renderer: Renderer) {
        require(!entries.containsKey(typeId)) { "Component type '$typeId' already registered" }
        entries[typeId] = Entry(typeId, version, renderer)
    }

    fun has(typeId: String) = entries.containsKey(typeId)

    fun mount(handle: ComponentHandle, ctx: MountContext): Mounted {
        val entry = entries[handle.typeId]
        if (entry == null) {
            val t = ctx.st.secondary(ctx.str(R.string.ok_unsupported_component, handle.typeId))
            t.setPadding(ctx.st.pad, ctx.st.gap, ctx.st.pad, ctx.st.gap)
            return SimpleMounted(t)
        }
        return try {
            entry.renderer.render(handle, ctx)
        } catch (e: RuntimeException) {
            val t = ctx.st.text("${handle.label}: ${e.javaClass.simpleName}", color = ctx.st.s.error)
            t.setPadding(ctx.st.pad, ctx.st.gap, ctx.st.pad, ctx.st.gap)
            SimpleMounted(t)
        }
    }
}

/**
 * Standard row (HyperOS-like): title + optional summary/status on the left, value or control on
 * the right, optional full-width control below. No borders; rows group inside a tonal card.
 * Status is always text (live region), never color alone.
 */
internal class Row(val ctx: MountContext, val handle: ComponentHandle) {
    private val st = ctx.st
    private val vPad = st.dp(if (ctx.compact) 4 else 6)
    val root: LinearLayout = st.vertical().apply {
        setPadding(st.pad, vPad, st.dp(10), vPad)
        minimumHeight = if (ctx.compact) st.dp(44) else st.rowMin
        gravity = android.view.Gravity.CENTER_VERTICAL
    }
    val top: LinearLayout = st.horizontal()
    private val textCol = st.vertical()
    val label: TextView = st.text(handle.label, if (ctx.compact) st.theme.valueSp + 0.5f else st.theme.labelSp, maxLines = 2)
    val trailing = FrameLayout(st.context)
    val below = FrameLayout(st.context)
    private val desc: TextView = st.secondary(maxLines = 2)
    val status: TextView = st.text(null, st.theme.captionSp, st.s.textSecondary, maxLines = 3).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = View.GONE
    }
    private var statusTap: (() -> Unit)? = null

    init {
        textCol.addView(label, lp())
        textCol.addView(desc, lp().apply { topMargin = st.dp(2) })
        textCol.addView(status, lp().apply { topMargin = st.dp(3) })
        top.addView(textCol, lp(0, WRAP, 1f))
        top.addView(trailing, lp(WRAP, WRAP).apply { marginStart = st.dp(10) })
        root.addView(top, lp())
        root.addView(below, lp())
        below.visibility = View.GONE
        status.setOnClickListener { statusTap?.invoke() }
        if (handle.canAddToMini) installRowMenu()
        applyProps()
    }

    fun setTrailing(v: View) {
        trailing.removeAllViews()
        trailing.addView(v, FrameLayout.LayoutParams(WRAP, WRAP, android.view.Gravity.CENTER_VERTICAL))
    }

    fun setBelow(v: View) {
        below.removeAllViews()
        below.addView(v, FrameLayout.LayoutParams(MATCH, WRAP))
        below.visibility = View.VISIBLE
        root.setPadding(root.paddingLeft, root.paddingTop, st.pad, root.paddingBottom)
    }

    /** Makes the whole row the touch target (value rows open their editor). */
    fun clickable(onClick: () -> Unit) {
        root.background = st.pressable(null, 0)
        root.isClickable = true
        root.isFocusable = true
        root.setOnClickListener { onClick() }
    }

    fun applyProps() {
        label.text = handle.label
        label.setTextColor(if (handle.effectiveEnabled) st.s.textPrimary else st.s.textDisabled)
        val d = handle.description
        desc.text = d
        desc.visibility = if (d.isNullOrBlank() || ctx.compact) View.GONE else View.VISIBLE
        root.visibility = if (handle.isVisible) View.VISIBLE else View.GONE
    }

    fun setStatus(text: String?, isError: Boolean, onTap: (() -> Unit)? = null) {
        statusTap = onTap
        if (text.isNullOrEmpty()) {
            status.visibility = View.GONE
            status.text = null
            return
        }
        status.text = text
        status.setTextColor(if (isError) st.s.error else st.s.textSecondary)
        status.visibility = View.VISIBLE
        status.isClickable = onTap != null
        status.minHeight = if (onTap != null) st.dp(28) else 0
    }

    private fun installRowMenu() {
        root.isLongClickable = true
        root.setOnLongClickListener {
            ctx.sdk.showRowMenu(handle, label, ctx.panel)
            true
        }
        val actionId = R.id.ok_action_row_menu
        root.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(actionId, ctx.str(R.string.ok_more_options)))
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                if (action == actionId) {
                    ctx.sdk.showRowMenu(handle, label, ctx.panel)
                    return true
                }
                return super.performAccessibilityAction(host, action, args)
            }
        }
    }
}

internal object StatusText {
    data class Result(val text: String?, val isError: Boolean, val retry: Boolean)

    fun <T : Any> describe(ctx: MountContext, h: ValueHandle<T>, s: BindingSnapshot<T>, format: (T) -> String): Result {
        h.effectiveDisabledReason?.let { return Result(it, false, false) }
        when (s.availability) {
            Availability.UNAVAILABLE ->
                return Result(ctx.str(R.string.ok_status_unavailable, s.unavailableReason ?: "—"), false, false)
            Availability.UNSUPPORTED ->
                return Result(ctx.str(R.string.ok_status_unsupported, s.unavailableReason ?: "—"), false, false)
            Availability.AVAILABLE -> Unit
        }
        if (s.draft != null && s.error != null) return Result(s.error, true, false)
        val engine = h.binding.kind == BindingKind.ENGINE
        when (s.outcome) {
            OpOutcome.PENDING -> return Result(ctx.str(R.string.ok_status_applying), false, false)
            OpOutcome.UNRESOLVED -> return Result(ctx.str(R.string.ok_status_unresolved), false, false)
            OpOutcome.FAILED -> {
                val base = ctx.str(R.string.ok_status_failed, s.error ?: "—")
                return if (s.retryable) Result("$base · ${ctx.str(R.string.ok_status_tap_retry)}", true, true)
                else Result(base, true, false)
            }
            OpOutcome.ROLLED_BACK -> return Result(ctx.str(R.string.ok_status_rolled_back, s.error ?: "—"), true, false)
            else -> Unit
        }
        if (s.error != null) return Result(s.error, true, false)
        if (!engine) return Result(null, false, false)
        val confirmed = s.confirmed
        if (s.stale && confirmed != null) return Result(ctx.str(R.string.ok_status_stale, format(confirmed)), false, false)
        if (confirmed == null) return Result(ctx.str(R.string.ok_status_unknown), false, false)
        return when (s.trust) {
            Trust.MISMATCH -> Result(ctx.str(R.string.ok_status_mismatch, format(confirmed)), false, false)
            Trust.UNVERIFIED -> Result(ctx.str(R.string.ok_status_unverified), false, false)
            Trust.VERIFIED -> Result(null, false, false)
        }
    }

    fun <T : Any> apply(row: Row, h: ValueHandle<T>, s: BindingSnapshot<T>, format: (T) -> String) {
        val r = describe(row.ctx, h, s, format)
        row.setStatus(r.text, r.isError, if (r.retry) ({ h.binding.retry() }) else null)
    }

    fun <T : Any> interactive(h: ValueHandle<T>, s: BindingSnapshot<T>): Boolean =
        h.effectiveEnabled && !h.isReadOnly && s.availability == Availability.AVAILABLE
}
