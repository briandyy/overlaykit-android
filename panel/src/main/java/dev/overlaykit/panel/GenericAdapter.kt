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
    private val lastValue = ConcurrentHashMap<String, Int>()

    override fun connect(listener: EngineListener) {
        this.listener = listener
        listener.onConnectionChanged(features.any { it.address != 0L })
        requestSnapshot()
    }

    override fun disconnect() {
        listener = null
    }

    override fun capabilities(): Map<String, Capability> = features.associate { feature ->
        feature.id to if (feature.address != 0L) {
            Capability(Availability.AVAILABLE)
        } else {
            Capability(Availability.UNAVAILABLE, "unresolved: ${feature.symbol.ifEmpty { Profile.lib }}")
        }
    }

    override fun requestSnapshot() {
        val values = HashMap<String, Any>(features.size)
        for (feature in features) {
            values[feature.id] = when (feature.type) {
                "toggle" -> NativeEngine.nativePatchState(feature.id) == NativeEngine.OK
                else -> (lastValue[feature.id] ?: feature.value).toDouble()
            }
        }
        listener?.onSnapshot(values)
    }

    override fun submit(request: ChangeRequest) {
        val feature = features.firstOrNull { it.id == request.featureId }
        val status = when {
            feature == null -> NativeEngine.INVALID_INPUT
            feature.address == 0L -> NativeEngine.UNAVAILABLE
            feature.type == "toggle" ->
                if (request.value == true) apply(feature, feature.value)
                else NativeEngine.nativePatchRevert(feature.id)
            else -> {
                val target = (request.value as? Number)?.toInt()
                if (target == null) NativeEngine.INVALID_INPUT
                else apply(feature, target.coerceIn(feature.min, feature.max))
            }
        }
        if (status == NativeEngine.OK && feature != null && feature.type != "toggle") {
            lastValue[feature.id] = (request.value as? Number)?.toInt() ?: feature.value
        }
        val confirmed = feature?.let {
            when (it.type) {
                "toggle" -> NativeEngine.nativePatchState(it.id) == NativeEngine.OK
                else -> (lastValue[it.id] ?: it.value).toDouble()
            }
        }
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

    private fun apply(feature: Feature, value: Int): Int {
        val expected = read(feature) ?: return NativeEngine.READ_FAILED
        return NativeEngine.nativePatchApply(feature.id, feature.address, expected, bytes(feature, value))
    }

    private fun read(feature: Feature): ByteArray? {
        if (feature.address == 0L) return null
        return NativeEngine.nativeRead(feature.address, feature.size)
    }

    private fun bytes(feature: Feature, value: Int): ByteArray {
        val raw = ByteBuffer.allocate(feature.size).order(ByteOrder.nativeOrder())
        if (feature.size >= 4) raw.putInt(value) else raw.put(value.toByte())
        return raw.array()
    }
}
