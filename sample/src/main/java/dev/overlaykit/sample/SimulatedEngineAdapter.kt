package dev.overlaykit.sample

import android.os.Handler
import android.os.Looper
import dev.overlaykit.core.Availability
import dev.overlaykit.core.Capability
import dev.overlaykit.core.ChangeRequest
import dev.overlaykit.core.ChangeResponse
import dev.overlaykit.core.DiagnosticsLog
import dev.overlaykit.core.EngineAdapter
import dev.overlaykit.core.EngineListener
import dev.overlaykit.core.OpOutcome
import kotlin.random.Random

/**
 * TEST FIXTURE — not a real integration. Simulates an engine that confirms changes after a
 * delay, and can be told to reject, time out, duplicate responses, push external changes and
 * disconnect. The UI labels it "Simulated" everywhere.
 */
class SimulatedEngineAdapter : EngineAdapter {
    override val displayName = "Simulated adapter"
    override val isSimulated = true

    private val handler = Handler(Looper.getMainLooper())
    private var listener: EngineListener? = null
    private val values = HashMap<String, Any?>()
    private val revisions = HashMap<String, Long>()
    private var revision = 0L
    private val random = Random(42)

    // Harness controls
    var latencyMs = 350L
    var rejectAll = false
    var dropResponses = false
    var duplicateResponses = false
    var connected = false
        private set

    private val caps = HashMap<String, Capability>()

    fun declare(id: String, initial: Any?, capability: Capability = Capability(Availability.AVAILABLE)) {
        values[id] = initial
        caps[id] = capability
    }

    override fun connect(listener: EngineListener) {
        this.listener = listener
        handler.postDelayed({ setConnected(true) }, 200)
    }

    override fun disconnect() {
        handler.removeCallbacksAndMessages(null)
        connected = false
        listener = null
    }

    fun setConnected(value: Boolean) {
        if (connected == value) return
        connected = value
        listener?.onConnectionChanged(value)
        listener?.onLog(DiagnosticsLog.Level.INFO, if (value) "simulated engine connected" else "simulated engine disconnected")
    }

    override fun capabilities(): Map<String, Capability> = HashMap(caps)

    override fun requestSnapshot() {
        if (!connected) return
        handler.postDelayed({
            if (connected) listener?.onSnapshot(HashMap(values), HashMap(revisions))
        }, latencyMs / 2)
    }

    override fun submit(request: ChangeRequest) {
        val l = listener ?: return
        if (!connected) return
        if (dropResponses) {
            // Simulate an engine that applied the change but never answered (timeout path).
            handler.postDelayed({ apply(request) }, latencyMs)
            return
        }
        val reject = rejectAll
        val jitter = random.nextLong(0, 150)
        handler.postDelayed({
            if (!connected) return@postDelayed
            val response = if (reject) {
                ChangeResponse(request.requestId, request.featureId, OpOutcome.FAILED,
                    confirmedValue = values[request.featureId], revision = revisions[request.featureId],
                    error = "Rejected by simulated engine", retryable = true)
            } else {
                val rev = apply(request)
                ChangeResponse(request.requestId, request.featureId, OpOutcome.COMPLETED, values[request.featureId], rev)
            }
            l.onResponse(response)
            if (duplicateResponses) l.onResponse(response)
        }, latencyMs + jitter)
    }

    private fun apply(request: ChangeRequest): Long {
        values[request.featureId] = request.value
        val rev = ++revision
        revisions[request.featureId] = rev
        return rev
    }

    /** Pushes a change that did not come from this UI (e.g. another client). */
    fun simulateExternalChange(featureId: String, value: Any) {
        if (!connected) return
        values[featureId] = value
        val rev = ++revision
        revisions[featureId] = rev
        listener?.onExternalChange(featureId, value, rev)
    }
}
