package dev.overlaykit.panel

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One control described by the profile. */
data class Feature(
    val id: String,
    val label: String,
    val type: String,
    val symbol: String,
    val rva: Long?,
    val format: String,
    val value: Int,
    val min: Int,
    val max: Int,
    val size: Int,
    val text: String,
    val mode: String,
) {
    @Volatile
    var address: Long = 0L
}

private fun parseRva(raw: String): Long? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    return runCatching {
        if (text.startsWith("0x", ignoreCase = true)) text.substring(2).toLong(16)
        else text.toLong()
    }.getOrNull()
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
        // Both forms are accepted: an array, or one object under "feature".
        val array: JSONArray = json.optJSONArray("features")
            ?: json.optJSONObject("feature")?.let { JSONArray().put(it) }
            ?: run {
                error = "profile has no features"
                return false
            }
        val parsed = ArrayList<Feature>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optString("id")
            if (id.isEmpty()) continue
            val type = item.optString("type", "toggle")
            if (type !in TYPES) continue
            val format = item.optString("format", defaultFormat(type))
            val size = item.optInt("size", defaultSize(type, format)).coerceIn(1, 256)
            val mode = item.optString("mode", "return").let { if (it in HOOK_MODES) it else "return" }
            parsed += Feature(
                id = id,
                label = item.optString("label", id),
                type = type,
                symbol = item.optString("symbol"),
                rva = parseRva(item.optString("rva")),
                format = format,
                value = item.optInt("value", 1),
                min = item.optInt("min", Int.MIN_VALUE),
                max = item.optInt("max", Int.MAX_VALUE),
                size = size,
                text = item.optString("text"),
                mode = mode,
            )
        }
        features = parsed
        if (lib.isEmpty()) {
            error = "profile has no target.lib"
            return false
        }
        if (parsed.isEmpty()) {
            error = "profile has no usable features"
            return false
        }
        return true
    }

    private fun defaultFormat(type: String) = when (type) {
        "text" -> "string"
        "toggle", "hook" -> "bool"
        else -> "int"
    }

    private fun defaultSize(type: String, format: String) = when {
        type == "toggle" || type == "hook" || format == "bool" -> 1
        type == "text" -> 32
        format == "double" -> 8
        format == "float" -> 4
        else -> 4
    }

    private val TYPES = setOf("toggle", "number", "text", "button", "hook")
    private val HOOK_MODES = setOf("count", "return", "block")

    private const val SAMPLE = """
{
  "title": "Menu",
  "target": { "lib": "libil2cpp.so" },
  "features": [
    { "id": "god", "label": "God Mode", "type": "toggle", "rva": "0x9A7FA80", "value": 9999 },
    { "id": "speed", "label": "Speed", "type": "number", "format": "float", "rva": "0x9A7FB00", "value": 2 },
    { "id": "nick", "label": "Nickname", "type": "text", "size": 32, "rva": "0x9A7FC00", "text": "briandyy" },
    { "id": "coins", "label": "Give coins", "type": "button", "rva": "0x9A7FD00" },
    { "id": "vip", "label": "VIP", "type": "hook", "mode": "return", "value": 1, "size": 1, "rva": "0x9A7FE00" }
  ]
}
"""
}
