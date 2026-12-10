package dev.overlaykit

import android.content.Context
import android.content.SharedPreferences
import dev.overlaykit.core.Appearance
import dev.overlaykit.core.Density
import dev.overlaykit.core.LocalCodec
import dev.overlaykit.core.LocalValueStore
import dev.overlaykit.core.NormalizedPos
import dev.overlaykit.core.Presentation

/**
 * UI-local persistence: geometry, appearance, presentation memory, Mini contents and
 * opt-in UI-local values. Engine-bound state is never stored here and never auto-applied.
 */
class OverlayPreferences(context: Context, name: String = "overlaykit") {
    private val sp: SharedPreferences = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    data class Geometry(val pos: NormalizedPos, val widthDp: Int, val heightDp: Int)

    val localValues: LocalValueStore = object : LocalValueStore {
        override fun read(key: String): Any? = LocalCodec.decode(sp.getString("v.$key", null))
        override fun write(key: String, value: Any) {
            val enc = LocalCodec.encode(value) ?: return
            sp.edit().putString("v.$key", enc).apply()
        }
        override fun remove(key: String) = sp.edit().remove("v.$key").apply()
    }

    fun geometry(windowId: String, orientation: String): Geometry? {
        val raw = sp.getString("geom.$windowId.$orientation", null) ?: return null
        val p = raw.split(',')
        if (p.size != 4) return null
        val fx = p[0].toFloatOrNull() ?: return null
        val fy = p[1].toFloatOrNull() ?: return null
        val w = p[2].toIntOrNull() ?: return null
        val h = p[3].toIntOrNull() ?: return null
        if (!fx.isFinite() || !fy.isFinite() || w <= 0 || h < 0 || w > 4000 || h > 4000) return null
        return Geometry(NormalizedPos(fx.coerceIn(0f, 1f), fy.coerceIn(0f, 1f)), w, h)
    }

    fun saveGeometry(windowId: String, orientation: String, g: Geometry) {
        sp.edit().putString("geom.$windowId.$orientation", "${g.pos.fx},${g.pos.fy},${g.widthDp},${g.heightDp}").apply()
    }

    var appearance: Appearance
        get() = Appearance(
            schemeId = sp.getString("app.scheme", null) ?: Appearance().schemeId,
            density = runCatching { Density.valueOf(sp.getString("app.density", "REGULAR")!!) }.getOrDefault(Density.REGULAR),
            highContrast = sp.getBoolean("app.hc", false),
        )
        set(v) {
            sp.edit().putString("app.scheme", v.schemeId).putString("app.density", v.density.name)
                .putBoolean("app.hc", v.highContrast).apply()
        }

    val hasAppearance: Boolean get() = sp.contains("app.scheme")

    fun presentationMemory(): Pair<Presentation?, Presentation?> {
        fun read(k: String) = sp.getString(k, null)?.let { runCatching { Presentation.valueOf(it) }.getOrNull() }
        return read("pres.expanded") to read("pres.visible")
    }

    fun savePresentationMemory(lastExpanded: Presentation, lastVisible: Presentation) {
        sp.edit().putString("pres.expanded", lastExpanded.name).putString("pres.visible", lastVisible.name).apply()
    }

    /** Null = user never customized Mini; use developer defaults. */
    var miniIds: List<String>?
        get() = sp.getString("mini.ids", null)?.let { if (it.isEmpty()) emptyList() else it.split('\u001F') }
        set(v) {
            if (v == null) sp.edit().remove("mini.ids").apply()
            else sp.edit().putString("mini.ids", v.joinToString("\u001F")).apply()
        }

    var bubbleSizeDp: Int
        get() = sp.getInt("bubble.size", 48).let { if (it in setOf(40, 48, 56, 64)) it else 48 }
        set(v) = sp.edit().putInt("bubble.size", v).apply()

    /** Safe recovery: forget positions, sizes and appearance (never touches feature values). */
    fun resetLayoutAndAppearance() {
        val e = sp.edit()
        sp.all.keys.filter { it.startsWith("geom.") || it.startsWith("app.") || it.startsWith("bubble.") }.forEach { e.remove(it) }
        e.apply()
    }

    companion object {
        /** Callable from the launcher Activity even when the overlay service is not running. */
        fun resetLayoutAndAppearance(context: Context) = OverlayPreferences(context).resetLayoutAndAppearance()
    }
}
