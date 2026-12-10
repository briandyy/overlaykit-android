package dev.overlaykit.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualScheduler : Scheduler {
    var now = 0L
    private val queue = ArrayList<Triple<Long, Int, () -> Unit>>()
    private var seq = 0

    override fun post(task: () -> Unit) {
        queue += Triple(now, seq++, task)
    }

    override fun postDelayed(delayMs: Long, task: () -> Unit): Disposable {
        val entry = Triple(now + delayMs, seq++, task)
        queue += entry
        return Disposable { queue.remove(entry) }
    }

    override fun nowMs() = now

    fun runDue() {
        while (true) {
            val next = queue.filter { it.first <= now }.minWithOrNull(compareBy({ it.first }, { it.second })) ?: return
            queue.remove(next)
            next.third()
        }
    }

    fun advance(ms: Long) {
        now += ms
        runDue()
    }
}

class FakeAdapter : EngineAdapter {
    override val displayName = "Test adapter"
    override val isSimulated = true
    var listener: EngineListener? = null
    val submitted = ArrayList<ChangeRequest>()
    var snapshots = 0
    var caps: Map<String, Capability> = mapOf(
        "enabled" to Capability(Availability.AVAILABLE),
        "amount" to Capability(Availability.AVAILABLE),
        "locked" to Capability(Availability.UNAVAILABLE, "Locked by host"),
    )

    override fun connect(listener: EngineListener) { this.listener = listener }
    override fun disconnect() { listener = null }
    override fun capabilities() = caps
    override fun submit(request: ChangeRequest) { submitted += request }
    override fun requestSnapshot() { snapshots++ }
}

class MemoryLocalStore : LocalValueStore {
    val map = HashMap<String, Any>()
    override fun read(key: String) = map[key]
    override fun write(key: String, value: Any) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
}

class StateStoreTest {
    private val sched = ManualScheduler()
    private val adapter = FakeAdapter()
    private val local = MemoryLocalStore()
    private val store = StateStore(sched, adapter, local, requestTimeoutMs = 1000)

    private fun connect(values: Map<String, Any?> = mapOf("enabled" to false, "amount" to 50.0)) {
        store.start()
        adapter.listener!!.onConnectionChanged(true)
        sched.runDue()
        adapter.listener!!.onSnapshot(values)
        sched.runDue()
    }

    @Test
    fun engineValueIsUnknownUntilSnapshot() {
        val b = store.bind("enabled", Codecs.BOOLEAN, BindingKind.ENGINE, false)
        assertNull(b.snapshot().confirmed)
        assertTrue(b.snapshot().isUnknown)
        connect()
        assertEquals(false, b.snapshot().confirmed)
        assertFalse(b.snapshot().isUnknown)
    }

    @Test
    fun requestedIsNotConfirmed() {
        val b = store.bind("enabled", Codecs.BOOLEAN, BindingKind.ENGINE, false)
        connect()
        b.commit(true)
        val s = b.snapshot()
        assertEquals(OpOutcome.PENDING, s.outcome)
        assertEquals(true, s.requested)
        assertEquals(false, s.confirmed)
        assertEquals(true, s.display)
    }

    @Test
    fun successConfirms() {
        val b = store.bind("enabled", Codecs.BOOLEAN, BindingKind.ENGINE, false)
        connect()
        b.commit(true)
        val req = adapter.submitted.single()
        adapter.listener!!.onResponse(ChangeResponse(req.requestId, "enabled", OpOutcome.COMPLETED, true, 5))
        sched.runDue()
        val s = b.snapshot()
        assertEquals(true, s.confirmed)
        assertEquals(OpOutcome.COMPLETED, s.outcome)
        assertEquals(Trust.VERIFIED, s.trust)
        assertNull(s.requested)
        assertEquals(5L, s.revision)
    }

    @Test
    fun failurePreservesLastConfirmed() {
        val b = store.bind("enabled", Codecs.BOOLEAN, BindingKind.ENGINE, false)
        connect()
        b.commit(true)
        val req = adapter.submitted.single()
        adapter.listener!!.onResponse(ChangeResponse(req.requestId, "enabled", OpOutcome.FAILED, error = "Denied", retryable = true))
        sched.runDue()
        val s = b.snapshot()
        assertEquals(false, s.confirmed)
        assertEquals(OpOutcome.FAILED, s.outcome)
        assertEquals("Denied", s.error)
        assertEquals(false, s.display)
        b.retry()
        assertEquals(2, adapter.submitted.size)
    }

    @Test
    fun timeoutIsUnresolvedThenResyncDecides() {
        val b = store.bind("enabled", Codecs.BOOLEAN, BindingKind.ENGINE, false)
        connect()
        val snapsBefore = adapter.snapshots
        b.commit(true)
        sched.advance(1000)
        assertEquals(OpOutcome.UNRESOLVED, b.snapshot().outcome)
        assertTrue(adapter.snapshots > snapsBefore)
        // Retrying while unresolved must not blindly resubmit.
        b.retry()
        assertEquals(1, adapter.submitted.size)
        adapter.listener!!.onSnapshot(mapOf("enabled" to true))
        sched.runDue()
        assertEquals(OpOutcome.COMPLETED, b.snapshot().outcome)
        assertEquals(true, b.snapshot().confirmed)
    }

    @Test
    fun timeoutResyncShowingOldValueIsFailure() {
        val b = store.bind("enabled", Codecs.BOOLEAN, BindingKind.ENGINE, false)
        connect()
        b.commit(true)
        sched.advance(1000)
        adapter.listener!!.onSnapshot(mapOf("enabled" to false))
        sched.runDue()
        assertEquals(OpOutcome.FAILED, b.snapshot().outcome)
        assertEquals(false, b.snapshot().confirmed)
    }

    @Test
    fun supersededAndDuplicateResponsesDoNotOverrideOutcome() {
        val b = store.bind("amount", Codecs.NUMBER, BindingKind.ENGINE, 0.0)
        connect()
        b.commit(10.0)
        b.commit(20.0)
        val (first, second) = adapter.submitted
        // Late response for the superseded request, older revision: ignored entirely.
        adapter.listener!!.onResponse(ChangeResponse(first.requestId, "amount", OpOutcome.COMPLETED, 10.0, 0))
        sched.runDue()
        assertEquals(OpOutcome.PENDING, b.snapshot().outcome)
        assertEquals(20.0, b.snapshot().requested!!, 0.0)
        adapter.listener!!.onResponse(ChangeResponse(second.requestId, "amount", OpOutcome.COMPLETED, 20.0, 7))
        adapter.listener!!.onResponse(ChangeResponse(second.requestId, "amount", OpOutcome.FAILED, error = "dup"))
        sched.runDue()
        assertEquals(OpOutcome.COMPLETED, b.snapshot().outcome)
        assertEquals(20.0, b.snapshot().confirmed!!, 0.0)
    }

    @Test
    fun mismatchAndUnverifiedAreReported() {
        val b = store.bind("amount", Codecs.NUMBER, BindingKind.ENGINE, 0.0)
        connect()
        b.commit(33.0)
        adapter.listener!!.onResponse(ChangeResponse(adapter.submitted[0].requestId, "amount", OpOutcome.COMPLETED, 30.0, 3))
        sched.runDue()
        assertEquals(Trust.MISMATCH, b.snapshot().trust)
        assertEquals(30.0, b.snapshot().confirmed!!, 0.0)
        b.commit(40.0)
        adapter.listener!!.onResponse(ChangeResponse(adapter.submitted[1].requestId, "amount", OpOutcome.COMPLETED))
        sched.runDue()
        assertEquals(Trust.UNVERIFIED, b.snapshot().trust)
    }

    @Test
    fun disconnectMarksStaleAndPendingUnresolved() {
        val b = store.bind("enabled", Codecs.BOOLEAN, BindingKind.ENGINE, false)
        connect()
        b.commit(true)
        adapter.listener!!.onConnectionChanged(false)
        sched.runDue()
        val s = b.snapshot()
        assertTrue(s.stale)
        assertTrue(s.isUnknown)
        assertEquals(OpOutcome.UNRESOLVED, s.outcome)
        assertEquals(false, s.confirmed)
        // Commit while disconnected fails honestly, no request sent.
        val before = adapter.submitted.size
        b.commit(true)
        assertEquals(before, adapter.submitted.size)
        assertEquals("Engine not connected", b.snapshot().error)
    }

    @Test
    fun unavailableFeatureIsBlocked() {
        val b = store.bind("locked", Codecs.BOOLEAN, BindingKind.ENGINE, false)
        connect(mapOf("locked" to false))
        assertEquals(Availability.UNAVAILABLE, b.snapshot().availability)
        b.commit(true)
        assertTrue(adapter.submitted.isEmpty())
        assertEquals("Locked by host", b.snapshot().error)
    }

    @Test
    fun featureMissingFromEngineIsUnsupported() {
        connect()
        val b = store.bind("ghost", Codecs.BOOLEAN, BindingKind.ENGINE, false)
        assertEquals(Availability.UNSUPPORTED, b.snapshot().availability)
    }

    @Test
    fun localBindingCommitsAndPersists() {
        val b = store.bind("ui.compact", Codecs.BOOLEAN, BindingKind.LOCAL, false)
        b.commit(true)
        assertEquals(true, b.snapshot().confirmed)
        assertEquals(true, local.map["ui.compact"])
        val store2 = StateStore(sched, null, local)
        assertEquals(true, store2.bind("ui.compact", Codecs.BOOLEAN, BindingKind.LOCAL, false).snapshot().confirmed)
    }

    @Test
    fun validatorRejectsWithoutSubmitting() {
        val b = store.bind("amount", Codecs.NUMBER, BindingKind.ENGINE, 0.0)
        val spec = NumericSpec(0.0, 100.0, 1.0)
        b.validator = { spec.validate(it) }
        connect()
        b.commit(500.0)
        assertTrue(adapter.submitted.isEmpty())
        assertTrue(b.snapshot().error!!.startsWith("Must be between"))
    }

    @Test
    fun reentrantListenerDoesNotLoopAndDisposeStopsCallbacks() {
        val b = store.bind("amount", Codecs.NUMBER, BindingKind.LOCAL, 0.0)
        var calls = 0
        val d = b.observe { s, _ ->
            calls++
            if (s.draft == 1.0) b.setDraft(2.0, ChangeSource.PROGRAM)
        }
        b.setDraft(1.0)
        assertEquals(2.0, b.snapshot().draft!!, 0.0)
        assertTrue(calls in 2..3)
        d.dispose()
        val before = calls
        b.setDraft(5.0)
        assertEquals(before, calls)
    }

    @Test
    fun externalChangeWithOlderRevisionIgnored() {
        val b = store.bind("amount", Codecs.NUMBER, BindingKind.ENGINE, 0.0)
        connect()
        adapter.listener!!.onExternalChange("amount", 70.0, 10)
        sched.runDue()
        adapter.listener!!.onExternalChange("amount", 60.0, 4)
        sched.runDue()
        assertEquals(70.0, b.snapshot().confirmed!!, 0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rebindingWithDifferentTypeFails() {
        store.bind("x", Codecs.BOOLEAN, BindingKind.ENGINE, false)
        store.bind("x", Codecs.NUMBER, BindingKind.ENGINE, 0.0)
    }
}
