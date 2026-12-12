package dev.overlaykit.target

import android.content.Context
import dev.overlaykit.engine.NativeEngine
import org.json.JSONObject
import java.io.File

/** Reads the target description from external storage so it can change without a rebuild. */
object TargetProfile {
    var libName: String = "libtarget.so"
        private set
    var symbolName: String = "ok_health"
        private set
    var value: Int = 100
        private set
    var address: Long = 0L
        private set
    var source: String = "default"
        private set

    fun file(context: Context): File =
        File(context.getExternalFilesDir(null), "profile.json")

    fun load(context: Context) {
        // The target library must be in memory before its symbols can be resolved.
        TargetFixture.health()

        val file = file(context)
        if (!file.exists()) {
            file.parentFile?.mkdirs()
            runCatching { file.writeText(sample()) }
            source = "sample"
        } else {
            source = "file"
        }
        runCatching {
            val json = JSONObject(file.readText())
            val target = json.optJSONObject("target")
            libName = target?.optString("lib", libName) ?: libName
            symbolName = target?.optString("symbol", symbolName) ?: symbolName
            value = json.optJSONObject("feature")?.optInt("value", value) ?: value
        }
        address = NativeEngine.resolveSymbol(libName, symbolName)
    }

    private fun sample(): String = """
        {
          "target": { "lib": "libtarget.so", "symbol": "ok_health" },
          "feature": { "id": "god", "value": 100 }
        }
    """.trimIndent()
}
