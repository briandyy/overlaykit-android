package dev.overlaykit.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.overlaykit.ComponentHandle
import dev.overlaykit.OverlayPreferences
import dev.overlaykit.OverlaySdk
import dev.overlaykit.R
import dev.overlaykit.TabHandle
import dev.overlaykit.WindowHandle
import dev.overlaykit.core.Box
import dev.overlaykit.core.CompositeDisposable
import dev.overlaykit.core.Geometry
import dev.overlaykit.platform.OverlayWindow
import dev.overlaykit.platform.Platform
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Session-scoped UI memory that survives window recreation (not persisted). */
internal object MainUiMemory {
    var selectedTab: String? = null
    val scrollByTab = HashMap<String, Int>()
    var query: String? = null
}

private fun geometryKey(sdk: OverlaySdk) = Platform.orientationKey(sdk.windowContext)

private fun restorePosition(sdk: OverlaySdk, id: String, w: Int, h: Int, default: (Box) -> Pair<Int, Int>): Pair<Int, Int> {
    val b = sdk.bounds()
    val saved = sdk.preferences.geometry(id, geometryKey(sdk))
    return if (saved != null) Geometry.denormalize(saved.pos, w, h, b)
    else default(b).let { (x, y) -> Geometry.clampPosition(x, y, w, h, b) }
}

private fun savePosition(sdk: OverlaySdk, st: Styler, id: String, x: Int, y: Int, w: Int, h: Int, sizeHeight: Int?) {
    val b = sdk.bounds()
    val density = st.context.resources.displayMetrics.density
    val prev = sdk.preferences.geometry(id, geometryKey(sdk))
    val hDp = sizeHeight?.let { (it / density).roundToInt() } ?: prev?.heightDp ?: 0
    sdk.preferences.saveGeometry(id, geometryKey(sdk),
        OverlayPreferences.Geometry(Geometry.normalize(x, y, w, h, b), (w / density).roundToInt(), hDp))
}

/** Keeps a wrap-content window fully on screen when its content height changes. */
private fun keepInBounds(sdk: OverlaySdk, root: View, window: () -> OverlayWindow?) {
    root.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
        if (bottom - top != oldBottom - oldTop) {
            val w = window() ?: return@addOnLayoutChangeListener
            val (x, y) = Geometry.clampPosition(w.params.x, w.params.y, w.params.width, bottom - top, sdk.bounds())
            w.move(x, y)
        }
    }
}

// =============================================================================================
// Main window
// =============================================================================================

internal class MainWindowView(private val sdk: OverlaySdk, private val handle: WindowHandle) {
    private val st = sdk.styler()
    private val root = OverlayRoot(st.context)
    private lateinit var window: OverlayWindow
    private val bag = CompositeDisposable()
    private val mounts = ArrayList<Mounted>()
    private val header = st.horizontal()
    private val back = st.iconButton(R.drawable.ok_ic_back, st.context.getString(R.string.ok_back)) { panel.back() }
    private val title = st.text(handle.title, st.theme.titleSp, medium = true, maxLines = 1)
    private val statusDot = View(st.context)
    private val statusText = st.text(null, st.theme.captionSp, st.s.textSecondary, maxLines = 1)
    private val statusRow = st.horizontal()
    private val actions = st.horizontal()
    private val pageAction = st.button("", Styler.ButtonKind.TEXT) {}.apply { visibility = View.GONE }
    private val searchRow = st.horizontal()
    private val searchEdit = EditText(st.context)
    private val tabScroll = HorizontalScrollView(st.context).apply {
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(st.dp(24))
    }
    private val tabBar = st.horizontal()
    private val scroll = ScrollView(st.context).apply {
        isVerticalScrollBarEnabled = false
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength(st.dp(20))
    }
    private val content = st.vertical()
    private val body = FrameLayout(st.context)
    private val panel = PanelController(sdk, st, root, body, scroll) { if (::window.isInitialized) window else null }
    private var drag: DragGesture? = null
    private var resizeDrag: DragGesture? = null
    private var shownTab: String? = null
    private var userMaxHeight = 0
    private var grip: View? = null

    init {
        val b = sdk.bounds()
        val saved = sdk.preferences.geometry(handle.id, geometryKey(sdk))
        val wantW = saved?.widthDp?.let { st.dp(it) } ?: st.dp(handle.config.preferredWidthDp)
        val w = wantW.coerceIn(minOf(st.dp(248), b.width), b.width - st.dp(16))
        userMaxHeight = (saved?.heightDp?.takeIf { it > 0 }?.let { st.dp(it) } ?: (b.height * 0.62f).toInt())
            .coerceIn(minOf(st.dp(200), b.height), b.height)
        root.maxHeightPx = userMaxHeight
        buildViews()
        root.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(userMaxHeight, View.MeasureSpec.AT_MOST),
        )
        val (x, y) = restorePosition(sdk, handle.id, w, root.measuredHeight) { bb ->
            (bb.right - w - st.dp(8)) to (bb.top + (bb.height * 0.10f).toInt())
        }
        val params = Platform.overlayParams(w, WindowManager.LayoutParams.WRAP_CONTENT, "OverlayKit:main").apply { this.x = x; this.y = y }
        window = OverlayWindow(sdk.host, root, params)
        window.onBack = { onBack() }
        keepInBounds(sdk, root) { window }
    }

    fun attach(): Boolean = window.attach().also { if (it) Motion.appear(root) }

    // Test hooks (screenshot rendering).
    internal val rootView: View get() = root
    internal val panelController: PanelController get() = panel
    internal val params: WindowManager.LayoutParams get() = window.params

    private fun buildViews() {
        root.background = st.panelBackground()
        Platform.setPaneTitle(root, handle.title)
        root.onBackKey = { onBack() }
        val column = st.vertical()
        root.addView(column, FrameLayout.LayoutParams(MATCH, WRAP))

        // Header = drag region. Its buttons consume their own taps, so they never move the window.
        column.addView(st.dragHandle().also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = st.dp(6) })
        header.setPadding(st.dp(4), st.dp(0), st.dp(4), st.dp(2))
        back.visibility = View.GONE
        header.addView(back)
        val titleCol = st.vertical().apply { setPadding(st.dp(12), 0, 0, 0) }
        titleCol.addView(title, lp())
        statusDot.background = st.oval(st.s.success)
        statusRow.addView(statusDot, LinearLayout.LayoutParams(st.dp(6), st.dp(6)).apply { marginEnd = st.dp(6) })
        statusRow.addView(statusText, lp(0, WRAP, 1f))
        titleCol.addView(statusRow, lp().apply { topMargin = st.dp(3) })
        header.addView(titleCol, lp(0, WRAP, 1f))
        actions.addView(st.iconButton(R.drawable.ok_ic_search, st.context.getString(R.string.ok_search)) { toggleSearch() })
        actions.addView(st.iconButton(R.drawable.ok_ic_minimize, st.context.getString(R.string.ok_minimize)) { sdk.minimize() })
        val more = st.iconButton(R.drawable.ok_ic_more, st.context.getString(R.string.ok_more_options)) {}
        more.setOnClickListener { showMenu(more) }
        actions.addView(more)
        header.addView(actions)
        header.addView(pageAction, LinearLayout.LayoutParams(WRAP, st.dp(44)).apply { marginEnd = st.dp(4) })
        column.addView(header, lp())
        installDrag(header)

        // Search (inline, hidden until requested)
        val searchIcon = st.icon(R.drawable.ok_ic_search, st.s.textSecondary, 18)
        val searchBox = st.horizontal().apply {
            background = st.shape(st.s.sunken, st.theme.controlRadiusDp)
            setPadding(st.dp(12), 0, st.dp(4), 0)
        }
        searchEdit.apply {
            hint = st.context.getString(R.string.ok_search_hint)
            setTextColor(st.s.textPrimary)
            setHintTextColor(st.s.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, st.theme.valueSp + 1)
            background = null
            setPadding(st.dp(8), st.dp(8), st.dp(8), st.dp(8))
            minHeight = st.dp(42)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            addTextChangedListener(simpleWatcher { q -> if (MainUiMemory.query != null) { MainUiMemory.query = q; renderContent() } })
            // IME "search" only hides the keyboard; it never executes a result.
            setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_SEARCH) { window.hideKeyboard(); true } else false }
            setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_UP && !window.focusable) window.showKeyboard(this)
                false
            }
        }
        searchBox.addView(searchIcon)
        searchBox.addView(searchEdit, lp(0, WRAP, 1f))
        searchBox.addView(st.iconButton(R.drawable.ok_ic_close, st.context.getString(R.string.ok_close_search), 40) { closeSearch() })
        searchRow.setPadding(st.dp(12), st.dp(2), st.dp(12), st.dp(6))
        searchRow.addView(searchBox, lp())
        column.addView(searchRow, lp())

        tabBar.setPadding(st.dp(8), 0, st.dp(8), 0)
        tabScroll.addView(tabBar)
        column.addView(tabScroll, lp())

        scroll.addView(content, FrameLayout.LayoutParams(MATCH, WRAP))
        body.addView(scroll, FrameLayout.LayoutParams(MATCH, WRAP))
        column.addView(body, lp())
        panel.onPageChanged = { page -> onPageChanged(page) }

        if (handle.config.resizable) addResizeHandle()

        scroll.viewTreeObserver.addOnScrollChangedListener {
            shownTab?.let { if (MainUiMemory.query == null) MainUiMemory.scrollByTab[it] = scroll.scrollY }
        }
        bag += sdk.state.observeConnection { updateStatus() }
        updateStatus()
        val q = MainUiMemory.query
        searchRow.visibility = if (q != null) View.VISIBLE else View.GONE
        if (q != null) searchEdit.setText(q)
        onTabsChanged()
    }

    private fun onPageChanged(page: Page?) {
        val inPage = page != null
        back.visibility = if (inPage) View.VISIBLE else View.GONE
        actions.visibility = if (inPage) View.GONE else View.VISIBLE
        bindPageAction(pageAction, page)
        statusRow.visibility = if (inPage) View.GONE else View.VISIBLE
        title.text = page?.title ?: handle.title
        tabScroll.visibility = if (!inPage && handle.tabs.size > 1 && MainUiMemory.query == null) View.VISIBLE else View.GONE
        searchRow.visibility = if (!inPage && MainUiMemory.query != null) View.VISIBLE else View.GONE
        grip?.visibility = if (inPage) View.GONE else View.VISIBLE
        Platform.setPaneTitle(root, title.text)
    }

    private fun bindPageAction(v: TextView, page: Page?) {
        val a = page?.action
        v.visibility = if (a != null) View.VISIBLE else View.GONE
        v.text = a?.label
        v.setOnClickListener { a?.onClick?.invoke() }
    }

    private fun updateStatus() {
        val s = sdk.state
        val conn = st.context.getString(if (s.connected) R.string.ok_connected else R.string.ok_disconnected)
        statusText.text = if (s.engineIsSimulated) st.context.getString(R.string.ok_simulated_tag) + " · " + conn else conn
        statusDot.background = st.oval(if (s.connected) st.s.success else st.s.warning)
        statusRow.contentDescription = statusText.text
    }

    private fun onBack(): Boolean {
        if (panel.back()) return true
        if (MainUiMemory.query != null) { closeSearch(); return true }
        if (window.focusable) { window.hideKeyboard(); return true }
        return false
    }

    /** Panel settings as a sub-page (theme, presentation, session) — not a cramped popup. */
    private fun showMenu(@Suppress("UNUSED_PARAMETER") anchor: View) {
        val c = st.context
        val a = sdk.appearance
        panel.groupedPage(c.getString(R.string.ok_panel_settings), listOf(
            c.getString(R.string.ok_appearance) to listOf(
                MenuItem(c.getString(R.string.ok_theme_graphite), checked = a.schemeId != "paper" && !a.highContrast) {
                    sdk.setAppearance(a.copy(schemeId = "graphite", highContrast = false))
                },
                MenuItem(c.getString(R.string.ok_theme_linen), checked = a.schemeId == "paper" && !a.highContrast) {
                    sdk.setAppearance(a.copy(schemeId = "paper", highContrast = false))
                },
                MenuItem(c.getString(R.string.ok_high_contrast), checked = a.highContrast) {
                    sdk.setAppearance(a.copy(highContrast = !a.highContrast))
                },
            ),
            c.getString(R.string.ok_window) to listOf(
                MenuItem(c.getString(R.string.ok_open_mini)) { sdk.openMini() },
                MenuItem(c.getString(R.string.ok_collapse)) { sdk.collapse() },
                MenuItem(c.getString(R.string.ok_hide)) { sdk.hide() },
            ),
            null to listOf(MenuItem(c.getString(R.string.ok_stop), destructive = true) { sdk.requestStop() }),
        ))
    }

    private fun installDrag(region: View) {
        var startX = 0
        var startY = 0
        drag = DragGesture(region,
            onDragStart = { panel.dismissMenu(); startX = window.params.x; startY = window.params.y },
            onDrag = { dx, dy ->
                val (x, y) = Geometry.clampPosition(startX + dx, startY + dy, window.params.width, root.height, sdk.bounds())
                window.move(x, y)
            },
            onDragEnd = { _, _ ->
                val b = sdk.bounds()
                window.move(Geometry.magnetX(window.params.x, window.params.width, b, st.dp(20)), window.params.y)
                savePosition(sdk, st, handle.id, window.params.x, window.params.y, window.params.width, root.height, userMaxHeight)
            })
        region.setOnTouchListener(drag)
    }

    /** Corner grip: sets the panel width and its maximum height (content still wraps). */
    private fun addResizeHandle() {
        val grip = ImageView(st.context).apply {
            setImageResource(R.drawable.ok_ic_grip)
            imageTintList = android.content.res.ColorStateList.valueOf(st.s.borderStrong)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = st.context.getString(R.string.ok_resize)
        }
        root.addView(grip, FrameLayout.LayoutParams(st.dp(24), st.dp(24), Gravity.BOTTOM or Gravity.END))
        this.grip = grip
        var startW = 0
        var startH = 0
        resizeDrag = DragGesture(grip,
            onDragStart = { startW = window.params.width; startH = root.height },
            onDrag = { dx, dy ->
                val b = sdk.bounds()
                val w = (startW + dx).coerceIn(minOf(st.dp(248), b.right - window.params.x), b.right - window.params.x)
                userMaxHeight = (startH + dy).coerceIn(minOf(st.dp(200), b.bottom - window.params.y), b.bottom - window.params.y)
                root.maxHeightPx = userMaxHeight
                window.resize(w, WindowManager.LayoutParams.WRAP_CONTENT)
                root.requestLayout()
            },
            onDragEnd = { _, _ ->
                savePosition(sdk, st, handle.id, window.params.x, window.params.y, window.params.width, root.height, userMaxHeight)
            })
        grip.setOnTouchListener(resizeDrag)
    }

    private fun toggleSearch() {
        if (MainUiMemory.query != null) { closeSearch(); return }
        MainUiMemory.query = ""
        searchRow.visibility = View.VISIBLE
        tabScroll.visibility = View.GONE
        window.showKeyboard(searchEdit)
        renderContent()
    }

    private fun closeSearch() {
        window.hideKeyboard()
        MainUiMemory.query = null
        searchEdit.setText("")
        searchRow.visibility = View.GONE
        tabScroll.visibility = if (handle.tabs.size > 1) View.VISIBLE else View.GONE
        renderContent()
    }

    /** Tabs are rendered lazily: only the selected tab's sections are mounted. */
    fun onTabsChanged() {
        if (panel.currentPage == null) title.text = handle.title
        val tabs = handle.tabs
        if (MainUiMemory.selectedTab == null || tabs.none { it.id == MainUiMemory.selectedTab }) {
            MainUiMemory.selectedTab = tabs.firstOrNull()?.id
        }
        tabBar.removeAllViews()
        tabScroll.visibility = if (tabs.size > 1 && MainUiMemory.query == null && panel.currentPage == null) View.VISIBLE else View.GONE
        for (t in tabs) tabBar.addView(tabView(t))
        renderContent()
    }

    private fun tabView(t: TabHandle): View {
        val selected = t.id == MainUiMemory.selectedTab
        val label = st.text(t.title, st.theme.valueSp, if (selected) st.s.textPrimary else st.s.textSecondary,
            medium = selected, maxLines = 1)
        val indicator = View(st.context).apply {
            background = st.shape(if (selected) st.s.accent else 0, 2)
        }
        return st.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(st.dp(10), st.dp(10), st.dp(10), 0)
            minimumHeight = st.dp(44)
            addView(label, lp(WRAP, WRAP))
            addView(indicator, LinearLayout.LayoutParams(st.dp(16), st.dp(3)).apply { topMargin = st.dp(7) })
            background = st.pressable(null, 10)
            isClickable = true
            isSelected = selected
            contentDescription = t.title
            Platform.setStateDescription(this, st.context.getString(if (selected) R.string.ok_selected else R.string.ok_not_selected))
            setOnClickListener {
                if (MainUiMemory.selectedTab != t.id) {
                    MainUiMemory.selectedTab = t.id
                    onTabsChanged()
                }
            }
        }
    }

    private fun renderContent() {
        mounts.forEach { it.dispose() }
        mounts.clear()
        content.removeAllViews()
        val q = MainUiMemory.query
        if (q != null) { renderSearch(q); return }
        val tab = handle.tabs.firstOrNull { it.id == MainUiMemory.selectedTab }
        shownTab = tab?.id
        if (tab == null || tab.sections.isEmpty()) {
            content.addView(empty(st.context.getString(R.string.ok_empty_tab)), lp())
            return
        }
        val ctx = MountContext(sdk, st, Surface.MAIN, panel)
        for (s in tab.sections) {
            if (s.isDestroyed) continue
            val m = ctx.mount(s)
            mounts += m
            content.addView(m.view, lp())
        }
        content.addView(View(st.context), lp(MATCH, st.dp(10)))
        val y = MainUiMemory.scrollByTab[tab.id] ?: 0
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun renderSearch(q: String) {
        shownTab = null
        if (q.isBlank()) {
            content.addView(empty(st.context.getString(R.string.ok_search_empty)), lp())
            return
        }
        val results = sdk.search(q)
        if (results.isEmpty()) {
            content.addView(empty(st.context.getString(R.string.ok_no_results, q)), lp())
            return
        }
        val ctx = MountContext(sdk, st, Surface.SEARCH, panel)
        val wrap = st.vertical().apply { setPadding(st.dp(10), 0, st.dp(10), st.dp(10)) }
        var lastWhere: String? = null
        var card: LinearLayout? = null
        for ((h, where) in results) {
            if (where != lastWhere || card == null) {
                wrap.addView(st.caption(where.ifBlank { " " }).apply { setPadding(st.dp(8), st.dp(10), st.dp(8), st.dp(6)) }, lp())
                card = st.card().apply { clipToOutline = true }
                wrap.addView(card, lp())
                lastWhere = where
            }
            val m = ctx.mount(h)
            mounts += m
            card.addView(m.view, lp())
        }
        content.addView(wrap, lp())
    }

    private fun empty(text: String) = st.secondary(text).apply {
        gravity = Gravity.CENTER
        setPadding(st.dp(24), st.dp(28), st.dp(24), st.dp(32))
    }

    fun destroy() {
        drag?.cancel()
        resizeDrag?.cancel()
        panel.closeAll()
        mounts.forEach { it.dispose() }
        mounts.clear()
        bag.dispose()
        window.detach()
    }
}

// =============================================================================================
// Mini window: compact, genuinely interactive favourites (same bindings as Main)
// =============================================================================================

internal class MiniWindowView(private val sdk: OverlaySdk) {
    private val st = sdk.styler()
    private val root = OverlayRoot(st.context)
    private lateinit var window: OverlayWindow
    private val list = st.vertical()
    private val scroll = ScrollView(st.context).apply { isVerticalScrollBarEnabled = false }
    private val body = FrameLayout(st.context)
    private val title = st.caption(st.context.getString(R.string.ok_mini_title))
    private val back = st.iconButton(R.drawable.ok_ic_back, st.context.getString(R.string.ok_back), 40) { panel.back() }
    private val actions = st.horizontal()
    private val pageAction = st.button("", Styler.ButtonKind.TEXT) {}.apply { visibility = View.GONE; minHeight = st.dp(40) }
    private val panel = PanelController(sdk, st, root, body, scroll) { if (::window.isInitialized) window else null }
    private val mounts = LinkedHashMap<ComponentHandle, Mounted>()
    private val bag = CompositeDisposable()
    private var drag: DragGesture? = null
    private var shownIds: List<String> = emptyList()

    init {
        val b = sdk.bounds()
        val saved = sdk.preferences.geometry("mini", geometryKey(sdk))
        val w = (saved?.widthDp?.let { st.dp(it) } ?: st.dp(248)).coerceIn(minOf(st.dp(200), b.width), b.width)
        root.maxHeightPx = (b.height * 0.6f).toInt()
        buildViews()
        root.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.maxHeightPx, View.MeasureSpec.AT_MOST),
        )
        val (x, y) = restorePosition(sdk, "mini", w, root.measuredHeight) { bb -> (bb.right - w - st.dp(8)) to (bb.top + (bb.height * 0.28f).toInt()) }
        val params = Platform.overlayParams(w, WindowManager.LayoutParams.WRAP_CONTENT, "OverlayKit:mini").apply { this.x = x; this.y = y }
        window = OverlayWindow(sdk.host, root, params)
        window.onBack = { panel.back() || run { window.hideKeyboard(); true } }
        root.onBackKey = { panel.back() }
        keepInBounds(sdk, root) { window }
    }

    fun attach(): Boolean = window.attach().also { if (it) Motion.appear(root) }

    internal val rootView: View get() = root
    internal val params: WindowManager.LayoutParams get() = window.params

    private fun buildViews() {
        root.background = st.shape(st.s.background, st.theme.panelRadiusDp - 2, stroke = st.s.hairline)
        Platform.setPaneTitle(root, st.context.getString(R.string.ok_mini_title))
        val column = st.vertical()
        root.addView(column, FrameLayout.LayoutParams(MATCH, WRAP))
        val header = st.horizontal().apply { setPadding(st.dp(4), st.dp(2), st.dp(2), 0) }
        back.visibility = View.GONE
        header.addView(back)
        header.addView(title, lp(0, WRAP, 1f).apply { marginStart = st.dp(10) })
        actions.addView(st.iconButton(R.drawable.ok_ic_open, st.context.getString(R.string.ok_restore_main), 42, 18) { sdk.restoreMain() })
        actions.addView(st.iconButton(R.drawable.ok_ic_bubble, st.context.getString(R.string.ok_collapse), 42, 18) { sdk.collapse() })
        actions.addView(st.iconButton(R.drawable.ok_ic_close, st.context.getString(R.string.ok_hide), 42, 18) { sdk.hide() })
        header.addView(actions)
        header.addView(pageAction, LinearLayout.LayoutParams(WRAP, st.dp(40)))
        column.addView(header, lp())
        list.background = st.shape(st.s.card, st.theme.cardRadiusDp)
        list.clipToOutline = true
        scroll.setPadding(st.dp(8), 0, st.dp(8), st.dp(8))
        scroll.clipToPadding = true
        scroll.addView(list, FrameLayout.LayoutParams(MATCH, WRAP))
        body.addView(scroll, FrameLayout.LayoutParams(MATCH, WRAP))
        column.addView(body, lp())
        panel.onPageChanged = { page ->
            back.visibility = if (page != null) View.VISIBLE else View.GONE
            actions.visibility = if (page != null) View.GONE else View.VISIBLE
            val a = page?.action
            pageAction.visibility = if (a != null) View.VISIBLE else View.GONE
            pageAction.text = a?.label
            pageAction.setOnClickListener { a?.onClick?.invoke() }
            title.text = page?.title ?: st.context.getString(R.string.ok_mini_title)
            title.setTextColor(if (page != null) st.s.textPrimary else st.s.textSecondary)
        }
        installDrag(header)
        refresh()
    }

    private fun installDrag(region: View) {
        var sx = 0
        var sy = 0
        drag = DragGesture(region,
            onDragStart = { panel.dismissMenu(); sx = window.params.x; sy = window.params.y },
            onDrag = { dx, dy ->
                val (x, y) = Geometry.clampPosition(sx + dx, sy + dy, window.params.width, root.height, sdk.bounds())
                window.move(x, y)
            },
            onDragEnd = { _, _ ->
                val b = sdk.bounds()
                window.move(Geometry.magnetX(window.params.x, window.params.width, b, st.dp(20)), window.params.y)
                savePosition(sdk, st, "mini", window.params.x, window.params.y, window.params.width, root.height, null)
            })
        region.setOnTouchListener(drag)
    }

    fun onStructureMaybeChanged() {
        val ids = sdk.miniHandles().map { it.id }
        if (ids != shownIds) refresh()
    }

    fun refresh() {
        val wanted = sdk.miniHandles()
        shownIds = wanted.map { it.id }
        val it = mounts.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.key !in wanted) { e.value.dispose(); it.remove() }
        }
        list.removeAllViews()
        if (wanted.isEmpty()) {
            list.addView(st.secondary(st.context.getString(R.string.ok_mini_empty)).apply {
                setPadding(st.dp(14), st.dp(6), st.dp(14), st.dp(12))
            }, lp())
            return
        }
        val ctx = MountContext(sdk, st, Surface.MINI, panel)
        wanted.forEachIndexed { i, h ->
            val m = mounts.getOrPut(h) { ctx.mount(h) }
            if (i > 0) list.addView(st.divider(insetStartDp = 14))
            list.addView(m.view, lp())
        }
    }

    fun destroy() {
        drag?.cancel()
        panel.closeAll()
        mounts.values.forEach { it.dispose() }
        mounts.clear()
        bag.dispose()
        window.detach()
    }
}

// =============================================================================================
// Bubble: smallest entry point. No idle animation; snap animation only after a drag.
// =============================================================================================

@SuppressLint("ViewConstructor")
internal class BubbleView(context: Context, private val st: Styler, private val visualPx: Int) : View(context) {
    var marker: Boolean = false
        set(v) { field = v; invalidate() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = st.s.bubbleFill }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = st.s.hairline
        style = Paint.Style.STROKE
        strokeWidth = st.dp(1f)
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = st.s.bubbleIcon
        strokeWidth = st.dp(1.8f)
        strokeCap = Paint.Cap.ROUND
    }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = st.s.accent }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = st.s.warning }
    private val markerRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = st.s.bubbleFill }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = visualPx / 2f - stroke.strokeWidth
        canvas.drawCircle(cx, cy, r, fill)
        canvas.drawCircle(cx, cy, r, stroke)
        // "Tune" glyph: two slider lines with knobs — says "controls" without decoration.
        val half = r * 0.42f
        val dy = r * 0.22f
        canvas.drawLine(cx - half, cy - dy, cx + half, cy - dy, line)
        canvas.drawLine(cx - half, cy + dy, cx + half, cy + dy, line)
        canvas.drawCircle(cx + half * 0.35f, cy - dy, st.dp(3.2f), knob)
        canvas.drawCircle(cx - half * 0.35f, cy + dy, st.dp(3.2f), knob)
        if (marker) {
            val mx = cx + r * 0.68f
            val my = cy - r * 0.68f
            canvas.drawCircle(mx, my, st.dp(5.5f), markerRing)
            canvas.drawCircle(mx, my, st.dp(4f), markerPaint)
        }
    }
}

internal class BubbleWindow(private val sdk: OverlaySdk) {
    private val st = sdk.styler()
    private val visualPx = st.dp(sdk.preferences.bubbleSizeDp)
    private val sizePx = maxOf(visualPx, st.dp(48))
    private val root = OverlayRoot(st.context).apply { clipToOutline = false }
    private val bubble = BubbleView(st.context, st, visualPx)
    private val window: OverlayWindow
    private val bag = CompositeDisposable()
    private var target: OverlayWindow? = null
    private var targetView: TextView? = null
    private var animator: ValueAnimator? = null
    private var drag: DragGesture? = null

    init {
        root.addView(bubble, FrameLayout.LayoutParams(sizePx, sizePx))
        val (x, y) = restorePosition(sdk, "bubble", sizePx, sizePx) { b -> (b.right - sizePx) to (b.top + (b.height * 0.35f).toInt()) }
        val params = Platform.overlayParams(sizePx, sizePx, "OverlayKit:bubble").apply { this.x = x; this.y = y }
        window = OverlayWindow(sdk.host, root, params)
        setupInput()
        setupAccessibility()
        bag += sdk.state.observeConnection { updateMarker() }
        updateMarker()
    }

    fun attach(): Boolean = window.attach().also { if (it) Motion.appear(bubble, sizePx / 2f, sizePx / 2f, 140) }

    internal val rootView: View get() = root
    internal val params: WindowManager.LayoutParams get() = window.params

    private fun updateMarker() {
        val disconnected = sdk.state.adapter != null && !sdk.state.connected
        bubble.marker = disconnected
        bubble.contentDescription = st.context.getString(R.string.ok_bubble_desc) +
            if (disconnected) " " + st.context.getString(R.string.ok_bubble_disconnected) else ""
    }

    private fun setupInput() {
        var sx = 0
        var sy = 0
        bubble.setOnClickListener { sdk.bubbleTap() }
        drag = DragGesture(bubble,
            onLongPress = { sdk.showBubbleMenu(bubble) },
            onDragStart = {
                animator?.cancel()
                sx = window.params.x
                sy = window.params.y
                showTarget()
            },
            onDrag = { dx, dy ->
                val (x, y) = Geometry.clampPosition(sx + dx, sy + dy, sizePx, sizePx, sdk.bounds())
                window.move(x, y)
                highlightTarget(overTarget())
            },
            onDragEnd = { cancelled, vx ->
                val dropToHide = !cancelled && overTarget()
                hideTarget()
                if (dropToHide) {
                    window.move(sx, sy)
                    savePosition(sdk, st, "bubble", sx, sy, sizePx, sizePx, null)
                    sdk.hide()
                } else {
                    snapToEdge(vx)
                }
            })
        bubble.setOnTouchListener(drag)
    }

    private fun setupAccessibility() {
        val open = R.id.ok_action_open_main
        val mini = R.id.ok_action_open_mini
        val hide = R.id.ok_action_hide
        bubble.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Button"
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(open, st.context.getString(R.string.ok_restore_main)))
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(mini, st.context.getString(R.string.ok_open_mini)))
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(hide, st.context.getString(R.string.ok_hide)))
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean = when (action) {
                open -> { sdk.restoreMain(); true }
                mini -> { sdk.openMini(); true }
                hide -> { sdk.hide(); true }
                else -> super.performAccessibilityAction(host, action, args)
            }
        }
    }

    private fun snapToEdge(vx: Float) {
        val b = sdk.bounds()
        val fling = st.dp(800)
        val targetX = when {
            vx > fling -> b.right - sizePx
            vx < -fling -> b.left
            else -> Geometry.snapToNearestEdge(window.params.x, sizePx, b)
        }
        val startX = window.params.x
        val y = window.params.y
        val finish = { savePosition(sdk, st, "bubble", targetX, y, sizePx, sizePx, null) }
        if (Platform.animationsDisabled(st.context) || startX == targetX) {
            window.move(targetX, y)
            finish()
            return
        }
        animator = ValueAnimator.ofInt(startX, targetX).apply {
            duration = 180
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { window.move(it.animatedValue as Int, y) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) = finish()
            })
            start()
        }
    }

    /** Dismiss target exists only during a drag; it is not touchable and does not block the host. */
    private fun showTarget() {
        if (target != null) return
        val size = st.dp(56)
        val v = TextView(st.context).apply {
            text = "✕"
            gravity = Gravity.CENTER
            setTextColor(st.s.textPrimary)
            textSize = 18f
            background = st.shape(st.s.raised, 28, stroke = st.s.hairline)
            contentDescription = st.context.getString(R.string.ok_drop_to_hide)
        }
        val r = OverlayRoot(st.context).apply { clipToOutline = false }
        r.addView(v, FrameLayout.LayoutParams(size, size))
        val b = sdk.bounds()
        val p = Platform.overlayParams(size, size, "OverlayKit:dismiss", touchable = false).apply {
            x = b.left + (b.width - size) / 2
            y = b.bottom - size - st.dp(40)
        }
        val w = OverlayWindow(sdk.host, r, p)
        if (w.attach()) { target = w; targetView = v }
    }

    private fun overTarget(): Boolean {
        val t = target ?: return false
        val size = t.params.width
        val tx = t.params.x + size / 2f
        val ty = t.params.y + size / 2f
        val bx = window.params.x + sizePx / 2f
        val by = window.params.y + sizePx / 2f
        return hypot(tx - bx, ty - by) < st.dp(60)
    }

    private fun highlightTarget(on: Boolean) {
        targetView?.background = st.shape(if (on) st.s.error else st.s.raised, 28, stroke = st.s.hairline)
        targetView?.setTextColor(if (on) st.s.onAccent else st.s.textPrimary)
    }

    private fun hideTarget() {
        target?.detach()
        target = null
        targetView = null
    }

    fun destroy() {
        animator?.cancel()
        animator = null
        drag?.cancel()
        hideTarget()
        bag.dispose()
        window.detach()
    }
}

/**
 * The bubble is too small to host a menu, so its long-press menu is the one separate floating
 * window left. Nothing else is visible while the bubble is shown, so z-order cannot hide it.
 */
internal class BubbleMenu(private val sdk: OverlaySdk) {
    private var window: OverlayWindow? = null

    fun show(anchor: View, items: List<MenuItem>) {
        dismiss()
        val st = sdk.styler()
        val root = OverlayRoot(st.context).apply {
            background = st.shape(st.s.raised, 14, stroke = st.s.hairline)
            onOutsideTouch = { dismiss() }
            onBackKey = { dismiss(); true }
        }
        val list = st.vertical().apply { setPadding(0, st.dp(6), 0, st.dp(6)) }
        for (item in items) {
            list.addView(st.text(item.label, st.theme.valueSp + 1, if (item.destructive) st.s.error else st.s.textPrimary, maxLines = 2).apply {
                minHeight = st.dp(48)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(st.dp(16), 0, st.dp(16), 0)
                background = st.pressable(null, 0)
                isClickable = true
                setOnClickListener { dismiss(); item.action() }
            }, lp())
        }
        root.addView(list, FrameLayout.LayoutParams(MATCH, WRAP))
        val b = sdk.bounds()
        val w = minOf(st.dp(220), b.width - st.dp(16))
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(b.height, View.MeasureSpec.AT_MOST))
        val loc = IntArray(2).also { anchor.getLocationOnScreen(it) }
        val onRight = loc[0] + anchor.width / 2 > b.left + b.width / 2
        val x = if (onRight) loc[0] - w - st.dp(8) else loc[0] + anchor.width + st.dp(8)
        val place = Geometry.clampPosition(x, loc[1], w, root.measuredHeight, b)
        val p = Platform.overlayParams(w, WindowManager.LayoutParams.WRAP_CONTENT, "OverlayKit:bubbleMenu").apply {
            flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            this.x = place.first
            this.y = place.second
        }
        val win = OverlayWindow(sdk.host, root, p)
        win.onBack = { dismiss() }
        if (win.attach()) window = win
    }

    fun dismiss() {
        window?.detach()
        window = null
    }
}
