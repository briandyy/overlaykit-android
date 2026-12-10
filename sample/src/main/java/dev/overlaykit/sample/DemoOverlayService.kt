package dev.overlaykit.sample

import android.app.Activity
import dev.overlaykit.LabelStyle
import dev.overlaykit.OverlayHostService
import dev.overlaykit.OverlaySdk
import dev.overlaykit.core.Availability
import dev.overlaykit.core.BindingKind
import dev.overlaykit.core.Capability
import dev.overlaykit.core.EngineAdapter
import dev.overlaykit.core.MinimizeTarget
import dev.overlaykit.core.Option
import dev.overlaykit.core.SchemaResult

/**
 * Demo overlay built with the public SDK. Everything engine-bound talks to a clearly labelled
 * SIMULATED adapter; nothing here controls another app.
 */
class DemoOverlayService : OverlayHostService() {
    private val engine = SimulatedEngineAdapter().apply {
        declare("enabled", false)
        declare("amount", 50.0)
        declare("quality", "medium")
        declare("accent", "#6AA7F0FF")
        declare("layers", listOf("grid"))
        declare("mode", "auto")
        declare("count", 3.0)
        declare("locked", false, Capability(Availability.UNAVAILABLE, "Locked by host"))
        // Schema-defined features (assets/features.json)
        declare("schema.enabled", true)
        declare("schema.intensity", 40.0)
        declare("schema.style", "flat")
    }

    override val launcherActivity: Class<out Activity> = MainActivity::class.java

    override fun createAdapter(): EngineAdapter = engine

    override fun onBuildOverlay(sdk: OverlaySdk) {
        val main = sdk.window(id = "main", title = getString(R.string.overlay_title)) {
            minimizeTo = MinimizeTarget.MINI
            resizable = true
            stylePreset = "graphite"
        }

        // --- Programmatic API (matches the spec's developer example) ---------------------------
        val display = main.tab("display", getString(R.string.tab_display)).section("general", getString(R.string.sec_general))
        val enabled = display.toggle("enabled", getString(R.string.f_enabled), default = false)
        val amount = display.slider("amount", getString(R.string.f_amount), min = 0, max = 100, default = 50, step = 1, unit = "%")
        amount.requires(enabled)
        val quality = display.dropdown("quality", getString(R.string.f_quality), options = listOf(
            Option("low", getString(R.string.q_low)),
            Option("medium", getString(R.string.q_medium)),
            Option("high", getString(R.string.q_high), description = getString(R.string.q_high_desc)),
        ), selectedId = "medium")
        val accent = display.colorPicker("accent", getString(R.string.f_accent), default = 0xFF6AA7F0.toInt(), alphaEnabled = true)
        display.segmented("mode", getString(R.string.f_mode), listOf(
            Option("auto", getString(R.string.m_auto)), Option("manual", getString(R.string.m_manual)), Option("off", getString(R.string.m_off)),
        ), selectedId = "auto")
        display.stepper("count", getString(R.string.f_count), min = 0, max = 10, default = 3)
        display.multiSelect("layers", getString(R.string.f_layers), options = (1..14).map { i ->
            Option(if (i == 1) "grid" else "layer$i", if (i == 1) getString(R.string.l_grid) else getString(R.string.l_layer, i))
        }, selectedIds = setOf("grid"))
        display.toggle("locked", getString(R.string.f_locked))
        display.button("reset", getString(R.string.f_reset), confirmVerb = getString(R.string.f_reset_verb),
            description = getString(R.string.f_reset_desc)) { display.requestDefaults() }

        // UI-local preferences (persisted, never sent to the engine)
        val prefs = main.tab("prefs", getString(R.string.tab_prefs)).section("ui", getString(R.string.sec_ui))
        prefs.textInput("nickname", getString(R.string.f_nickname), hint = getString(R.string.f_nickname_hint))
        prefs.numberInput("refresh", getString(R.string.f_refresh), min = 0.5, max = 10, default = 2, step = 0.5, unit = "s",
            binding = BindingKind.LOCAL)
        prefs.checkbox("compactMini", getString(R.string.f_compact), binding = BindingKind.LOCAL)

        // --- Declarative schema (validated before anything is created) -------------------------
        val json = assets.open("features.json").bufferedReader().use { it.readText() }
        val labels = mapOf(
            "cat.schema" to R.string.cat_schema, "feature.enabled" to R.string.f_schema_enabled,
            "feature.intensity" to R.string.f_schema_intensity, "feature.style" to R.string.f_schema_style,
            "style.flat" to R.string.s_flat, "style.outline" to R.string.s_outline, "style.solid" to R.string.s_solid,
        )
        val result = sdk.loadSchema(json, main) { key -> labels[key]?.let { getString(it) } ?: key }
        if (result is SchemaResult.Error) {
            main.tab("schema-error", "Schema").section("err", "Schema errors")
                .label("err.text", result.errors.joinToString("\n"), LabelStyle.SECONDARY)
        }

        // --- Test harness: drives the SIMULATED adapter's failure modes -------------------------
        val harness = main.tab("harness", getString(R.string.tab_harness)).section("sim", getString(R.string.sec_sim))
        harness.label("sim.note", getString(R.string.sim_note), LabelStyle.SECONDARY)
        val conn = harness.keyValue("sim.conn", getString(R.string.sim_conn), getString(R.string.sim_disconnected))
        sdk.state.observeConnection { c -> conn.setValue(getString(if (c) R.string.sim_connected else R.string.sim_disconnected)) }
        harness.button("sim.toggleConn", getString(R.string.sim_toggle_conn)) { engine.setConnected(!engine.connected) }
        harness.toggle("sim.reject", getString(R.string.sim_reject), binding = BindingKind.LOCAL)
            .onConfirmedChange { engine.rejectAll = it == true }
        harness.toggle("sim.drop", getString(R.string.sim_drop), binding = BindingKind.LOCAL)
            .onConfirmedChange { engine.dropResponses = it == true }
        harness.toggle("sim.dup", getString(R.string.sim_dup), binding = BindingKind.LOCAL)
            .onConfirmedChange { engine.duplicateResponses = it == true }
        harness.slider("sim.latency", getString(R.string.sim_latency), min = 0, max = 3000, default = 350, step = 50,
            unit = "ms", binding = BindingKind.LOCAL).onConfirmedChange { engine.latencyMs = (it ?: 350.0).toLong() }
        harness.button("sim.external", getString(R.string.sim_external)) {
            engine.simulateExternalChange("amount", (10..90).random().toDouble())
        }
        harness.button("sim.options", getString(R.string.sim_options)) {
            // Dynamic replacement: "medium" disappears; selection is kept by ID and marked unavailable.
            quality.setOptions(listOf(Option("low", getString(R.string.q_low)), Option("high", getString(R.string.q_high)),
                Option("ultra", getString(R.string.q_ultra))))
        }
        val dynamic = main.tabs.first { it.id == "display" }.sections.first()
        var extra = 0
        harness.button("sim.add", getString(R.string.sim_add)) {
            extra++
            dynamic.toggle("dyn.$extra", getString(R.string.sim_dynamic, extra), binding = BindingKind.LOCAL)
        }
        harness.button("sim.remove", getString(R.string.sim_remove)) {
            if (extra > 0) { sdk.find("dyn.$extra")?.destroy(); extra-- }
        }
        // Apply the persisted harness settings on start.
        engine.latencyMs = (sdk.state.binding("sim.latency")?.confirmedValue as? Double ?: 350.0).toLong()
        engine.rejectAll = sdk.state.binding("sim.reject")?.confirmedValue == true
        engine.dropResponses = sdk.state.binding("sim.drop")?.confirmedValue == true

        main.miniWindow { add(enabled); add(amount); add(quality); add(accent) }
    }
}
