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
        if (current >= 0) listener?.onSnapshot(mapOf("god" to TargetFixture.godEnabled(), "health" to current.toDouble()))
    }

    override fun submit(request: ChangeRequest) {
        val current = TargetFixture.health()
        val status = if (current < 0) TargetFixture.UNAVAILABLE else when (request.featureId) {
            "god" -> setGodMode(request.value as? Boolean, current)
            "health" -> setHealth(request.value as? Number, current)
            else -> TargetFixture.INVALID_INPUT
        }
        val next = TargetFixture.health()
        val confirmed = if (next < 0) null else when (request.featureId) {
            "god" -> TargetFixture.godEnabled()
            "health" -> next.toDouble()
            else -> null
        }
        listener?.onResponse(ChangeResponse(
            requestId = request.requestId,
            featureId = request.featureId,
            outcome = if (status == TargetFixture.OK) OpOutcome.COMPLETED else OpOutcome.FAILED,
            confirmedValue = confirmed,
            error = if (status == TargetFixture.OK) null else TargetFixture.statusName(status),
        ))
        if (status == TargetFixture.OK && request.featureId == "god" && next >= 0) {
            listener?.onExternalChange("health", next.toDouble(), null)
        }
    }

    private fun setGodMode(enabled: Boolean?, current: Int): Int =
        if (enabled == null) TargetFixture.INVALID_INPUT else TargetFixture.setGodMode(enabled, current)

    private fun setHealth(value: Number?, current: Int): Int {
        val number = value?.toDouble() ?: return TargetFixture.INVALID_INPUT
        if (number !in 0.0..100.0 || number != number.toInt().toDouble()) return TargetFixture.INVALID_INPUT
        return TargetFixture.setHealth(current, number.toInt())
    }
}
