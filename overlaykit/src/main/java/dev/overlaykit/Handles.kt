package dev.overlaykit

import dev.overlaykit.core.Binding
import dev.overlaykit.core.BindingKind
import dev.overlaykit.core.BindingSnapshot
import dev.overlaykit.core.ChangeSource
import dev.overlaykit.core.Codecs
import dev.overlaykit.core.CommitPolicy
import dev.overlaykit.core.Disposable
import dev.overlaykit.core.InvalidSelectionPolicy
import dev.overlaykit.core.Listeners
import dev.overlaykit.core.MinimizeTarget
import dev.overlaykit.core.NumericSpec
import dev.overlaykit.core.Option
import dev.overlaykit.core.OptionLogic

/**
 * Base for every mounted-or-mountable component. A handle is a lightweight descriptor with a
 * stable identity; views are created only while visible and are disposed when hidden.
 * All methods are main-thread safe: calls from other threads are posted to the main thread.
 */
abstract class ComponentHandle internal constructor(
    val id: String,
    val typeId: String,
    internal val sdk: OverlaySdk,
    label: String,
) {
    var label: String = label
        private set
    var description: String? = null
        private set
    var isEnabled: Boolean = true
        private set
    var disabledReason: String? = null
        private set
    var isVisible: Boolean = true
        private set
    var isReadOnly: Boolean = false
        private set
    var isDestroyed: Boolean = false
        private set

    internal var parent: SectionHandle? = null
    internal var dependencyBlock: String? = null
    internal val propListeners = Listeners<() -> Unit>()
    internal val lifetime = dev.overlaykit.core.CompositeDisposable()

    /** Whether the user may add this control to the Mini window. */
    open val canAddToMini: Boolean get() = false

    val effectiveEnabled: Boolean get() = isEnabled && dependencyBlock == null
    val effectiveDisabledReason: String? get() = if (!isEnabled) disabledReason else dependencyBlock

    fun setLabel(text: String): Unit = mutate { label = text }
    fun setDescription(text: String?): Unit = mutate { description = text }
    fun setEnabled(enabled: Boolean, reason: String? = null): Unit = mutate {
        isEnabled = enabled
        disabledReason = if (enabled) null else reason
    }
    fun setVisible(visible: Boolean): Unit = mutate { isVisible = visible }
    fun setReadOnly(readOnly: Boolean): Unit = mutate { isReadOnly = readOnly }

    /** Removes the component everywhere (Main, Mini, search) and disposes its listeners. */
    fun destroy(): Unit = sdk.onMain {
        if (isDestroyed) return@onMain
        parent?.detachChild(this)
        sdk.forget(this)
        isDestroyed = true
        onDestroyed()
        lifetime.dispose()
        propListeners.forEach { it() } // let mounted views remove themselves
        propListeners.clear()
    }

    internal open fun onDestroyed() {}

    internal fun mutate(block: () -> Unit) = sdk.onMain {
        if (isDestroyed) return@onMain
        block()
        sdk.schedulePropsFlush(this)
    }

    internal fun observeProps(listener: () -> Unit): Disposable = propListeners.add(listener)
}

/** A component bound to typed state (UI-local preference or engine-bound feature). */
abstract class ValueHandle<T : Any> internal constructor(
    id: String, typeId: String, sdk: OverlaySdk, label: String,
    val binding: Binding<T>,
) : ComponentHandle(id, typeId, sdk, label) {
    override val canAddToMini: Boolean get() = true

    /** Last confirmed value (engine) or committed value (local). Null = unknown. */
    fun getValue(): T? = binding.confirmedValue
    fun snapshot(): BindingSnapshot<T> = binding.snapshot()

    /** Local preview only; never submitted. */
    fun setDraftValue(value: T): Unit = sdk.onMain { binding.setDraft(value, ChangeSource.PROGRAM) }
    fun clearDraft(): Unit = sdk.onMain { binding.clearDraft(ChangeSource.PROGRAM) }

    /** Submits a change request through validation. For engine features this is NOT a confirmed value. */
    fun requestValue(value: T): Unit = sdk.onMain { binding.commit(value, ChangeSource.PROGRAM) }

    /** Requests the default value through the normal mutation path. */
    fun reset(): Unit = requestValue(binding.defaultValue)

    fun observe(listener: (BindingSnapshot<T>, ChangeSource) -> Unit): Disposable =
        binding.observe(listener).also { lifetime += it }

    /** Fires only when the confirmed value actually changes. */
    fun onConfirmedChange(listener: (T?) -> Unit): Disposable {
        var last = binding.confirmedValue
        return observe { s, _ -> if (s.confirmed != last) { last = s.confirmed; listener(s.confirmed) } }
    }

    fun onError(listener: (String) -> Unit): Disposable {
        var last: String? = null
        return observe { s, _ -> if (s.error != null && s.error != last) listener(s.error); last = s.error }
    }

    /** Disables this control until [required] is confirmed true (declarative dependency). */
    fun requires(required: ToggleHandle, reason: String = "Requires “${required.label}”") {
        val d = required.binding.observe { s, _ -> applyDependency(s.confirmed == true, reason) }
        lifetime += d
        applyDependency(required.binding.confirmedValue == true, reason)
    }

    private fun applyDependency(ok: Boolean, reason: String): Unit = mutate { dependencyBlock = if (ok) null else reason }

    override fun onDestroyed() {
        sdk.state.unbind(binding.featureId)
    }
}

enum class ToggleStyle { SWITCH, CHECKBOX }

class ToggleHandle internal constructor(
    id: String, sdk: OverlaySdk, label: String, binding: Binding<Boolean>, val style: ToggleStyle,
) : ValueHandle<Boolean>(id, if (style == ToggleStyle.SWITCH) "toggle" else "checkbox", sdk, label, binding)

enum class NumberStyle { SLIDER, STEPPER, INPUT }

class NumberHandle internal constructor(
    id: String, sdk: OverlaySdk, label: String, binding: Binding<Double>,
    spec: NumericSpec, commitPolicy: CommitPolicy, val style: NumberStyle,
) : ValueHandle<Double>(id, when (style) {
    NumberStyle.SLIDER -> "slider"
    NumberStyle.STEPPER -> "stepper"
    NumberStyle.INPUT -> "number"
}, sdk, label, binding) {
    var spec: NumericSpec = spec
        private set
    var commitPolicy: CommitPolicy = commitPolicy
        private set

    init {
        binding.validator = { this.spec.validate(it) }
    }

    /** Changes the range without changing the value. Invalid ranges are rejected and reported. */
    fun setRange(min: Number, max: Number): Boolean = trySpec { it.copy(min = min.toDouble(), max = max.toDouble()) }
    fun setStep(step: Number): Boolean = trySpec { it.copy(step = step.toDouble(), precision = NumericSpec.autoPrecision(step.toDouble())) }
    fun setUnit(unit: String?): Unit = mutate { spec = spec.copy(unit = unit) }

    private fun trySpec(change: (NumericSpec) -> NumericSpec): Boolean {
        val next = runCatching { change(spec) }.getOrNull() ?: return false
        mutate { spec = next }
        return true
    }
}

/** Shared option behaviour for dropdown, segmented and multi-select controls. */
interface OptionsHolder {
    val options: List<Option>
    fun setOptions(newOptions: List<Option>): List<String>
}

class DropdownHandle internal constructor(
    id: String, typeId: String, sdk: OverlaySdk, label: String, binding: Binding<String>,
    options: List<Option>, val placeholder: String, val searchable: Boolean?, val allowClear: Boolean,
    var invalidPolicy: InvalidSelectionPolicy = InvalidSelectionPolicy.MARK_UNAVAILABLE,
) : ValueHandle<String>(id, typeId, sdk, label, binding), OptionsHolder {
    final override var options: List<Option> = options
        private set

    /**
     * Replaces options at runtime. Selection is preserved by ID; a removed selection is marked
     * unavailable (or its draft cleared) — never replaced by another option and never submitted.
     * Returns validation errors (empty = applied).
     */
    private val knownLabels = HashMap<String, String>()

    /** Label for an id, including options that were removed at runtime (last known name). */
    fun labelFor(id: String): String = optionFor(id)?.label ?: knownLabels[id] ?: id

    override fun setOptions(newOptions: List<Option>): List<String> {
        val errors = OptionLogic.validate(newOptions)
        if (errors.isNotEmpty()) return errors
        mutate {
            options.forEach { knownLabels[it.id] = it.label }
            options = newOptions
            val draft = binding.snapshot().draft
            if (draft != null && newOptions.none { it.id == draft } && invalidPolicy == InvalidSelectionPolicy.CLEAR_DRAFT) {
                binding.clearDraft(ChangeSource.PROGRAM)
            }
        }
        return emptyList()
    }

    fun optionFor(id: String?): Option? = options.firstOrNull { it.id == id }

    companion object {
        /** Value meaning "nothing selected". */
        const val NO_SELECTION = ""
    }
}

class MultiSelectHandle internal constructor(
    id: String, sdk: OverlaySdk, label: String, binding: Binding<Set<String>>,
    options: List<Option>, val placeholder: String,
) : ValueHandle<Set<String>>(id, "multiselect", sdk, label, binding), OptionsHolder {
    final override var options: List<Option> = options
        private set

    override fun setOptions(newOptions: List<Option>): List<String> {
        val errors = OptionLogic.validate(newOptions)
        if (errors.isNotEmpty()) return errors
        mutate { options = newOptions }
        return emptyList()
    }
}

class TextHandle internal constructor(
    id: String, sdk: OverlaySdk, label: String, binding: Binding<String>,
    val hint: String?, val maxLength: Int,
) : ValueHandle<String>(id, "text", sdk, label, binding) {
    fun setValidator(validator: ((String) -> String?)?) = mutate {
        binding.validator = { v -> if (v.length > maxLength) "Too long (max $maxLength)" else validator?.invoke(v) }
    }

    init {
        binding.validator = { v -> if (v.length > maxLength) "Too long (max $maxLength)" else null }
    }
}

class ColorHandle internal constructor(
    id: String, sdk: OverlaySdk, label: String, binding: Binding<Int>,
    val alphaEnabled: Boolean, val swatches: List<Int>,
) : ValueHandle<Int>(id, "color", sdk, label, binding)

class ButtonHandle internal constructor(
    id: String, sdk: OverlaySdk, label: String,
    /** When set, a confirmation with this explicit verb is shown first (consequential actions). */
    val confirmVerb: String?,
    val destructive: Boolean,
) : ComponentHandle(id, "button", sdk, label) {
    internal val actions = Listeners<() -> Unit>()
    var isBusy: Boolean = false
        private set
    var busyText: String? = null
        private set

    override val canAddToMini: Boolean get() = confirmVerb == null

    fun onAction(listener: () -> Unit): Disposable = actions.add(listener).also { lifetime += it }

    /** Shows real pending work; the button is disabled while busy. */
    fun setBusy(busy: Boolean, text: String? = null): Unit = mutate {
        isBusy = busy
        busyText = text
    }

    internal fun fire() {
        if (!effectiveEnabled || isBusy || isDestroyed) return
        actions.forEach { it() }
    }
}

enum class LabelStyle { HEADING, BODY, SECONDARY, MONOSPACE }

class LabelHandle internal constructor(id: String, sdk: OverlaySdk, text: String, val style: LabelStyle) :
    ComponentHandle(id, "label", sdk, text) {
    fun setText(text: String): Unit = setLabel(text)
}

class KeyValueHandle internal constructor(id: String, sdk: OverlaySdk, key: String, value: String) :
    ComponentHandle(id, "keyvalue", sdk, key) {
    var value: String = value
        private set

    fun setValue(text: String): Unit = mutate { value = text }
}

class DividerHandle internal constructor(id: String, sdk: OverlaySdk) : ComponentHandle(id, "divider", sdk, "")

/** A group of components. Children can be added, removed and reordered at runtime. */
class SectionHandle internal constructor(
    id: String, sdk: OverlaySdk, title: String, val collapsible: Boolean, collapsed: Boolean,
    internal val tab: TabHandle,
) : ComponentHandle(id, "section", sdk, title) {
    private val _children = ArrayList<ComponentHandle>()
    val children: List<ComponentHandle> get() = _children
    internal val structureListeners = Listeners<() -> Unit>()
    var isCollapsed: Boolean = collapsed
        private set

    fun setCollapsed(value: Boolean): Unit = mutate { isCollapsed = value }

    private fun <H : ComponentHandle> add(h: H, index: Int = -1): H {
        sdk.register(h)
        h.parent = this
        if (index in 0.._children.size) _children.add(index, h) else _children.add(h)
        structureChanged()
        return h
    }

    internal fun detachChild(h: ComponentHandle) {
        if (_children.remove(h)) {
            h.parent = null
            structureChanged()
        }
    }

    /** Moves a child to [index] (clamped). */
    fun move(child: ComponentHandle, index: Int): Unit = sdk.onMain {
        if (!_children.remove(child)) return@onMain
        _children.add(index.coerceIn(0, _children.size), child)
        structureChanged()
    }

    private fun structureChanged() = sdk.scheduleStructureFlush(this)

    override fun onDestroyed() {
        ArrayList(_children).forEach { it.destroy() }
        tab.removeSection(this)
    }

    /** Requests defaults for every engine/local value in this section through the normal path. */
    fun requestDefaults(): Unit = sdk.onMain { _children.filterIsInstance<ValueHandle<*>>().forEach { it.reset() } }

    // --- DSL --------------------------------------------------------------------------------

    fun toggle(
        id: String, label: String, default: Boolean = false, description: String? = null,
        binding: BindingKind = BindingKind.ENGINE, style: ToggleStyle = ToggleStyle.SWITCH,
    ): ToggleHandle = add(ToggleHandle(id, sdk, label, sdk.state.bind(id, Codecs.BOOLEAN, binding, default), style))
        .also { it.setDescription(description) }

    fun checkbox(id: String, label: String, default: Boolean = false, description: String? = null,
                 binding: BindingKind = BindingKind.ENGINE) =
        toggle(id, label, default, description, binding, ToggleStyle.CHECKBOX)

    fun slider(
        id: String, label: String, min: Number, max: Number, default: Number, step: Number = 0,
        unit: String? = null, description: String? = null,
        commitPolicy: CommitPolicy = CommitPolicy.ON_RELEASE, binding: BindingKind = BindingKind.ENGINE,
    ): NumberHandle = number(id, label, min, max, default, step, unit, description, commitPolicy, binding, NumberStyle.SLIDER)

    fun stepper(
        id: String, label: String, min: Number, max: Number, default: Number, step: Number = 1,
        unit: String? = null, description: String? = null, binding: BindingKind = BindingKind.ENGINE,
    ): NumberHandle = number(id, label, min, max, default, step, unit, description, CommitPolicy.IMMEDIATE, binding, NumberStyle.STEPPER)

    fun numberInput(
        id: String, label: String, min: Number, max: Number, default: Number, step: Number = 0,
        unit: String? = null, description: String? = null, binding: BindingKind = BindingKind.ENGINE,
    ): NumberHandle = number(id, label, min, max, default, step, unit, description, CommitPolicy.EXPLICIT, binding, NumberStyle.INPUT)

    private fun number(
        id: String, label: String, min: Number, max: Number, default: Number, step: Number, unit: String?,
        description: String?, policy: CommitPolicy, binding: BindingKind, style: NumberStyle,
    ): NumberHandle {
        val spec = NumericSpec(min.toDouble(), max.toDouble(), step.toDouble(),
            NumericSpec.autoPrecision(step.toDouble()), unit)
        require(spec.validate(default.toDouble()) == null) { "Default for '$id' outside range" }
        val b = sdk.state.bind(id, Codecs.NUMBER, binding, default.toDouble())
        return add(NumberHandle(id, sdk, label, b, spec, policy, style)).also { it.setDescription(description) }
    }

    fun dropdown(
        id: String, label: String, options: List<Option>, selectedId: String? = null,
        placeholder: String = "Select…", searchable: Boolean? = null, allowClear: Boolean = false,
        description: String? = null, binding: BindingKind = BindingKind.ENGINE,
    ): DropdownHandle {
        require(OptionLogic.validate(options).isEmpty()) { "Invalid options for '$id': ${OptionLogic.validate(options)}" }
        val b = sdk.state.bind(id, Codecs.OPTION_ID, binding, selectedId ?: DropdownHandle.NO_SELECTION)
        return add(DropdownHandle(id, "dropdown", sdk, label, b, options, placeholder, searchable, allowClear))
            .also { it.setDescription(description) }
    }

    fun segmented(
        id: String, label: String, options: List<Option>, selectedId: String,
        description: String? = null, binding: BindingKind = BindingKind.ENGINE,
    ): DropdownHandle {
        require(OptionLogic.validate(options).isEmpty()) { "Invalid options for '$id'" }
        val b = sdk.state.bind(id, Codecs.OPTION_ID, binding, selectedId)
        return add(DropdownHandle(id, "segmented", sdk, label, b, options, "", false, false))
            .also { it.setDescription(description) }
    }

    fun multiSelect(
        id: String, label: String, options: List<Option>, selectedIds: Set<String> = emptySet(),
        placeholder: String = "None selected", description: String? = null,
        binding: BindingKind = BindingKind.ENGINE,
    ): MultiSelectHandle {
        require(OptionLogic.validate(options).isEmpty()) { "Invalid options for '$id'" }
        val b = sdk.state.bind(id, Codecs.OPTION_IDS, binding, selectedIds)
        return add(MultiSelectHandle(id, sdk, label, b, options, placeholder)).also { it.setDescription(description) }
    }

    fun textInput(
        id: String, label: String, default: String = "", hint: String? = null, maxLength: Int = 200,
        description: String? = null, binding: BindingKind = BindingKind.LOCAL,
    ): TextHandle = add(TextHandle(id, sdk, label, sdk.state.bind(id, Codecs.TEXT, binding, default), hint, maxLength))
        .also { it.setDescription(description) }

    fun colorPicker(
        id: String, label: String, default: Int, alphaEnabled: Boolean = false,
        swatches: List<Int> = DEFAULT_SWATCHES, description: String? = null,
        binding: BindingKind = BindingKind.ENGINE,
    ): ColorHandle = add(ColorHandle(id, sdk, label, sdk.state.bind(id, Codecs.COLOR, binding, default), alphaEnabled, swatches))
        .also { it.setDescription(description) }

    fun button(
        id: String, label: String, confirmVerb: String? = null, destructive: Boolean = false,
        description: String? = null, onAction: (() -> Unit)? = null,
    ): ButtonHandle = add(ButtonHandle(id, sdk, label, confirmVerb, destructive)).also { h ->
        h.setDescription(description)
        if (onAction != null) h.onAction(onAction)
    }

    fun label(id: String, text: String, style: LabelStyle = LabelStyle.BODY): LabelHandle =
        add(LabelHandle(id, sdk, text, style))

    fun keyValue(id: String, key: String, value: String): KeyValueHandle = add(KeyValueHandle(id, sdk, key, value))

    fun divider(id: String): DividerHandle = add(DividerHandle(id, sdk))

    companion object {
        val DEFAULT_SWATCHES: List<Int> = listOf(
            0xFF6AA7F0.toInt(), 0xFF1F63C9.toInt(), 0xFF6CCB8A.toInt(), 0xFFE8B85C.toInt(),
            0xFFFF8A80.toInt(), 0xFFB39DDB.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt(),
        )
    }
}

class TabHandle internal constructor(val id: String, title: String, internal val window: WindowHandle) {
    var title: String = title
        internal set
    private val _sections = ArrayList<SectionHandle>()
    val sections: List<SectionHandle> get() = _sections

    fun section(id: String, title: String, collapsible: Boolean = false, collapsed: Boolean = false): SectionHandle {
        val s = SectionHandle(id, window.sdk, title, collapsible, collapsed, this)
        window.sdk.register(s)
        _sections += s
        window.sdk.scheduleTabsFlush()
        return s
    }

    internal fun removeSection(s: SectionHandle) {
        if (_sections.remove(s)) window.sdk.scheduleTabsFlush()
    }
}

/** Main window configuration (applied when the window is created). */
class WindowConfig internal constructor() {
    var minimizeTo: MinimizeTarget = MinimizeTarget.MINI
    var resizable: Boolean = true
    /** Appearance preset id, e.g. "graphite" or "paper". */
    var stylePreset: String? = null
    var preferredWidthDp: Int = 300
    var preferredHeightDp: Int = 520
}

class MiniBuilder internal constructor(private val ids: MutableList<String>) {
    fun add(handle: ComponentHandle) {
        if (handle.id !in ids) ids += handle.id
    }
}

class WindowHandle internal constructor(val id: String, title: String, internal val sdk: OverlaySdk, val config: WindowConfig) {
    var title: String = title
        private set
    private val _tabs = ArrayList<TabHandle>()
    val tabs: List<TabHandle> get() = _tabs
    internal val defaultMiniIds = ArrayList<String>()

    fun tab(id: String, title: String): TabHandle {
        require(_tabs.none { it.id == id }) { "Duplicate tab id '$id'" }
        return TabHandle(id, title, this).also {
            _tabs += it
            sdk.scheduleTabsFlush()
        }
    }

    fun setTitle(text: String): Unit = sdk.onMain {
        title = text
        sdk.scheduleTabsFlush()
    }

    /** Declares the default Mini contents. The user can customize them later (persisted). */
    fun miniWindow(block: MiniBuilder.() -> Unit) {
        MiniBuilder(defaultMiniIds).block()
        sdk.onMiniDefaultsChanged()
    }

    fun minimize() = sdk.minimize()
    fun restore() = sdk.restoreMain()
    fun collapse() = sdk.collapse()
    fun hide() = sdk.hide()
    fun setAppearance(presetId: String) = sdk.setAppearance(presetId)
}
