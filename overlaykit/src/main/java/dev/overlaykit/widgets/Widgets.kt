package dev.overlaykit.widgets

import android.graphics.Typeface
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.TextView
import dev.overlaykit.ButtonHandle
import dev.overlaykit.ColorHandle
import dev.overlaykit.ComponentHandle
import dev.overlaykit.DividerHandle
import dev.overlaykit.DropdownHandle
import dev.overlaykit.KeyValueHandle
import dev.overlaykit.LabelHandle
import dev.overlaykit.LabelStyle
import dev.overlaykit.MultiSelectHandle
import dev.overlaykit.NumberHandle
import dev.overlaykit.R
import dev.overlaykit.SectionHandle
import dev.overlaykit.TextHandle
import dev.overlaykit.ToggleHandle
import dev.overlaykit.ToggleStyle
import dev.overlaykit.ValueHandle
import dev.overlaykit.core.BindingSnapshot
import dev.overlaykit.core.ColorMath
import dev.overlaykit.core.CommitPolicy
import dev.overlaykit.core.CompositeDisposable
import dev.overlaykit.core.Disposable
import dev.overlaykit.platform.Platform
import dev.overlaykit.ui.ComponentRegistry
import dev.overlaykit.ui.MountContext
import dev.overlaykit.ui.Mounted
import dev.overlaykit.ui.Renderer
import dev.overlaykit.ui.Row
import dev.overlaykit.ui.SimpleMounted
import dev.overlaykit.ui.StatusText
import dev.overlaykit.ui.WRAP
import dev.overlaykit.ui.lp

/** Registers the built-in component set. */
internal fun registerBuiltIns(r: ComponentRegistry) {
    r.register("section", 2, Renderer { h, c -> section(h, c) })
    r.register("label", 2, Renderer { h, c -> label(h, c) })
    r.register("keyvalue", 2, Renderer { h, c -> keyValue(h, c) })
    r.register("divider", 2, Renderer { h, c -> divider(h, c) })
    r.register("button", 2, Renderer { h, c -> button(h, c) })
    r.register("toggle", 2, Renderer { h, c -> toggle(h, c) })
    r.register("checkbox", 2, Renderer { h, c -> toggle(h, c) })
    r.register("slider", 2, Renderer { h, c -> slider(h, c) })
    r.register("stepper", 2, Renderer { h, c -> stepper(h, c) })
    r.register("number", 2, Renderer { h, c -> numberInput(h, c) })
    r.register("dropdown", 2, Renderer { h, c -> dropdown(h, c) })
    r.register("segmented", 2, Renderer { h, c -> segmented(h, c) })
    r.register("multiselect", 2, Renderer { h, c -> multiSelect(h, c) })
    r.register("text", 2, Renderer { h, c -> textInput(h, c) })
    r.register("color", 2, Renderer { h, c -> color(h, c) })
}

private fun props(h: ComponentHandle, bag: CompositeDisposable, apply: () -> Unit) {
    bag += h.observeProps { if (!h.isDestroyed) apply() }
}

private fun <T : Any> bind(h: ValueHandle<T>, bag: CompositeDisposable, apply: () -> Unit) {
    bag += h.binding.observe { _, _ -> apply() }
    props(h, bag, apply)
    apply()
}

// --- containers -------------------------------------------------------------------------------

/** Section = small caption + one tonal card holding its rows (HyperOS grouping, no outlines). */
private fun section(handle: ComponentHandle, ctx: MountContext): Mounted {
    val h = handle as SectionHandle
    val st = ctx.st
    val bag = CompositeDisposable()
    val root = st.vertical().apply { setPadding(st.dp(10), 0, st.dp(10), st.dp(8)) }
    val header = st.horizontal().apply {
        setPadding(st.dp(8), st.dp(8), st.dp(8), st.dp(6))
        setAccessibilityHeadingCompat()
    }
    val title = st.caption(h.label)
    val chevron = st.icon(R.drawable.ok_ic_expand, st.s.textSecondary, 16)
    header.addView(title, lp(0, WRAP, 1f))
    header.addView(chevron)
    val card = st.card().apply { clipToOutline = true }
    root.addView(header, lp())
    root.addView(card, lp())
    val mounts = LinkedHashMap<ComponentHandle, Mounted>()

    fun rebuild() {
        val wanted = if (h.isCollapsed) emptyList() else h.children.filter { !it.isDestroyed }
        val iter = mounts.entries.iterator()
        while (iter.hasNext()) {
            val e = iter.next()
            if (e.key !in wanted) { e.value.dispose(); iter.remove() }
        }
        card.removeAllViews()
        wanted.forEachIndexed { i, child ->
            val m = mounts.getOrPut(child) { ctx.mount(child) }
            // Hairline separators inset past the row padding (structure without boxes).
            if (i > 0 && child !is DividerHandle && wanted[i - 1] !is DividerHandle) card.addView(st.divider(insetStartDp = 16))
            card.addView(m.view, lp())
        }
        card.visibility = if (wanted.isEmpty()) View.GONE else View.VISIBLE
    }

    fun applyHeader() {
        title.text = h.label
        header.visibility = if (h.label.isBlank() && !h.collapsible) View.GONE else View.VISIBLE
        root.visibility = if (h.isVisible) View.VISIBLE else View.GONE
        chevron.visibility = if (h.collapsible) View.VISIBLE else View.GONE
        chevron.rotation = if (h.isCollapsed) -90f else 0f
        if (h.collapsible) {
            header.minimumHeight = st.dp(40)
            header.isClickable = true
            header.background = st.pressable(null, 10)
            header.contentDescription = h.label
            Platform.setStateDescription(header, ctx.str(if (h.isCollapsed) R.string.ok_collapsed else R.string.ok_expanded))
        }
    }
    header.setOnClickListener { if (h.collapsible) h.setCollapsed(!h.isCollapsed) }
    var lastCollapsed = h.isCollapsed
    props(h, bag) {
        applyHeader()
        if (lastCollapsed != h.isCollapsed) { lastCollapsed = h.isCollapsed; rebuild() }
    }
    bag += h.structureListeners.add { rebuild() }
    applyHeader()
    rebuild()
    bag += Disposable { mounts.values.forEach { it.dispose() }; mounts.clear() }
    return SimpleMounted(root, bag)
}

private fun View.setAccessibilityHeadingCompat() {
    if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
}

// --- display ----------------------------------------------------------------------------------

private fun label(handle: ComponentHandle, ctx: MountContext): Mounted {
    val h = handle as LabelHandle
    val st = ctx.st
    val t = when (h.style) {
        LabelStyle.HEADING -> st.text(h.label, st.theme.labelSp, medium = true).apply { setAccessibilityHeadingCompat() }
        LabelStyle.BODY -> st.text(h.label, st.theme.valueSp)
        LabelStyle.SECONDARY -> st.secondary(h.label)
        LabelStyle.MONOSPACE -> st.text(h.label, st.theme.secondarySp).apply { typeface = Typeface.MONOSPACE }
    }
    t.setPadding(st.pad, st.gap, st.pad, st.gap)
    val bag = CompositeDisposable()
    props(h, bag) {
        t.text = h.label
        t.visibility = if (h.isVisible) View.VISIBLE else View.GONE
    }
    return SimpleMounted(t, bag)
}

private fun keyValue(handle: ComponentHandle, ctx: MountContext): Mounted {
    val h = handle as KeyValueHandle
    val row = Row(ctx, h)
    val v = ctx.st.text(h.value, ctx.st.theme.valueSp, ctx.st.s.textSecondary, maxLines = 2).apply { gravity = Gravity.END }
    row.setTrailing(v)
    row.root.isFocusable = true
    val bag = CompositeDisposable()
    fun apply() {
        row.applyProps()
        v.text = h.value
        row.root.contentDescription = "${h.label}: ${h.value}"
    }
    props(h, bag) { apply() }
    apply()
    return SimpleMounted(row.root, bag)
}

private fun divider(handle: ComponentHandle, ctx: MountContext): Mounted {
    val d = ctx.st.divider(insetStartDp = 14)
    val bag = CompositeDisposable()
    props(handle as DividerHandle, bag) { d.visibility = if (handle.isVisible) View.VISIBLE else View.GONE }
    return SimpleMounted(d, bag)
}

// --- actions ----------------------------------------------------------------------------------

/** Action row: accent (or error) label, optional summary. Consequential actions confirm in-window. */
private fun button(handle: ComponentHandle, ctx: MountContext): Mounted {
    val h = handle as ButtonHandle
    val st = ctx.st
    val row = Row(ctx, h)
    row.label.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    row.clickable {
        val verb = h.confirmVerb
        if (verb != null) ctx.panel.confirm(h.label, h.description, verb, h.destructive) { h.fire() } else h.fire()
    }
    val bag = CompositeDisposable()
    fun apply() {
        row.applyProps()
        val enabled = h.effectiveEnabled && !h.isBusy
        row.label.text = if (h.isBusy) (h.busyText ?: h.label) else h.label
        row.label.setTextColor(when {
            !enabled -> st.s.textDisabled
            h.destructive -> st.s.error
            else -> st.s.accentText
        })
        row.root.isEnabled = enabled
        row.root.isClickable = enabled
        row.setStatus(h.effectiveDisabledReason, false)
        row.root.contentDescription = row.label.text
    }
    props(h, bag) { apply() }
    apply()
    return SimpleMounted(row.root, bag)
}

// --- boolean ----------------------------------------------------------------------------------

private fun toggle(handle: ComponentHandle, ctx: MountContext): Mounted {
    val h = handle as ToggleHandle
    val st = ctx.st
    val row = Row(ctx, h)
    val control: CompoundButton = if (h.style == ToggleStyle.SWITCH) OkSwitch(st.context, st.s) else OkCheck(st.context, st.s)
    row.setTrailing(control)
    var updating = false
    control.setOnCheckedChangeListener { _, checked -> if (!updating) h.binding.commit(checked) }
    row.clickable { if (control.isEnabled) control.toggle() }
    row.label.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    val bag = CompositeDisposable()
    bind(h, bag) {
        val s = h.binding.snapshot()
        row.applyProps()
        control.contentDescription = h.label
        updating = true
        control.isChecked = s.display ?: false
        updating = false
        val interactive = StatusText.interactive(h, s)
        control.isEnabled = interactive
        row.root.isClickable = interactive
        StatusText.apply(row, h, s) { ctx.str(if (it) R.string.ok_on else R.string.ok_off) }
    }
    return SimpleMounted(row.root, bag)
}

// --- numeric ----------------------------------------------------------------------------------

private fun slider(handle: ComponentHandle, ctx: MountContext): Mounted {
    val h = handle as NumberHandle
    val st = ctx.st
    val row = Row(ctx, h)
    val value = st.text(null, st.theme.valueSp, st.s.textSecondary).apply {
        gravity = Gravity.CENTER_VERTICAL or Gravity.END
        minHeight = st.dp(36)
        minWidth = st.dp(44)
        setPadding(st.dp(8), 0, st.dp(8), 0)
        background = st.pressable(null, 8)
        isClickable = true
        contentDescription = ctx.str(R.string.ok_edit_value)
        setOnClickListener { if (isEnabled) ctx.panel.numberEditor(h) }
    }
    row.setTrailing(value)
    val slider = OkSlider(st.context, st.s).apply { contentDescription = h.label }
    row.setBelow(slider)
    row.label.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO

    var dragging = false
    var lastImmediate = 0L
    val scheduler = ctx.sdk.scheduler
    slider.onStart = { dragging = true }
    slider.onChange = { p, _ ->
        val v = h.spec.fromProgress(p)
        h.binding.setDraft(v)
        if (h.commitPolicy == CommitPolicy.IMMEDIATE) {
            val now = scheduler.nowMs()
            if (now - lastImmediate >= 150) { lastImmediate = now; h.binding.commit(v) }
        }
    }
    slider.onStop = {
        dragging = false
        if (h.commitPolicy != CommitPolicy.EXPLICIT) h.binding.snapshot().draft?.let { h.binding.commit(it) }
    }
    slider.stateText = { value.text }

    val bag = CompositeDisposable()
    bind(h, bag) {
        val s = h.binding.snapshot()
        val spec = h.spec
        row.applyProps()
        val shown = s.display
        value.text = shown?.let { spec.format(it, withUnit = true) } ?: "—"
        if (!dragging) {
            slider.max = spec.progressSteps
            slider.setPosition(spec.toProgress(shown ?: spec.min))
        }
        val interactive = StatusText.interactive(h, s)
        slider.isEnabled = interactive
        value.isEnabled = interactive
        slider.contentDescription = h.label
        StatusText.apply(row, h, s) { spec.format(it, withUnit = true) }
    }
    bag += Disposable { if (dragging) h.binding.clearDraft() }
    return SimpleMounted(row.root, bag)
}

private fun stepper(handle: ComponentHandle, ctx: MountContext): Mounted {
    val h = handle as NumberHandle
    val st = ctx.st
    val row = Row(ctx, h)
    val box = st.horizontal()
    fun roundButton(icon: Int, desc: String) = st.iconButton(icon, desc, 36) {}.apply {
        background = st.pressable(st.oval(st.s.sunken), 20)
        imageTintList = android.content.res.ColorStateList.valueOf(st.s.textPrimary)
    }
    val minus = roundButton(R.drawable.ok_ic_remove, ctx.str(R.string.ok_decrease, h.label))
    val plus = roundButton(R.drawable.ok_ic_add, ctx.str(R.string.ok_increase, h.label))
    val value = st.text(null, st.theme.labelSp, medium = true).apply {
        gravity = Gravity.CENTER
        minWidth = st.dp(40)
        minHeight = st.dp(40)
        background = st.pressable(null, 8)
        isClickable = true
        setOnClickListener { if (isEnabled) ctx.panel.numberEditor(h) }
    }
    box.addView(minus, LinearLayout.LayoutParams(st.dp(36), st.dp(36)))
    box.addView(value, LinearLayout.LayoutParams(WRAP, st.dp(36)).apply { marginStart = st.dp(2); marginEnd = st.dp(2) })
    box.addView(plus, LinearLayout.LayoutParams(st.dp(36), st.dp(36)))
    row.setTrailing(box)
    var debounce: Disposable? = null

    fun bump(dir: Int) {
        val spec = h.spec
        val base = h.binding.snapshot().display ?: h.binding.defaultValue
        val step = if (spec.step > 0) spec.step else (spec.max - spec.min) / 100.0
        h.binding.setDraft(spec.snap(base + dir * step))
        debounce?.dispose()
        // Coalesce rapid taps into one engine request.
        debounce = ctx.sdk.scheduler.postDelayed(350) { h.binding.snapshot().draft?.let { h.binding.commit(it) } }
    }
    minus.setOnClickListener { bump(-1) }
    plus.setOnClickListener { bump(1) }

    val bag = CompositeDisposable()
    bind(h, bag) {
        val s = h.binding.snapshot()
        val spec = h.spec
        row.applyProps()
        val shown = s.display
        value.text = shown?.let { spec.format(it, withUnit = false) } ?: "—"
        val interactive = StatusText.interactive(h, s)
        minus.isEnabled = interactive && (shown ?: spec.min) > spec.min
        plus.isEnabled = interactive && (shown ?: spec.max) < spec.max
        value.isEnabled = interactive
        minus.alpha = if (minus.isEnabled) 1f else 0.38f
        plus.alpha = if (plus.isEnabled) 1f else 0.38f
        value.contentDescription = "${h.label}: ${shown?.let { spec.format(it, true) } ?: "—"}. ${ctx.str(R.string.ok_edit_value)}"
        StatusText.apply(row, h, s) { spec.format(it, withUnit = true) }
    }
    bag += Disposable {
        debounce?.dispose()
        h.binding.snapshot().draft?.let { h.binding.commit(it) } // flush coalesced taps on unmount
    }
    return SimpleMounted(row.root, bag)
}

/** Value row: secondary value text + chevron on the right; the whole row opens the editor. */
private fun <T : Any> valueRow(
    ctx: MountContext, h: ValueHandle<T>, chevronIcon: Int,
    text: (BindingSnapshot<T>) -> String, format: (T) -> String,
    leading: View? = null, open: (View) -> Unit,
): Mounted {
    val st = ctx.st
    val row = Row(ctx, h)
    val box = st.horizontal()
    leading?.let { box.addView(it, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = st.dp(8) }) }
    val value = st.text(null, st.theme.valueSp, st.s.textSecondary, maxLines = 1).apply {
        maxWidth = st.dp(if (ctx.compact) 96 else 150)
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
    }
    box.addView(value)
    val chevron = st.icon(chevronIcon, st.s.textSecondary, 16)
    box.addView(chevron, LinearLayout.LayoutParams(st.dp(16), st.dp(16)).apply { marginStart = st.dp(4); marginEnd = st.dp(4) })
    box.minimumHeight = st.dp(32)
    row.setTrailing(box)
    row.clickable { open(box) }
    row.root.tag = row
    val bag = CompositeDisposable()
    bind(h, bag) {
        val s = h.binding.snapshot()
        row.applyProps()
        value.text = text(s)
        val interactive = StatusText.interactive(h, s)
        row.root.isEnabled = interactive
        row.root.isClickable = interactive
        chevron.alpha = if (interactive) 1f else 0.4f
        row.root.contentDescription = "${h.label}: ${value.text}"
        StatusText.apply(row, h, s, format)
    }
    return SimpleMounted(row.root, bag)
}

private fun numberInput(handle: ComponentHandle, ctx: MountContext): Mounted {
    val h = handle as NumberHandle
    return valueRow(ctx, h, R.drawable.ok_ic_chevron, { s -> s.display?.let { h.spec.format(it, true) } ?: "—" },
        { h.spec.format(it, true) }) { ctx.panel.numberEditor(h) }
}

private fun textInput(handle: ComponentHandle, ctx: MountContext): Mounted {
    val h = handle as TextHandle
    return valueRow(ctx, h, R.drawable.ok_ic_chevron, { s -> s.display?.takeIf { it.isNotEmpty() } ?: (h.hint ?: "—") },
        { it }) { ctx.panel.textEditor(h) }
}

// --- options ----------------------------------------------------------------------------------

private fun dropdown(handle: ComponentHandle, ctx: MountContext): Mounted {
    val h = handle as DropdownHandle
    val m = valueRow(ctx, h, R.drawable.ok_ic_unfold, { s ->
        val id = s.display
        if (id.isNullOrEmpty()) h.placeholder else h.labelFor(id)
    }, { id -> h.labelFor(id) }) { anchor -> ctx.panel.optionPicker(h, anchor) }
    // A selection whose option was removed keeps its name and says so (never auto-replaced).
    val row = (m.view.tag as? Row)
    if (row != null && m is SimpleMounted) {
        fun check() {
            val id = h.snapshot().display
            if (!id.isNullOrEmpty() && h.optionFor(id) == null && row.status.visibility != View.VISIBLE) {
                row.setStatus(ctx.str(R.string.ok_option_removed), false)
            }
        }
        m.bag += h.binding.observe { _, _ -> check() }
        m.bag += h.observeProps { check() }
        check()
    }
    return m
}

private fun multiSelect(handle: ComponentHandle, ctx: MountContext): Mounted {
    val h = handle as MultiSelectHandle
    fun summary(ids: Set<String>?): String {
        if (ids.isNullOrEmpty()) return h.placeholder
        val labels = ids.map { id -> h.options.firstOrNull { it.id == id }?.label ?: ctx.str(R.string.ok_option_unavailable, id) }
        return if (labels.size <= 2) labels.joinToString(", ")
        else ctx.st.context.resources.getQuantityString(R.plurals.ok_selected_count, labels.size, labels.size)
    }
    return valueRow(ctx, h, R.drawable.ok_ic_chevron, { s -> summary(s.display) }, { summary(it) }) { ctx.panel.multiPicker(h) }
}

/** Segmented control: tonal track, raised selected segment (no accent flood). */
private fun segmented(handle: ComponentHandle, ctx: MountContext): Mounted {
    val h = handle as DropdownHandle
    val st = ctx.st
    val row = Row(ctx, h)
    val group = LinearLayout(st.context).apply {
        orientation = LinearLayout.HORIZONTAL
        background = st.shape(st.s.sunken, st.theme.controlRadiusDp)
        setPadding(st.dp(3), st.dp(3), st.dp(3), st.dp(3))
    }
    row.setBelow(group)
    val bag = CompositeDisposable()
    bind(h, bag) {
        val s = h.binding.snapshot()
        row.applyProps()
        val interactive = StatusText.interactive(h, s)
        group.removeAllViews()
        for (o in h.options) {
            val selected = o.id == s.display
            val item = TextView(st.context).apply {
                text = o.label
                textSize = st.theme.valueSp
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(when {
                    !o.enabled || !interactive -> st.s.textDisabled
                    selected -> st.s.textPrimary
                    else -> st.s.textSecondary
                })
                if (selected) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                minHeight = st.dp(36)
                setPadding(st.dp(8), 0, st.dp(8), 0)
                background = st.pressable(if (selected) st.shape(st.s.raised, st.theme.controlRadiusDp - 2) else null, st.theme.controlRadiusDp - 2)
                isClickable = o.enabled && interactive
                isSelected = selected
                contentDescription = o.label + if (!o.enabled) ", ${o.disabledReason ?: ctx.str(R.string.ok_unavailable)}" else ""
                Platform.setStateDescription(this, ctx.str(if (selected) R.string.ok_selected else R.string.ok_not_selected))
                setOnClickListener { if (!selected) h.binding.commit(o.id) }
            }
            group.addView(item, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        StatusText.apply(row, h, s) { id -> h.optionFor(id)?.label ?: id }
    }
    return SimpleMounted(row.root, bag)
}

// --- color ------------------------------------------------------------------------------------

private fun color(handle: ComponentHandle, ctx: MountContext): Mounted {
    val h = handle as ColorHandle
    val st = ctx.st
    val swatch = SwatchView(st.context, 22).apply { strokeColor = st.s.hairline }
    val mounted = valueRow(ctx, h, R.drawable.ok_ic_chevron, { s ->
        val c = s.display
        swatch.color = c ?: 0
        if (c == null) "—" else ColorMath.toHex(c, h.alphaEnabled && ColorMath.alpha(c) != 255)
    }, { ColorMath.toHex(it, h.alphaEnabled) }, leading = swatch) { ctx.panel.colorPicker(h) }
    return mounted
}
