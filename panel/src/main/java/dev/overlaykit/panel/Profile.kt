package dev.overlaykit.panel

import android.content.Context
import org.json.JSONObject
import java.io.File

/** One control described by the profile. */
data class Feature(
    val id: String,
    val label: String,
    val type: String,
    val symbol: String,
    val value: Int,
    val min: Int,
    val max: Int,
    val size: Int,
) {
    @Volatile
    var address: Long = 0L
}

/**
 * Reads the target description. Nothing here is game specific: the profile decides
 * everything, so the same dex works everywhere.
 */
object Profile {
    var lib: String = ""
        private set
    var title: String = "Menu"
        private set
    var features: List<Feature> = emptyList()
        private set
    var source: String = "none"
        private set
    var error: String? = null
        private set

    fun file(context: Context): File = File(context.getExternalFilesDir(null), "profile.json")

    fun load(context: Context): Boolean {
        features = emptyList()
        error = null
        val file = file(context)
        if (!file.exists()) {
            file.parentFile?.mkdirs()
            runCatching { file.writeText(SAMPLE) }
        }
        source = file.absolutePath
        if (!file.exists()) {
            error = "profile.json missing"
            return false
        }
        val json = runCatching { JSONObject(file.readText()) }.getOrElse {
            error = "profile.json is not valid JSON"
            return false
        }
        lib = json.optJSONObject("target")?.optString("lib").orEmpty()
        title = json.optString("title", "Menu")
        val array = json.optJSONArray("features") ?: run {
            error = "profile has no features array"
            return false
        }
        val parsed = ArrayList<Feature>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optString("id")
            if (id.isEmpty()) continue
            val type = item.optString("type", "toggle")
            if (type != "toggle" && type != "number") continue
            parsed += Feature(
                id = id,
                label = item.optString("label", id),
                type = type,
                symbol = item.optString("symbol"),
                value = item.optInt("value", 1),
                min = item.optInt("min", 0),
                max = item.optInt("max", 999999),
                size = item.optInt("size", 4).coerceIn(1, 8),
            )
        }
        features = parsed
        if (lib.isEmpty()) {
            error = "profile has no target.lib"
            return false
        }
        return true
    }

    private const val SAMPLE = """
{
  "title": "Menu",
  "target": { "lib": "libil2cpp.so" },
  "features": [
    { "id": "god", "label": "God Mode", "type": "toggle", "symbol": "Player_Health", "value": 9999 },
    { "id": "hp", "label": "Set HP", "type": "number", "symbol": "Player_Health", "min": 0, "max": 99999, "value": 100 }
  ]
}
"""
}
