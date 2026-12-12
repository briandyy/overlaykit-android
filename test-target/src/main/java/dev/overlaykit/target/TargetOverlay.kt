package dev.overlaykit.target

import dev.overlaykit.OverlayHostService
import dev.overlaykit.OverlaySdk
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

class TargetOverlay : OverlayHostService() {
    override val launcherActivity = MainActivity::class.java

    override fun createAdapter(): EngineAdapter = HealthAdapter()

    override fun onBuildOverlay(sdk: OverlaySdk) {
        val panel = sdk.window(id = "target", title = "Health controls") {}
        val section = panel.tab("health", "Health").section("fixture", "Test target")
        section.toggle("god", "God Mode", default = false)
        section.numberInput("health", "Set health", min = 0, max = 100, default = 100, step = 1)
    }
}

internal class HealthAdapter : EngineAdapter {
    override val displayName = "Owned health fixture"
    override val isSimulated = true
    private var listener: EngineListener? = null

    override fun connect(listener: EngineListener) {
        this.listener = listener
        listener.onConnectionChanged(TargetFixture.health() >= 0)
        requestSnapshot()
    }

    override fun disconnect() {
        listener = null
    }

    override fun capabilities(): Map<String, Capability> {
        val capability = if (TargetFixture.health() >= 0) Capability(Availability.AVAILABLE)
            else Capability(Availability.UNAVAILABLE, "Health fixture unavailable")
        return mapOf("god" to capability, "health" to capability)
    }

    override fun requestSnapshot() {
        val current = TargetFixture.health()
        if (current >= 0) listener?.onSnapshot(mapOf("god" to godEnabled(), "health" to current.toDouble()))
    }

    override fun submit(request: ChangeRequest) {
        val current = TargetFixture.health()
        val status = if (current < 0) NativeEngine.UNAVAILABLE else when (request.featureId) {
            "god" -> setGodMode(request.value as? Boolean, current)
            "health" -> setHealth(request.value as? Number, current)
            else -> NativeEngine.INVALID_INPUT
        }
        val next = TargetFixture.health()
        val confirmed = if (next < 0) null else when (request.featureId) {
            "god" -> godEnabled()
            "health" -> next.toDouble()
            else -> null
        }
        listener?.onResponse(ChangeResponse(
            requestId = request.requestId,
            featureId = request.featureId,
            outcome = if (status == NativeEngine.OK) OpOutcome.COMPLETED else OpOutcome.FAILED,
            confirmedValue = confirmed,
            error = if (status == NativeEngine.OK) null else NativeEngine.nativeStatusName(status),
        ))
        if (status == NativeEngine.OK && request.featureId == "god" && next >= 0) {
            listener?.onExternalChange("health", next.toDouble(), null)
        }
    }

    private fun setGodMode(enabled: Boolean?, current: Int): Int = when (enabled) {
        true -> NativeEngine.nativePatchApply(GOD, TargetFixture.healthOffset(), bytes(current), bytes(100))
        false -> NativeEngine.nativePatchRevert(GOD)
        null -> NativeEngine.INVALID_INPUT
    }

    private fun setHealth(value: Number?, current: Int): Int {
        val number = value?.toDouble() ?: return NativeEngine.INVALID_INPUT
        if (number !in 0.0..100.0 || number != number.toInt().toDouble()) return NativeEngine.INVALID_INPUT
        val next = number.toInt()
        val status = NativeEngine.nativePatchApply("health.set", TargetFixture.healthOffset(), bytes(current), bytes(next))
        if (status != NativeEngine.OK) return status

        // Main-thread fixture transaction. Validate the change via a reversible patch, then
        // store the new baseline so the next tick can write to an unpatched slot.
        val reverted = NativeEngine.nativePatchRevert("health.set")
        if (reverted != NativeEngine.OK) return reverted
        return if (TargetFixture.setHealth(next)) NativeEngine.OK else NativeEngine.WRITE_FAILED
    }

    companion object {
        private const val GOD = "health.god"

        fun godEnabled() = NativeEngine.nativePatchState(GOD) == NativeEngine.OK

        private fun bytes(value: Int): ByteArray =
            ByteBuffer.allocate(Int.SIZE_BYTES).order(ByteOrder.nativeOrder()).putInt(value).array()
    }
}
