package dev.overlaykit.sample

import android.app.Activity
import android.os.Build
import java.util.concurrent.Executors
import java.lang.reflect.Method
import dev.overlaykit.OverlayHostService
import dev.overlaykit.OverlayPreferences
import dev.overlaykit.OverlaySdk
import dev.overlaykit.LabelStyle
import dev.overlaykit.core.Availability
import dev.overlaykit.core.BindingKind
import dev.overlaykit.core.Capability
import dev.overlaykit.core.ChangeRequest
import dev.overlaykit.core.ChangeResponse
import dev.overlaykit.core.CommitPolicy
import dev.overlaykit.core.Density
import dev.overlaykit.core.EngineAdapter
import dev.overlaykit.core.EngineListener
import dev.overlaykit.core.MinimizeTarget
import dev.overlaykit.core.OpOutcome
import dev.overlaykit.core.Option
import dev.overlaykit.core.SchemaResult

/*
 * Code from README.md and docs/ copied here so the build fails if the docs drift from the API.
 * Nothing in this file runs; compiling it is the test.
 */

// README.md, "Use it in your app"
private class ReadmeService : OverlayHostService() {
    override fun createAdapter(): EngineAdapter = MyEngineAdapter()

    override fun onBuildOverlay(sdk: OverlaySdk) {
        val main = sdk.window("main", "Controls")
        val general = main.tab("display", "Display").section("general", "General")

        val enabled = general.toggle("enabled", "Enable effect")
        val amount = general.slider("amount", "Amount", min = 0, max = 100, default = 50, unit = "%")
        amount.requires(enabled)

        general.dropdown("quality", "Quality", listOf(
            Option("low", "Low"), Option("medium", "Medium"), Option("high", "High"),
        ), selectedId = "medium")

        main.miniWindow { add(enabled); add(amount) }
    }
}

private class MyEngineAdapter : SettingsAdapter(MySettings())

// docs/getting-started.md
private class ControlService : OverlayHostService() {
    override val launcherActivity: Class<out Activity> = MainActivity::class.java
    override fun createAdapter(): EngineAdapter? = null

    override fun onBuildOverlay(sdk: OverlaySdk) {
        val main = sdk.window("main", "Controls")
        val section = main.tab("general", "General").section("basics", "Basics")
        val compact = section.toggle("compact", "Compact mode", binding = BindingKind.LOCAL)
        main.miniWindow { add(compact) }
    }
}

private fun gettingStarted(activity: Activity) {
    val error: String? = OverlayHostService.start(activity, ControlService::class.java)
    OverlayHostService.send(activity, ControlService::class.java, OverlayHostService.ACTION_HIDE)
    OverlayHostService.send(activity, ControlService::class.java, OverlayHostService.ACTION_STOP)
    OverlayPreferences.resetLayoutAndAppearance(activity)
}

// docs/components.md, docs/concepts.md, docs/windows.md, docs/theming.md
private fun components(sdk: OverlaySdk) {
    val main = sdk.window("main", "Controls") {
        minimizeTo = MinimizeTarget.MINI
        resizable = true
        preferredWidthDp = 300
        stylePreset = "paper"
    }
    val tab = main.tab("display", "Display")
    val section = tab.section("general", "General", collapsible = true)

    val on = section.toggle("enabled", "Enable effect", default = false)
    section.checkbox("grid", "Show grid")
    section.toggle("haptics", "Haptics", binding = BindingKind.LOCAL)

    val amount = section.slider("amount", "Amount", min = 0, max = 100, default = 50,
        step = 1, unit = "%", commitPolicy = CommitPolicy.ON_RELEASE)
    amount.setRange(0, 200)
    amount.setStep(5)
    amount.requires(on)

    section.stepper("count", "Count", min = 0, max = 10, default = 3)
    section.numberInput("interval", "Refresh interval", min = 0.5, max = 10, default = 2, step = 0.5, unit = "s")

    val options = listOf(
        Option("low", "Low"),
        Option("medium", "Medium"),
        Option("high", "High", description = "Uses more resources"),
        Option("ultra", "Ultra", enabled = false, disabledReason = "Needs a newer device"),
    )
    section.dropdown("quality", "Quality", options, selectedId = "medium", allowClear = false)
    section.segmented("mode", "Mode", listOf(Option("auto", "Auto"), Option("manual", "Manual")), "auto")
    section.multiSelect("layers", "Layers", options, selectedIds = setOf("low"))

    val name = section.textInput("name", "Panel name", hint = "Not set", maxLength = 40)
    name.setValidator { if (it.isBlank()) "Cannot be empty" else null }

    section.colorPicker("accent", "Accent color", default = 0xFF6AA7F0.toInt(), alphaEnabled = true)

    val reset = section.button("reset", "Restore defaults", confirmVerb = "Restore", destructive = false) {
        section.requestDefaults()
    }
    reset.setBusy(true, "Restoring…")

    section.label("note", "Changes apply to the next session.", LabelStyle.SECONDARY)
    val fps = section.keyValue("fps", "Frame rate", "60")
    fps.setValue("58")
    section.divider("sep")
    section.move(fps, 0)

    main.miniWindow { add(on); add(amount) }

    val d = amount.onConfirmedChange { value -> println("amount is now $value") }
    amount.onError { message -> println(message) }
    amount.observe { snapshot, source -> println("$snapshot $source") }
    d.dispose()

    sdk.minimize(); sdk.collapse(); sdk.restoreMain(); sdk.openMini(); sdk.hide(); sdk.show()
    sdk.observePresentation { p -> println(p) }

    sdk.setAppearance("paper")
    sdk.setAppearance(sdk.appearance.copy(highContrast = true, density = Density.COMPACT))
    sdk.state.requestTimeoutMs = 4000
}

// docs/schema.md
private fun schema(sdk: OverlaySdk, json: String, myStrings: Map<String, String>) {
    val main = sdk.window("main", "Controls")
    when (val result = sdk.loadSchema(json, main) { key -> myStrings[key] ?: key }) {
        is SchemaResult.Ok -> result.document.warnings.forEach { println(it) }
        is SchemaResult.Error -> result.errors.forEach { println(it) }
    }
}

// docs/adapter.md
open class MySettings {
    var enabled = false
    var amount = 50.0
    val hdrSupported = false
    fun apply(featureId: String, value: Any): Boolean = true
    fun read(featureId: String): Any? = null
}

private open class SettingsAdapter(private val settings: MySettings) : EngineAdapter {
    override val displayName = "Renderer"
    override val isSimulated = false
    private var listener: EngineListener? = null
    private var revision = 0L

    override fun connect(listener: EngineListener) {
        this.listener = listener
        listener.onConnectionChanged(true)
    }

    override fun disconnect() { listener = null }

    override fun capabilities() = mapOf(
        "enabled" to Capability(Availability.AVAILABLE),
        "amount" to Capability(Availability.AVAILABLE),
        "hdr" to if (settings.hdrSupported) Capability(Availability.AVAILABLE)
                 else Capability(Availability.UNAVAILABLE, "Display does not support HDR"),
    )

    override fun requestSnapshot() {
        listener?.onSnapshot(mapOf("enabled" to settings.enabled, "amount" to settings.amount))
    }

    override fun submit(request: ChangeRequest) {
        val ok = settings.apply(request.featureId, request.value)
        listener?.onResponse(
            if (ok) ChangeResponse(request.requestId, request.featureId, OpOutcome.COMPLETED,
                confirmedValue = settings.read(request.featureId), revision = ++revision)
            else ChangeResponse(request.requestId, request.featureId, OpOutcome.FAILED,
                error = "Renderer refused the value", retryable = true)
        )
    }
}

// docs/native-integration.md
private object NativeEngine {
    external fun init(): Boolean
    external fun setTimingHook(enabled: Boolean): Boolean
    external fun setGammaOverride(value: Float): Float
    external fun setDebugPatch(enabled: Boolean): Boolean
    external fun lastError(): String?
}

private class NativeAdapter : EngineAdapter {
    override val displayName = "Native engine"
    override val isSimulated = false
    private val worker = Executors.newSingleThreadExecutor()
    private var listener: EngineListener? = null
    private var ready = false

    override fun connect(listener: EngineListener) {
        this.listener = listener
        worker.execute {
            ready = NativeEngine.init()
            listener.onConnectionChanged(ready)
        }
    }

    override fun disconnect() { listener = null }

    override fun capabilities(): Map<String, Capability> {
        if (!ready) return emptyMap()
        val abiOk = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "armeabi-v7a" }
        val cap = if (abiOk) Capability(Availability.AVAILABLE)
                  else Capability(Availability.UNSUPPORTED, "Needs an ARM device")
        return mapOf("timing" to cap, "gamma" to cap, "debug_patch" to cap)
    }

    override fun requestSnapshot() {}

    override fun submit(request: ChangeRequest) = worker.execute {
        val applied: Any? = when (request.featureId) {
            "timing" -> NativeEngine.setTimingHook(request.value as Boolean)
            "gamma" -> NativeEngine.setGammaOverride((request.value as Double).toFloat()).toDouble()
            "debug_patch" -> NativeEngine.setDebugPatch(request.value as Boolean)
            else -> null
        }
        val error = NativeEngine.lastError()
        listener?.onResponse(
            if (applied != null && error == null)
                ChangeResponse(request.requestId, request.featureId, OpOutcome.COMPLETED, confirmedValue = applied)
            else
                ChangeResponse(request.requestId, request.featureId, OpOutcome.FAILED,
                    error = error ?: "Unknown feature", retryable = false)
        )
    }
}

private fun nativePanel(sdk: OverlaySdk) {
    val main = sdk.window("main", "Controls")
    val native = main.tab("native", "Native").section("engine", "Engine")
    native.toggle("timing", "Frame timing hook")
    native.slider("gamma", "Gamma", min = 0.5, max = 2.5, default = 1.0, step = 0.1)
    native.toggle("debug_patch", "Skip debug check", description = "Development builds only")
}

// docs/native-integration.md, LSPlant
private object JavaHooks {
    @JvmStatic external fun isReady(): Boolean
    @JvmStatic external fun hook(target: Method, hooker: Any, callback: Method): Method?
    @JvmStatic external fun unhook(target: Method): Boolean
    @JvmStatic external fun deoptimize(method: Method): Boolean
}

private class GammaHooker {
    @Volatile var override: Float? = null
    private var backup: Method? = null
    private val target = Class.forName("com.vendor.Renderer").getDeclaredMethod("getGamma")

    fun callback(args: Array<Any?>): Any? {
        override?.let { return it }
        return backup!!.invoke(args[0], *args.copyOfRange(1, args.size))
    }

    fun install(): Boolean {
        val cb = GammaHooker::class.java.getDeclaredMethod("callback", Array<Any?>::class.java)
        backup = JavaHooks.hook(target, this, cb)?.apply { isAccessible = true }
        return backup != null
    }

    fun remove(): Boolean = JavaHooks.unhook(target).also { if (it) backup = null }
}
