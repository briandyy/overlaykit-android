package dev.overlaykit.ui

import android.annotation.SuppressLint
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.overlaykit.ColorHandle
import dev.overlaykit.DropdownHandle
import dev.overlaykit.MultiSelectHandle
import dev.overlaykit.NumberHandle
import dev.overlaykit.OverlaySdk
import dev.overlaykit.R
import dev.overlaykit.TextHandle
import dev.overlaykit.core.ColorMath
import dev.overlaykit.core.NumberParse
import dev.overlaykit.core.Option
import dev.overlaykit.core.OptionLogic
import dev.overlaykit.platform.OverlayWindow
import dev.overlaykit.widgets.AlphaStrip
import dev.overlaykit.widgets.HueStrip
import dev.overlaykit.widgets.OkCheck
import dev.overlaykit.widgets.SaturationValuePlane
import dev.overlaykit.widgets.SwatchView

/** Header action of a sub-page (e.g. "Done"), shown top-right like HyperOS/iOS edit pages. */
internal class PageAction(val label: String, val onClick: () -> Unit)

/** One sub-page shown inside a window (replaces the window body; header shows Back + title). */
internal class Page(
    val title: String,
    val view: View,
    val keyboardField: EditText?,
    val action: PageAction? = null,
    val onClose: () -> Unit,
)

data class MenuItem(val label: String, val checked: Boolean = false, val enabled: Boolean = true,
                    val detail: String? = null, val destructive: Boolean = false, val action: () -> Unit)

/**
 * Editors, pickers, menus and confirmations live INSIDE the window that opened them.
 * Nothing is stacked as a separate overlay window, so z-order cannot put an editor behind
 * the panel, and dismissal/back handling is local and predictable.
 */
internal class PanelController(
    private val sdk: OverlaySdk,
    val st: Styler,
    private val root: OverlayRoot,
    private val body: FrameLayout,
    private val content: View,
    private val window: () -> OverlayWindow?,
) {
    var onPageChanged: ((Page?) -> Unit)? = null
    private val pages = ArrayList<Page>()
    private var layer: FrameLayout? = null
    private var savedY: Int? = null
    private var savedMaxHeight = Int.MAX_VALUE

    val currentPage: Page? get() = pages.lastOrNull()
    val hasOverlay: Boolean get() = layer != null || pages.isNotEmpty()

    // --- pages ------------------------------------------------------------------------------

    fun push(page: Page) {
        dismissMenu()
        currentPage?.view?.visibility = View.GONE
        pages += page
        content.visibility = View.GONE
        body.addView(page.view, FrameLayout.LayoutParams(MATCH, WRAP))
        Motion.slideIn(page.view)
        onPageChanged?.invoke(page)
        page.keyboardField?.let { f -> f.post { enterKeyboard(f) } }
    }

    /** Back: closes a menu first, then the top page. Returns false when nothing was open. */
    fun back(): Boolean {
        if (layer != null) { dismissMenu(); return true }
        if (pages.isEmpty()) return false
        pop()
        return true
    }

    fun pop() {
        val p = pages.removeLastOrNull() ?: return
        if (p.keyboardField != null) exitKeyboard()
        body.removeView(p.view)
        p.onClose()
        val top = currentPage
        if (top != null) top.view.visibility = View.VISIBLE else content.visibility = View.VISIBLE
        Motion.fadeIn(top?.view ?: content)
        onPageChanged?.invoke(top)
    }

    fun closeAll() {
        dismissMenu()
        while (pages.isNotEmpty()) pop()
    }

    private fun enterKeyboard(field: EditText) {
        val w = window() ?: return
        if (savedY == null) {
            savedY = w.params.y
            savedMaxHeight = root.maxHeightPx
        }
        val b = sdk.bounds()
        // Keep the editor clear of the IME: move to the top and cap the height.
        root.maxHeightPx = minOf(savedMaxHeight, (b.height * 0.5f).toInt())
        w.move(w.params.x, b.top + st.dp(8))
        w.onBack = { back() }
        w.showKeyboard(field)
    }

    private fun exitKeyboard() {
        val w = window() ?: return
        w.hideKeyboard()
        root.maxHeightPx = savedMaxHeight
        savedY?.let { y -> w.move(w.params.x, y) }
        savedY = null
        root.requestLayout()
    }

    // --- in-window menu (HyperOS-style dropdown anchored to its origin) -----------------------

    /**
     * Anchored in-window menu. Opens below the anchor, else above it; if it fits neither way
     * (small windows such as Mini) it opens as a sub-page instead. The window never grows.
     */
    fun showMenu(anchor: View, items: List<MenuItem>, widthDp: Int = 220, pageTitle: String? = null) {
        dismissMenu()
        val rowH = st.dp(48)
        val wanted = items.size * rowH + st.dp(12)
        val a = offsetInRoot(anchor)
        val margin = st.dp(8)
        val below = root.height - (a[1] + anchor.height) - margin
        val above = a[1] - margin
        val y = when {
            wanted <= below -> a[1] + anchor.height
            wanted <= above -> a[1] - wanted
            else -> { menuPage(pageTitle ?: "", items); return }
        }
        val layerView = FrameLayout(st.context)
        val scrim = View(st.context).apply {
            isClickable = true
            contentDescription = st.context.getString(R.string.ok_close)
            setOnClickListener { dismissMenu() }
        }
        layerView.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))
        val list = st.vertical().apply { setPadding(0, st.dp(6), 0, st.dp(6)) }
        for (item in items) list.addView(menuRow(item), lp())
        val card = FrameLayout(st.context).apply {
            background = st.shape(st.s.raised, 14, stroke = st.s.hairline)
            elevation = st.dp(8f)
            clipToOutline = true
            addView(list)
        }
        val width = minOf(st.dp(widthDp), root.width - 2 * margin)
        val x = (a[0] + anchor.width - width).coerceIn(margin, (root.width - width - margin).coerceAtLeast(margin))
        layerView.addView(card, FrameLayout.LayoutParams(width, wanted).apply { leftMargin = x; topMargin = y })
        root.layerView = layerView
        root.addView(layerView, FrameLayout.LayoutParams(MATCH, MATCH))
        layer = layerView
        Motion.appear(card, pivotX = width.toFloat(), pivotY = if (y >= a[1]) 0f else wanted.toFloat(), durationMs = 130)
    }

    /** The same items as a sub-page (used when a menu would not fit). */
    fun menuPage(title: String, items: List<MenuItem>) = groupedPage(title, listOf(null to items))

    /** Settings-style page: captioned groups of rows on cards. */
    fun groupedPage(title: String, groups: List<Pair<String?, List<MenuItem>>>) {
        val c = page(scroll = true)
        groups.forEachIndexed { gi, (caption, items) ->
            caption?.let { c.addView(st.caption(it).apply { setPadding(st.dp(4), st.dp(if (gi == 0) 2 else 12), st.dp(4), st.dp(6)) }, lp()) }
            val card = st.card().apply { clipToOutline = true }
            items.forEachIndexed { i, item ->
                if (i > 0) card.addView(st.divider(insetStartDp = 16))
                card.addView(menuRow(item, pageMode = true), lp())
            }
            c.addView(card, lp().apply { if (caption == null && gi > 0) topMargin = st.dp(12) })
        }
        push(Page(title, c.wrapper, null) {})
    }

    /** Anchor position relative to the window root (works before/after attach, includes scroll). */
    private fun offsetInRoot(v: View): IntArray {
        var x = 0
        var y = 0
        var cur: View? = v
        while (cur != null && cur !== root) {
            x += cur.left - cur.scrollX
            y += cur.top - cur.scrollY
            cur = cur.parent as? View
        }
        return intArrayOf(x, y)
    }

    fun dismissMenu() {
        val l = layer ?: return
        root.layerView = null
        root.removeView(l)
        layer = null
    }

    private fun menuRow(item: MenuItem, pageMode: Boolean = false): View {
        val row = st.horizontal().apply {
            minimumHeight = st.dp(48)
            setPadding(st.dp(16), st.dp(6), st.dp(12), st.dp(6))
            background = st.pressable(null, 0)
            isClickable = item.enabled
            isFocusable = item.enabled
            setOnClickListener {
                if (pageMode) pop() else dismissMenu()
                item.action()
            }
        }
        val col = st.vertical()
        col.addView(st.text(item.label, st.theme.valueSp + 1, when {
            !item.enabled -> st.s.textDisabled
            item.destructive -> st.s.error
            item.checked -> st.s.accentText
            else -> st.s.textPrimary
        }, medium = item.checked, maxLines = 2))
        item.detail?.let { col.addView(st.secondary(it, maxLines = 2), lp().apply { topMargin = st.dp(2) }) }
        row.addView(col, lp(0, WRAP, 1f))
        if (item.checked) row.addView(st.icon(R.drawable.ok_ic_check, st.s.accentText, 18), LinearLayout.LayoutParams(st.dp(18), st.dp(18)).apply { marginStart = st.dp(8) })
        row.contentDescription = item.label + (item.detail?.let { ", $it" } ?: "")
        dev.overlaykit.platform.Platform.setStateDescription(row, if (item.checked) st.context.getString(R.string.ok_selected) else null)
        return row
    }

    /** Small in-window confirmation with an explicit verb (never a generic "OK"). */
    fun confirm(title: String, message: String?, verb: String, destructive: Boolean, onConfirm: () -> Unit) {
        val c = page(scroll = false)
        message?.let { c.addView(st.secondary(it).apply { setPadding(st.dp(4), 0, st.dp(4), st.dp(12)) }, lp()) }
        c.addView(actions(
            st.button(st.context.getString(R.string.ok_cancel), Styler.ButtonKind.TONAL) { pop() },
            st.button(verb, if (destructive) Styler.ButtonKind.DESTRUCTIVE else Styler.ButtonKind.FILLED) { pop(); onConfirm() },
        ), lp())
        push(Page(title, c.wrapper, null) {})
    }

    // --- editors ----------------------------------------------------------------------------

    /**
     * Number editor: the value itself is the field (large, centred, unit beside it), flanked by
     * step buttons, with a slider for coarse moves and the range as min/max captions.
     * "Done" lives in the header; the keyboard's Done key does the same.
     */
    fun numberEditor(h: NumberHandle) {
        val spec = h.spec
        val c = page(scroll = false)
        val current = spec.snap(h.snapshot().display ?: h.binding.defaultValue)
        val type = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or
            (if (spec.effectivePrecision > 0) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0)
        val edit = EditText(st.context).apply {
            setText(spec.format(current))
            setSelection(text.length)
            inputType = type
            background = null
            gravity = Gravity.CENTER
            setTextColor(st.s.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            // Single line without horizontal scrolling: centred short numbers stay in view
            // (a scrolling single-line field can shift centred text out of its bounds).
            maxLines = 1
            setHorizontallyScrolling(false)
            setPadding(0, 0, 0, 0)
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            contentDescription = h.label
            // Wide enough for the longest legal value, so the field never scrolls its text away.
            val longest = listOf(spec.format(spec.min), spec.format(spec.max)).maxByOrNull { it.length } ?: "0"
            minWidth = (paint.measureText(longest) + st.dp(10)).toInt()
        }
        val unit = spec.unit?.let { st.text(it, 16f, st.s.textSecondary) }
        val error = errorText().apply { gravity = Gravity.CENTER }
        val slider = dev.overlaykit.widgets.OkSlider(st.context, st.s).apply {
            max = spec.progressSteps
            setPosition(spec.toProgress(current))
            contentDescription = h.label
        }
        var syncing = false
        fun setText(v: Double) {
            syncing = true
            edit.setText(spec.format(v))
            edit.setSelection(edit.text.length)
            syncing = false
            error.text = null
        }
        fun parsedOrCurrent(): Double = (spec.parse(edit.text.toString()) as? NumberParse.Valid)?.value ?: current
        fun step(dir: Int) {
            val stepSize = if (spec.step > 0) spec.step else (spec.max - spec.min) / 100.0
            val v = spec.snap(parsedOrCurrent() + dir * stepSize)
            setText(v)
            slider.setPosition(spec.toProgress(v))
        }
        fun round(icon: Int, desc: String, dir: Int) = st.iconButton(icon, desc, 44, 20) { step(dir) }.apply {
            background = st.pressable(st.oval(st.s.card), 22)
            imageTintList = android.content.res.ColorStateList.valueOf(st.s.textPrimary)
        }
        val box = st.horizontal().apply {
            background = st.shape(st.s.sunken, 16)
            setPadding(st.dp(8), st.dp(8), st.dp(8), st.dp(8))
        }
        box.addView(round(R.drawable.ok_ic_remove, st.context.getString(R.string.ok_decrease, h.label), -1))
        val mid = st.horizontal().apply { gravity = Gravity.CENTER }
        mid.addView(edit, LinearLayout.LayoutParams(WRAP, WRAP))
        unit?.let { mid.addView(it, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = st.dp(4) }) }
        box.addView(mid, lp(0, WRAP, 1f))
        box.addView(round(R.drawable.ok_ic_add, st.context.getString(R.string.ok_increase, h.label), 1))
        c.addView(box, lp())
        c.addView(slider, lp().apply { topMargin = st.dp(10) })
        val ends = st.horizontal().apply { setPadding(st.dp(4), 0, st.dp(4), 0) }
        ends.addView(st.text(spec.format(spec.min, true), st.theme.captionSp, st.s.textSecondary), lp(0, WRAP, 1f))
        ends.addView(st.text(spec.format(spec.max, true), st.theme.captionSp, st.s.textSecondary))
        c.addView(ends, lp())
        c.addView(error, lp().apply { topMargin = st.dp(6) })
        slider.onChange = { p, _ -> setText(spec.fromProgress(p)) }
        edit.addTextChangedListener(watcher { t ->
            if (syncing) return@watcher
            error.text = null
            (spec.parse(t) as? NumberParse.Valid)?.let { slider.setPosition(spec.toProgress(it.value)) }
        })
        fun apply() {
            when (val r = spec.parse(edit.text.toString())) {
                is NumberParse.Valid -> { val v = spec.snap(r.value); pop(); h.binding.commit(v) }
                is NumberParse.Partial -> error.text = st.context.getString(R.string.ok_enter_number)
                is NumberParse.Invalid -> error.text = r.reason
            }
        }
        edit.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_DONE) { apply(); true } else false }
        push(Page(h.label, c.wrapper, edit, PageAction(st.context.getString(R.string.ok_done)) { apply() }) {})
    }

    fun textEditor(h: TextHandle) {
        val c = page(scroll = false)
        val edit = field(h.snapshot().display ?: "", h.hint, InputType.TYPE_CLASS_TEXT)
        edit.filters = arrayOf(InputFilter.LengthFilter(h.maxLength))
        val error = errorText()
        val counter = st.text(null, st.theme.captionSp, st.s.textSecondary)
        fun count() { counter.text = "${edit.text.length} / ${h.maxLength}" }
        count()
        edit.addTextChangedListener(watcher { error.text = null; count() })
        c.addView(edit, lp())
        val meta = st.horizontal().apply { setPadding(st.dp(4), st.dp(6), st.dp(4), 0) }
        meta.addView(error, lp(0, WRAP, 1f))
        meta.addView(counter)
        c.addView(meta, lp())
        fun apply() {
            val v = edit.text.toString()
            val err = h.binding.validator?.invoke(v)
            if (err != null) { error.text = err; return }
            pop()
            h.binding.commit(v)
        }
        edit.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_DONE) { apply(); true } else false }
        push(Page(h.label, c.wrapper, edit, PageAction(st.context.getString(R.string.ok_done)) { apply() }) {})
    }

    /**
     * Single choice. Short lists open as an anchored in-window menu (fast, no navigation);
     * long or searchable lists open as a page with search.
     */
    fun optionPicker(h: DropdownHandle, anchor: View) {
        val selected = h.snapshot().display
        fun choose(o: Option) {
            if (o.id != h.snapshot().confirmed || h.snapshot().requested != null) h.binding.commit(o.id)
        }
        val searchable = h.searchable ?: (h.options.size > 7)
        if (!searchable && h.options.size <= 7) {
            val items = h.options.map { o ->
                MenuItem(o.label, checked = o.id == selected, enabled = o.enabled,
                    detail = if (!o.enabled) o.disabledReason ?: st.context.getString(R.string.ok_unavailable) else o.description) { choose(o) }
            }.toMutableList()
            if (h.allowClear && !selected.isNullOrEmpty()) {
                items += MenuItem(st.context.getString(R.string.ok_clear)) { h.binding.commit(DropdownHandle.NO_SELECTION) }
            }
            showMenu(anchor, items, widthDp = 240, pageTitle = h.label)
            return
        }
        listPage(h.label, h.options, { it.id == selected }, multi = false) { o -> pop(); choose(o) }
    }

    /** Multi choice page: local draft until Done (header); Back discards. */
    fun multiPicker(h: MultiSelectHandle) {
        val draft = LinkedHashSet(h.snapshot().display ?: emptySet())
        listPage(h.label, h.options, { it.id in draft }, multi = true, draft = draft,
            action = PageAction(st.context.getString(R.string.ok_done)) {
                pop()
                if (draft != h.snapshot().display) h.binding.commit(LinkedHashSet(draft))
            }) { o -> if (!draft.remove(o.id)) draft.add(o.id) }
    }

    /** Option list page: optional search, rows on one card with hairline dividers. */
    private fun listPage(
        title: String, all: List<Option>, isSelected: (Option) -> Boolean, multi: Boolean,
        draft: MutableSet<String>? = null, action: PageAction? = null, onPick: (Option) -> Unit,
    ) {
        val c = page(scroll = false)
        var query = ""
        val card = st.card().apply { clipToOutline = true }
        val scroll = ScrollView(st.context).apply {
            addView(card)
            isVerticalScrollBarEnabled = false
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(st.dp(20))
        }
        val summary = st.text(null, st.theme.captionSp, st.s.textSecondary)
        val clear = st.text(st.context.getString(R.string.ok_clear_short), st.theme.captionSp + 0.5f, st.s.accentText, medium = true).apply {
            minHeight = st.dp(36)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(st.dp(10), 0, st.dp(4), 0)
            background = st.pressable(null, 8)
            isClickable = true
        }
        lateinit var render: () -> Unit
        fun updateSummary() {
            if (draft == null) return
            summary.text = st.context.resources.getQuantityString(R.plurals.ok_selected_count, draft.size, draft.size)
            clear.visibility = if (draft.isEmpty()) View.INVISIBLE else View.VISIBLE
        }
        render = {
            card.removeAllViews()
            val shown = OptionLogic.filter(all, query)
            if (shown.isEmpty()) {
                card.addView(st.secondary(if (all.isEmpty()) st.context.getString(R.string.ok_no_options)
                    else st.context.getString(R.string.ok_no_results, query)).apply { setPadding(st.dp(16), st.dp(14), st.dp(16), st.dp(14)) }, lp())
            }
            shown.take(200).forEachIndexed { i, o ->
                if (i > 0) card.addView(st.divider(insetStartDp = 16))
                card.addView(optionRow(o, isSelected(o), multi) { onPick(o); if (multi) render() }, lp())
            }
            updateSummary()
        }
        clear.setOnClickListener { draft?.clear(); render() }
        var searchField: EditText? = null
        if (all.size > 7) {
            val f = field("", st.context.getString(R.string.ok_search), InputType.TYPE_CLASS_TEXT, search = true)
            f.addTextChangedListener(watcher { q -> query = q; render() })
            c.addView(f, lp().apply { bottomMargin = st.dp(8) })
            searchField = f
        }
        if (draft != null) {
            val bar = st.horizontal().apply { setPadding(st.dp(4), 0, 0, st.dp(4)) }
            bar.addView(summary, lp(0, WRAP, 1f))
            bar.addView(clear)
            c.addView(bar, lp())
        }
        render()
        val maxListH = (sdk.bounds().height * 0.42f).toInt()
        c.addView(scroll, lp(MATCH, if (all.size > 6) minOf(maxListH, st.dp(49) * 6) else WRAP))
        // The search field only takes the keyboard when tapped (no focus stealing on open).
        searchField?.setOnTouchListener { v, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP && window()?.focusable != true) enterKeyboard(v as EditText)
            false
        }
        push(Page(title, c.wrapper, null, action) { if (searchField != null && savedY != null) exitKeyboard() })
    }

    private fun optionRow(o: Option, selected: Boolean, multi: Boolean, onClick: () -> Unit): View {
        val row = st.horizontal().apply {
            minimumHeight = st.dp(48)
            setPadding(st.dp(16), st.dp(6), st.dp(8), st.dp(6))
            background = st.pressable(null, 0)
            isClickable = o.enabled
            setOnClickListener { onClick() }
        }
        val col = st.vertical()
        col.addView(st.text(o.label, color = if (o.enabled) (if (selected && !multi) st.s.accentText else st.s.textPrimary) else st.s.textDisabled,
            medium = selected && !multi, maxLines = 2))
        val detail = if (!o.enabled) o.disabledReason ?: st.context.getString(R.string.ok_unavailable) else o.description
        detail?.let { col.addView(st.secondary(it, maxLines = 2), lp().apply { topMargin = st.dp(2) }) }
        row.addView(col, lp(0, WRAP, 1f))
        if (multi) {
            val check = OkCheck(st.context, st.s).apply {
                isChecked = selected
                isClickable = false
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            row.addView(check, LinearLayout.LayoutParams(st.dp(40), st.dp(40)))
        } else if (selected) {
            row.addView(st.icon(R.drawable.ok_ic_check, st.s.accentText, 20), LinearLayout.LayoutParams(st.dp(20), st.dp(20)).apply { marginEnd = st.dp(8) })
        }
        row.contentDescription = o.label + (detail?.let { ", $it" } ?: "")
        dev.overlaykit.platform.Platform.setStateDescription(row,
            st.context.getString(if (selected) R.string.ok_selected else R.string.ok_not_selected))
        return row
    }

    /** HSV plane + hue + optional alpha + HEX + swatches; live preview via draft, Apply commits. */
    fun colorPicker(h: ColorHandle) {
        val original = h.snapshot().display ?: h.binding.defaultValue
        var committed = false
        val c = page(scroll = true)
        val hsv = ColorMath.toHsv(original)
        var alphaValue = if (h.alphaEnabled) ColorMath.alpha(original) else 255
        val plane = SaturationValuePlane(st.context).apply {
            hue = hsv[0]; sat = hsv[1]; value = hsv[2]
            contentDescription = st.context.getString(R.string.ok_sat_val)
        }
        val hueStrip = HueStrip(st.context).apply { hue = hsv[0]; contentDescription = st.context.getString(R.string.ok_hue) }
        val alphaStrip = AlphaStrip(st.context).apply {
            alpha255 = alphaValue
            color = original
            contentDescription = st.context.getString(R.string.ok_alpha)
        }
        val before = SwatchView(st.context, 28).apply { color = original; strokeColor = st.s.hairline }
        val after = SwatchView(st.context, 28).apply { color = original; strokeColor = st.s.hairline }
        val hex = field(ColorMath.toHex(original, h.alphaEnabled), "#RRGGBB",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)
        hex.filters = arrayOf(InputFilter.LengthFilter(9))
        hex.typeface = android.graphics.Typeface.MONOSPACE
        val error = errorText()
        var syncing = false
        fun current() = ColorMath.fromHsv(hueStrip.hue, plane.sat, plane.value, alphaValue)
        fun push(updateHex: Boolean) {
            val col = current()
            after.color = col
            alphaStrip.color = col
            if (updateHex) { syncing = true; hex.setText(ColorMath.toHex(col, h.alphaEnabled)); syncing = false }
            h.binding.setDraft(col)
        }
        plane.onChange = { push(true) }
        hueStrip.onChange = { plane.hue = hueStrip.hue; push(true) }
        alphaStrip.onChange = { alphaValue = alphaStrip.alpha255; push(true) }
        hex.addTextChangedListener(watcher { t ->
            if (syncing) return@watcher
            val parsed = ColorMath.parseHex(t)
            if (parsed == null) { error.text = if (t.length >= 7) st.context.getString(R.string.ok_invalid_hex) else null; return@watcher }
            error.text = null
            val p = if (h.alphaEnabled) parsed else ColorMath.withAlpha(parsed, 255)
            val v = ColorMath.toHsv(p)
            hueStrip.hue = v[0]; hueStrip.invalidate()
            plane.hue = v[0]; plane.sat = v[1]; plane.value = v[2]; plane.invalidate()
            alphaValue = ColorMath.alpha(p); alphaStrip.alpha255 = alphaValue; alphaStrip.invalidate()
            push(false)
        })
        hex.setOnTouchListener { v, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP && window()?.focusable != true) enterKeyboard(v as EditText)
            false
        }
        c.addView(plane, lp(MATCH, st.dp(132)))
        c.addView(hueStrip, lp(MATCH, st.dp(24)).apply { topMargin = st.dp(12) })
        if (h.alphaEnabled) c.addView(alphaStrip, lp(MATCH, st.dp(24)).apply { topMargin = st.dp(10) })
        val row = st.horizontal().apply { setPadding(0, st.dp(12), 0, 0) }
        row.addView(before)
        row.addView(st.icon(R.drawable.ok_ic_arrow_forward, st.s.textSecondary, 16), LinearLayout.LayoutParams(st.dp(16), st.dp(16)).apply { marginStart = st.dp(6); marginEnd = st.dp(6) })
        row.addView(after)
        row.addView(hex, lp(0, WRAP, 1f).apply { marginStart = st.dp(12) })
        c.addView(row, lp())
        c.addView(error, lp().apply { topMargin = st.dp(4) })
        val sw = st.horizontal().apply { setPadding(0, st.dp(8), 0, 0) }
        for (sc in h.swatches.take(8)) {
            val v = SwatchView(st.context, 26).apply {
                color = sc
                strokeColor = st.s.hairline
                contentDescription = ColorMath.toHex(sc, false)
                isClickable = true
                background = st.pressable(null, 8)
                setOnClickListener { hex.setText(ColorMath.toHex(if (h.alphaEnabled) sc else ColorMath.withAlpha(sc, 255), h.alphaEnabled)) }
            }
            sw.addView(v, lp(0, st.dp(44), 1f))
        }
        c.addView(sw, lp())
        push(Page(h.label, c.wrapper, null, PageAction(st.context.getString(R.string.ok_done)) {
            committed = true
            val v = current()
            pop()
            h.binding.commit(v)
        }) {
            if (savedY != null) exitKeyboard()
            if (!committed) h.binding.clearDraft()
        })
    }

    // --- building blocks --------------------------------------------------------------------

    private class PageContent(val wrapper: View, val column: LinearLayout) {
        fun addView(v: View, p: ViewGroup.LayoutParams) = column.addView(v, p)
    }

    private fun page(scroll: Boolean): PageContent {
        val col = st.vertical().apply { setPadding(st.dp(14), st.dp(4), st.dp(14), st.dp(14)) }
        if (!scroll) return PageContent(col, col)
        val sv = ScrollView(st.context).apply { addView(col); isFillViewport = false }
        return PageContent(sv, col)
    }

    private fun actions(vararg buttons: View): View {
        val row = st.horizontal().apply { setPadding(0, st.dp(14), 0, 0) }
        buttons.forEachIndexed { i, b ->
            row.addView(b, lp(0, WRAP, 1f).apply { if (i > 0) marginStart = st.dp(10) })
        }
        return row
    }

    private fun errorText(): TextView = st.text(null, st.theme.secondarySp, st.s.error).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun field(initial: String, hint: String?, inputType: Int, search: Boolean = false): EditText =
        EditText(st.context).apply {
            setText(initial)
            setSelection(text.length)
            this.hint = hint
            this.inputType = inputType
            setTextColor(st.s.textPrimary)
            setHintTextColor(st.s.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, st.theme.labelSp)
            background = st.shape(st.s.sunken, st.theme.controlRadiusDp)
            setPadding(st.dp(14), st.dp(10), st.dp(14), st.dp(10))
            minHeight = st.dp(46)
            isSingleLine = true
            gravity = Gravity.CENTER_VERTICAL
            imeOptions = (if (search) EditorInfo.IME_ACTION_SEARCH else EditorInfo.IME_ACTION_DONE) or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }

    private fun watcher(onChanged: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) = onChanged(s?.toString() ?: "")
    }
}

internal fun simpleWatcher(onChanged: (String) -> Unit) = object : TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
    override fun afterTextChanged(s: Editable?) = onChanged(s?.toString() ?: "")
}
