package dev.overlaykit

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import dev.overlaykit.core.Appearance
import dev.overlaykit.core.Box
import dev.overlaykit.core.Disposable
import dev.overlaykit.core.EngineAdapter
import dev.overlaykit.core.Listeners
import dev.overlaykit.core.Option
import dev.overlaykit.core.Presentation
import dev.overlaykit.core.PresentationMachine
import dev.overlaykit.core.RestoreTarget
import dev.overlaykit.core.SchemaParser
import dev.overlaykit.core.SchemaResult
import dev.overlaykit.core.StateStore
import dev.overlaykit.core.Themes
import dev.overlaykit.core.Transition
import dev.overlaykit.platform.HandlerScheduler
import dev.overlaykit.platform.Platform
import dev.overlaykit.platform.WindowHost
import dev.overlaykit.ui.BubbleWindow
import dev.overlaykit.ui.ComponentRegistry
import dev.overlaykit.ui.MainWindowView
import dev.overlaykit.ui.MiniWindowView
import dev.overlaykit.ui.BubbleMenu
import dev.overlaykit.ui.MenuItem
import dev.overlaykit.ui.PanelController
import dev.overlaykit.ui.Styler
import dev.overlaykit.widgets.registerBuiltIns

/**
 * One overlay session. Owns the shared state store, the window registry and the presentation
 * state. Create it from a foreground Service (see [OverlayHostService]); call [destroy] when done.
 *
 * ```
 * val ui = OverlaySdk.create(context, adapter)
 * val main = ui.window("main", "Control workspace") { minimizeTo = MinimizeTarget.MINI }
 * val general = main.tab("display", "Display").section("general", "General")
 * val enabled = general.toggle("enabled", "Enable setting")
 * main.miniWindow { add(enabled) }
 * ui.show()
 * ```
 */
class OverlaySdk private constructor(
    context: Context,
    adapter: EngineAdapter?,
    val preferences: OverlayPreferences,
) {
    internal val handler = Handler(Looper.getMainLooper())
    internal val scheduler = HandlerScheduler(handler)
    private val appContext: Context = context.applicationContext
    internal val windowContext: Context = Platform.overlayWindowContext(appContext)
    private val errorListeners = Listeners<(String) -> Unit>()
    internal val host = WindowHost(windowContext) { msg -> reportError(msg) }

    /** Shared, authoritative state for every surface. */
    val state = StateStore(scheduler, adapter, preferences.localValues)
    internal val registry = ComponentRegistry().also { registerBuiltIns(it) }
    private val bubbleMenu = BubbleMenu(this)

    val presentation = PresentationMachine()
    private val presentationListeners = Listeners<(Presentation) -> Unit>()

    var appearance: Appearance = preferences.appearance
        private set
    private var cachedStyler: Styler? = null

    private var window: WindowHandle? = null
    private val handles = HashMap<String, ComponentHandle>()
    private var main: MainWindowView? = null
    private var mini: MiniWindowView? = null
    private var bubble: BubbleWindow? = null
    private var transitioning = false
    private var destroyed = false
    internal var stopHandler: (() -> Unit)? = null

    /** Mini contents: user customization if any, else developer defaults. */
    internal var miniIds: MutableList<String> = preferences.miniIds?.toMutableList() ?: ArrayList()
        private set
    private var miniCustomized = preferences.miniIds != null

    var bubbleTapTarget: RestoreTarget
        get() = presentation.bubbleTapTarget
        set(v) { presentation.bubbleTapTarget = v }

    init {
        val (expanded, visible) = preferences.presentationMemory()
        presentation.restoreMemory(expanded, visible)
    }

    companion object {
        fun create(
            context: Context,
            adapter: EngineAdapter?,
            preferences: OverlayPreferences = OverlayPreferences(context),
        ): OverlaySdk = OverlaySdk(context, adapter, preferences)
    }

    // --- construction -----------------------------------------------------------------------

    /** Declares the Main window (one per session). */
    fun window(id: String, title: String, configure: WindowConfig.() -> Unit = {}): WindowHandle {
        check(window == null) { "This SDK session already has a main window" }
        val cfg = WindowConfig().apply(configure)
        presentation.minimizeTarget = cfg.minimizeTo
        cfg.stylePreset?.let { preset -> if (!preferences.hasAppearance) applyPreset(preset, persist = false) }
        return WindowHandle(id, title, this, cfg).also { window = it }
    }

    /**
     * Builds tabs and controls from a versioned JSON schema. Validated before anything is created;
     * on error nothing changes and the errors are returned. [label] resolves localization keys.
     */
    fun loadSchema(json: String, into: WindowHandle, label: (String) -> String = { it }): SchemaResult {
        val components = SchemaParser.DEFAULT_COMPONENTS.filterKeys { registry.has(it) }
        val result = SchemaParser.parse(json, components)
        if (result !is SchemaResult.Ok) return result
        val doc = result.document
        val clash = doc.features.map { it.id }.filter { handles.containsKey(it) }
        if (clash.isNotEmpty()) return SchemaResult.Error(clash.map { "Feature id '$it' already exists" })
        val created = HashMap<String, ComponentHandle>()
        for (cat in doc.categories) {
            val features = doc.features.filter { it.category == cat.id }
            if (features.isEmpty()) continue
            val section = into.tab(cat.id, label(cat.labelKey)).section("${cat.id}.features", "")
            for (f in features) {
                val name = label(f.labelKey)
                val opts = f.options.map { Option(it.id, label(it.labelKey)) }
                val h: ComponentHandle = when (f.component) {
                    "toggle", "checkbox" -> section.toggle(f.id, name, f.default as Boolean, binding = f.binding,
                        style = if (f.component == "toggle") ToggleStyle.SWITCH else ToggleStyle.CHECKBOX)
                    "slider" -> section.slider(f.id, name, f.numeric!!.min, f.numeric.max, f.default as Double,
                        f.numeric.step, f.numeric.unit, commitPolicy = f.commitPolicy, binding = f.binding)
                    "stepper" -> section.stepper(f.id, name, f.numeric!!.min, f.numeric.max, f.default as Double,
                        if (f.numeric.step > 0) f.numeric.step else 1.0, f.numeric.unit, binding = f.binding)
                    "number" -> section.numberInput(f.id, name, f.numeric!!.min, f.numeric.max, f.default as Double,
                        f.numeric.step, f.numeric.unit, binding = f.binding)
                    "dropdown" -> section.dropdown(f.id, name, opts, f.default as String, binding = f.binding)
                    "segmented" -> section.segmented(f.id, name, opts, f.default as String, binding = f.binding)
                    "multiselect" -> {
                        @Suppress("UNCHECKED_CAST")
                        section.multiSelect(f.id, name, opts, f.default as Set<String>, binding = f.binding)
                    }
                    "text" -> section.textInput(f.id, name, f.default as String, binding = f.binding)
                    "color" -> section.colorPicker(f.id, name, f.default as Int, binding = f.binding)
                    else -> continue
                }
                f.descriptionKey?.let { h.setDescription(label(it)) }
                created[f.id] = h
                if (f.quickAccess && f.id !in into.defaultMiniIds) into.defaultMiniIds += f.id
            }
        }
        for (f in doc.features) for (r in f.requires) {
            val target = created[f.id] as? ValueHandle<*> ?: continue
            val req = created[r] as? ToggleHandle ?: continue
            target.requires(req, "Requires “${req.label}”")
        }
        onMiniDefaultsChanged()
        return result
    }

    // --- presentation -----------------------------------------------------------------------

    /** Shows the overlay: first time → Main; from Hidden → the last visible presentation. */
    fun show(): Unit = transition { presentation.show() }
    fun hide(): Unit = transition { presentation.hide() }
    fun minimize(): Unit = transition { presentation.minimize() }
    fun collapse(): Unit = transition { presentation.collapse() }
    fun restoreMain(): Unit = transition { presentation.restoreMain() }
    fun openMini(): Unit = transition { presentation.openMini() }
    internal fun bubbleTap(): Unit = transition { presentation.bubbleTap() }

    fun observePresentation(listener: (Presentation) -> Unit): Disposable = presentationListeners.add(listener)

    /** Asks the hosting service to stop (windows removed, engine disconnected). */
    fun requestStop(): Unit = onMain { stopHandler?.invoke() ?: destroy() }

    private fun transition(step: () -> Transition): Unit = onMain {
        if (destroyed) return@onMain
        if (transitioning) { handler.post { transition(step) }; return@onMain }
        transitioning = true
        try {
            applyTransition(step())
        } finally {
            transitioning = false
        }
    }

    private fun applyTransition(t: Transition) {
        bubbleMenu.dismiss()
        val to = t.to
        if (to != Presentation.HIDDEN && !Platform.canDrawOverlays(appContext)) {
            reportError(appContext.getString(R.string.ok_permission_missing))
            presentation.hide()
            closeAll()
            return
        }
        if (to != Presentation.MAIN) { main?.destroy(); main = null }
        if (to != Presentation.MINI) { mini?.destroy(); mini = null }
        if (to != Presentation.BUBBLE) { bubble?.destroy(); bubble = null }
        val ok = when (to) {
            Presentation.MAIN -> main != null || openMain()
            Presentation.MINI -> mini != null || openMiniWindow()
            Presentation.BUBBLE -> bubble != null || openBubble()
            Presentation.HIDDEN -> true
        }
        if (!ok) {
            presentation.hide()
            closeAll()
        }
        preferences.savePresentationMemory(presentation.lastExpanded, presentation.lastVisible)
        presentationListeners.forEach { it(presentation.current) }
    }

    private fun openMain(): Boolean {
        val w = window ?: return false
        val v = MainWindowView(this, w)
        if (!v.attach()) { v.destroy(); return false }
        main = v
        return true
    }

    private fun openMiniWindow(): Boolean {
        val v = MiniWindowView(this)
        if (!v.attach()) { v.destroy(); return false }
        mini = v
        return true
    }

    private fun openBubble(): Boolean {
        val v = BubbleWindow(this)
        if (!v.attach()) { v.destroy(); return false }
        bubble = v
        return true
    }

    private fun closeAll() {
        bubbleMenu.dismiss()
        main?.destroy(); main = null
        mini?.destroy(); mini = null
        bubble?.destroy(); bubble = null
    }

    /** Recreates visible windows (theme, rotation, font scale). State lives outside views, so nothing resets. */
    private fun rebuildVisible() {
        cachedStyler = null
        val current = presentation.current
        closeAll()
        when (current) {
            Presentation.MAIN -> if (!openMain()) presentation.hide()
            Presentation.MINI -> if (!openMiniWindow()) presentation.hide()
            Presentation.BUBBLE -> if (!openBubble()) presentation.hide()
            Presentation.HIDDEN -> Unit
        }
    }

    /** Call from Service.onConfigurationChanged: re-clamps windows to the new bounds/insets. */
    fun onConfigurationChanged(): Unit = onMain { if (!destroyed) rebuildVisible() }

    // --- appearance -------------------------------------------------------------------------

    fun setAppearance(presetId: String): Unit = onMain { applyPreset(presetId, persist = true) }

    fun setAppearance(value: Appearance): Unit = onMain {
        appearance = value
        preferences.appearance = value
        rebuildVisible()
    }

    private fun applyPreset(presetId: String, persist: Boolean) {
        val schemeId = presetId.substringBefore('-')
        val scheme = Themes.byId(presetId) ?: Themes.byId(schemeId) ?: return
        val next = appearance.copy(schemeId = scheme.id)
        appearance = next
        if (persist) preferences.appearance = next
        if (!destroyed && presentation.current != Presentation.HIDDEN) rebuildVisible()
    }

    internal fun styler(): Styler =
        cachedStyler ?: Styler(windowContext, Themes.resolve(appearance)).also { cachedStyler = it }

    internal fun bounds(): Box = host.bounds()

    // --- mini contents ----------------------------------------------------------------------

    internal fun onMiniDefaultsChanged() {
        if (miniCustomized) return
        miniIds = ArrayList(window?.defaultMiniIds ?: emptyList())
        mini?.refresh()
    }

    fun isInMini(handle: ComponentHandle) = handle.id in miniIds

    fun setInMini(handle: ComponentHandle, inMini: Boolean): Unit = onMain {
        if (inMini == (handle.id in miniIds)) return@onMain
        if (inMini) miniIds.add(handle.id) else miniIds.remove(handle.id)
        miniCustomized = true
        preferences.miniIds = miniIds.toList()
        mini?.refresh()
    }

    internal fun miniHandles(): List<ComponentHandle> = miniIds.mapNotNull { handles[it]?.takeIf { h -> !h.isDestroyed && h.canAddToMini } }

    internal fun showRowMenu(handle: ComponentHandle, anchor: View, panel: PanelController) {
        val ctx = styler().context
        val items = ArrayList<MenuItem>()
        if (handle.canAddToMini) {
            items += if (isInMini(handle)) MenuItem(ctx.getString(R.string.ok_remove_from_mini)) { setInMini(handle, false) }
            else MenuItem(ctx.getString(R.string.ok_add_to_mini)) { setInMini(handle, true) }
        }
        if (handle is ValueHandle<*> && handle.effectiveEnabled && !handle.isReadOnly) {
            items += MenuItem(ctx.getString(R.string.ok_reset_default)) { handle.reset() }
        }
        if (items.isNotEmpty()) panel.showMenu(anchor, items)
    }

    internal fun showBubbleMenu(anchor: View) {
        val ctx = styler().context
        bubbleMenu.show(anchor, listOf(
            MenuItem(ctx.getString(R.string.ok_restore_main)) { restoreMain() },
            MenuItem(ctx.getString(R.string.ok_open_mini)) { openMini() },
            MenuItem(ctx.getString(R.string.ok_hide)) { hide() },
            MenuItem(ctx.getString(R.string.ok_stop), destructive = true) { requestStop() },
        ))
    }

    // --- registry ---------------------------------------------------------------------------

    internal fun register(h: ComponentHandle) {
        require(!handles.containsKey(h.id)) { "Duplicate component id '${h.id}'" }
        handles[h.id] = h
    }

    internal fun forget(h: ComponentHandle) {
        if (handles[h.id] === h) handles.remove(h.id)
    }

    /** Finds a live component by stable id. */
    fun find(id: String): ComponentHandle? = handles[id]?.takeIf { !it.isDestroyed }

    internal fun mainWindow(): WindowHandle? = window

    internal fun search(query: String, limit: Int = 40): List<Pair<ComponentHandle, String>> {
        val terms = query.lowercase().split(' ').filter { it.isNotBlank() }
        if (terms.isEmpty()) return emptyList()
        val out = ArrayList<Pair<ComponentHandle, String>>()
        val w = window ?: return out
        for (tab in w.tabs) for (sec in tab.sections) for (c in sec.children) {
            if (c.isDestroyed || !c.isVisible || c is DividerHandle) continue
            val hay = listOfNotNull(c.label, c.description, sec.label, tab.title).joinToString(" ").lowercase()
            if (terms.all { hay.contains(it) }) {
                out += c to listOf(tab.title, sec.label).filter { it.isNotBlank() }.joinToString(" › ")
                if (out.size >= limit) return out
            }
        }
        return out
    }

    // --- batched UI flushes -----------------------------------------------------------------

    private val dirtyProps = LinkedHashSet<ComponentHandle>()
    private val dirtySections = LinkedHashSet<SectionHandle>()
    private var flushPosted = false
    private var tabsDirty = false

    internal fun schedulePropsFlush(h: ComponentHandle) { dirtyProps += h; postFlush() }
    internal fun scheduleStructureFlush(s: SectionHandle) { dirtySections += s; postFlush() }
    internal fun scheduleTabsFlush() { tabsDirty = true; postFlush() }

    private fun postFlush() {
        if (flushPosted) return
        flushPosted = true
        handler.post {
            flushPosted = false
            val sections = dirtySections.toList(); dirtySections.clear()
            sections.forEach { s -> s.structureListeners.forEach { it() } }
            val props = dirtyProps.toList(); dirtyProps.clear()
            props.forEach { h -> h.propListeners.forEach { it() } }
            if (tabsDirty) { tabsDirty = false; main?.onTabsChanged() }
            mini?.onStructureMaybeChanged()
        }
    }

    // --- lifecycle --------------------------------------------------------------------------

    /** Connects the engine adapter. Called by [OverlayHostService] after building the UI. */
    fun start(): Unit = onMain { state.start() }

    fun observeErrors(listener: (String) -> Unit): Disposable = errorListeners.add(listener)

    internal fun reportError(message: String) {
        state.log.add(dev.overlaykit.core.DiagnosticsLog.Line(scheduler.nowMs(),
            dev.overlaykit.core.DiagnosticsLog.Level.ERROR, "window", message))
        errorListeners.forEach { it(message) }
    }

    fun destroy(): Unit = onMain {
        if (destroyed) return@onMain
        closeAll()
        destroyed = true
        presentation.hide()
        handles.values.toList().forEach { it.lifetime.dispose() }
        state.stop()
        handler.removeCallbacksAndMessages(null)
    }

    internal fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post(block)
    }
}
