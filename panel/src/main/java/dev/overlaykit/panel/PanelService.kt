package dev.overlaykit.panel

import dev.overlaykit.OverlayHostService
import dev.overlaykit.OverlaySdk
import dev.overlaykit.core.EngineAdapter
import dev.overlaykit.engine.NativeEngine

/** Hosts the generated panel. Started by the game through [PanelLauncher]. */
class PanelService : OverlayHostService() {
    private var adapter: GenericAdapter? = null

    override fun createAdapter(): EngineAdapter? {
        val ready = Profile.load(this)
        val lib = Profile.lib
        if (ready && lib.isNotEmpty()) {
            // One base per session: rva features are base + offset, symbol features use dlsym.
            val base = NativeEngine.nativeModuleBase(lib)
            for (feature in Profile.features) {
                feature.address = when {
                    feature.rva != null -> if (base != 0L) base + feature.rva else 0L
                    else -> NativeEngine.resolveSymbol(lib, feature.symbol.ifEmpty { feature.id })
                }
            }
        }
        return GenericAdapter(Profile.features).also { adapter = it }
    }

    override fun onBuildOverlay(sdk: OverlaySdk) {
        val unresolved = Profile.features.count { it.address == 0L }
        val subtitle = when {
            Profile.error != null -> Profile.error!!
            unresolved > 0 -> "$unresolved unresolved"
            else -> "${Profile.features.size} controls"
        }
        val panel = sdk.window(id = "main", title = "${Profile.title} · $subtitle") {}
        val section = panel.tab("all", "Controls").section("features", Profile.title)
        for (feature in Profile.features) {
            when (feature.type) {
                "button" -> section.button(feature.id, feature.label) { adapter?.press(feature) }
                "text" -> section.textInput(
                    feature.id, feature.label,
                    default = feature.text,
                    maxLength = (feature.size - 1).coerceAtLeast(1),
                )
                "toggle", "hook" -> section.toggle(feature.id, feature.label, default = false)
                else -> section.numberInput(
                    feature.id, feature.label,
                    min = feature.min, max = feature.max,
                    default = feature.value, step = 1,
                )
            }
        }
    }
}
