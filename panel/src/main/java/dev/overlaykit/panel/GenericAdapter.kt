package dev.overlaykit.panel

import dev.overlaykit.core.Availability
import dev.overlaykit.core.Capability
import dev.overlaykit.core.ChangeRequest
import dev.overlaykit.core.ChangeResponse
import dev.overlaykit.core.EngineAdapter
import dev.overlaykit.core.EngineListener
import dev.overlaykit.core.OpOutcome
import dev.overlaykit.engine.NativeEngine
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

/** Drives every feature from the profile. Knows nothing about any particular game. */
internal class GenericAdapter(private val features: List<Feature>) : EngineAdapter {
    override val displayName = "Profile"
    override val isSimulated = false
    private var listener: EngineListener? = null
    private val lastValue = ConcurrentHashMap<String, Any>()

    override fun connect(listener: EngineListener) {
        this.listener = listener
        listener.onConnectionChanged(features.any { it.address != 0L })
        requestSnapshot()
    }

    override fun disconnect() {
        listener = null
    }

    override fun capabilities(): Map<String, Capability> = features.associate { feature ->
        feature.id to when {
            feature.type == "hook" && !NativeEngine.nativeHookAvailable() ->
                Capability(Availability.UNAVAILABLE, "hook backend unavailable")
            feature.address != 0L -> Capability(Availability.AVAILABLE)
            else -> {
                val hint = feature.rva?.let { "0x" + it.toString(16) } ?: feature.symbol.ifEmpty { Profile.lib }
                Capability(Availability.UNAVAILABLE, "unresolved: $hint")
            }
        }
    }

    override fun requestSnapshot() {
        val values = HashMap<String, Any>(features.size)
        for (feature in features) {
            when (feature.type) {
                "button" -> Unit
                "toggle" -> values[feature.id] = NativeEngine.nativePatchState(feature.id) == NativeEngine.OK
                "hook" -> values[feature.id] = NativeEngine.nativeHookCount(feature.id) >= 0
                "text" -> values[feature.id] = lastValue[feature.id] as? String ?: feature.text
                else -> values[feature.id] = ((lastValue[feature.id] as? Number) ?: feature.value).toDouble()
            }
        }
        listener?.onSnapshot(values)
    }

    override fun submit(request: ChangeRequest) {
        val feature = features.firstOrNull { it.id == request.featureId }
        val status = when {
            feature == null -> NativeEngine.INVALID_INPUT
            feature.address == 0L -> NativeEngine.UNAVAILABLE
            feature.type == "button" -> NativeEngine.nativeCall(feature.address)
            feature.type == "toggle" ->
                if (request.value == true) apply(feature, feature.value)
                else NativeEngine.nativePatchRevert(feature.id)
            feature.type == "hook" ->
                if (request.value == true) installHook(feature)
                else NativeEngine.nativeHookRemove(feature.id)
            feature.type == "text" -> apply(feature, request.value?.toString() ?: "")
            else -> {
                val target = (request.value as? Number) ?: return respond(request, NativeEngine.INVALID_INPUT, null)
                apply(feature, target)
            }
        }
        if (status == NativeEngine.OK && feature != null) {
            val stored: Any? = when (feature.type) {
                "toggle", "hook" -> true
                "text" -> request.value?.toString()
                "number" -> (request.value as? Number)
                else -> null
            }
            if (stored != null) lastValue[feature.id] = stored
        }
        val confirmed: Any? = feature?.let {
            when (it.type) {
                "toggle" -> NativeEngine.nativePatchState(it.id) == NativeEngine.OK
                "hook" -> NativeEngine.nativeHookCount(it.id) >= 0
                "text" -> lastValue[it.id] as? String ?: it.text
                "number" -> ((lastValue[it.id] as? Number) ?: it.value).toDouble()
                else -> null
            }
        }
        respond(request, status, confirmed)
    }

    /** Fired by a button control. */
    fun press(feature: Feature) {
        if (feature.address == 0L) return
        NativeEngine.nativeCall(feature.address)
    }

    private fun respond(request: ChangeRequest, status: Int, confirmed: Any?) {
        listener?.onResponse(
            ChangeResponse(
                requestId = request.requestId,
                featureId = request.featureId,
                outcome = if (status == NativeEngine.OK) OpOutcome.COMPLETED else OpOutcome.FAILED,
                confirmedValue = confirmed,
                error = if (status == NativeEngine.OK) null else NativeEngine.nativeStatusName(status),
            )
        )
    }

    /** Installs a hook. The engine takes module+rva, so a symbol feature is converted back. */
    private fun installHook(feature: Feature): Int {
        if (feature.address == 0L) return NativeEngine.UNAVAILABLE
        val rva = feature.rva ?: (feature.address - NativeEngine.nativeModuleBase(Profile.lib))
        if (rva <= 0L) return NativeEngine.UNAVAILABLE
        return NativeEngine.nativeHookInstall(
            feature.id, Profile.lib, rva, feature.mode, feature.value.toLong(), feature.size,
        )
    }

    private fun apply(feature: Feature, value: Any): Int {
        val expected = read(feature) ?: return NativeEngine.READ_FAILED
        val replacement = bytes(feature, value) ?: return NativeEngine.INVALID_INPUT
        return NativeEngine.nativePatchApply(feature.id, feature.address, expected, replacement)
    }

    private fun read(feature: Feature): ByteArray? {
        if (feature.address == 0L) return null
        return NativeEngine.nativeRead(feature.address, feature.size)
    }

    private fun bytes(feature: Feature, value: Any): ByteArray? {
        val order = ByteOrder.LITTLE_ENDIAN
        return when (feature.format) {
            "string" -> {
                val raw = value.toString().toByteArray(Charsets.UTF_8)
                val buffer = ByteArray(feature.size)
                raw.copyInto(buffer, 0, 0, minOf(raw.size, feature.size - 1))
                buffer
            }
            "bool" -> byteArrayOf(if (value == true || value == 1) 1 else 0)
            "double" -> ByteBuffer.allocate(8).order(order).putDouble((value as? Number)?.toDouble() ?: 0.0).array()
            "float" -> ByteBuffer.allocate(4).order(order).putFloat((value as? Number)?.toFloat() ?: 0f).array()
            else -> {
                val number = (value as? Number)?.toLong() ?: 0L
                val buffer = ByteBuffer.allocate(feature.size).order(order)
                when (feature.size) {
                    1 -> buffer.put(number.toByte())
                    2 -> buffer.putShort(number.toShort())
                    4 -> buffer.putInt(number.toInt())
                    8 -> buffer.putLong(number)
                    else -> buffer.put(number.toByte())
                }
                buffer.array()
            }
        }
    }
}
