package dev.overlaykit.core

// ---------------------------------------------------------------------------------------------
// Value types and codecs
// ---------------------------------------------------------------------------------------------

enum class ValueType(val schemaName: String) {
    BOOLEAN("boolean"),
    NUMBER("number"),
    OPTION_ID("optionId"),
    OPTION_IDS("optionIds"),
    TEXT("text"),
    COLOR("color");

    companion object {
        fun fromSchema(name: String): ValueType? = entries.firstOrNull { it.schemaName == name }
    }
}

/** Converts between typed Kotlin values and the loosely-typed values an adapter exchanges. */
interface ValueCodec<T : Any> {
    val type: ValueType
    fun decode(raw: Any?): T?
    fun encode(value: T): Any
}

object Codecs {
    val BOOLEAN = object : ValueCodec<Boolean> {
        override val type = ValueType.BOOLEAN
        override fun decode(raw: Any?) = raw as? Boolean
        override fun encode(value: Boolean): Any = value
    }
    val NUMBER = object : ValueCodec<Double> {
        override val type = ValueType.NUMBER
        override fun decode(raw: Any?) = (raw as? Number)?.toDouble()?.takeIf { it.isFinite() }
        override fun encode(value: Double): Any = value
    }
    val OPTION_ID = object : ValueCodec<String> {
        override val type = ValueType.OPTION_ID
        override fun decode(raw: Any?) = raw as? String
        override fun encode(value: String): Any = value
    }
    val OPTION_IDS = object : ValueCodec<Set<String>> {
        override val type = ValueType.OPTION_IDS
        override fun decode(raw: Any?): Set<String>? = when (raw) {
            is Set<*> -> raw.filterIsInstance<String>().toCollection(LinkedHashSet())
            is List<*> -> raw.filterIsInstance<String>().toCollection(LinkedHashSet())
            else -> null
        }
        override fun encode(value: Set<String>): Any = value.toList()
    }
    val TEXT = object : ValueCodec<String> {
        override val type = ValueType.TEXT
        override fun decode(raw: Any?) = raw as? String
        override fun encode(value: String): Any = value
    }
    /** Colors are ARGB ints internally. Strings are accepted as #RRGGBB / #RRGGBBAA. */
    val COLOR = object : ValueCodec<Int> {
        override val type = ValueType.COLOR
        override fun decode(raw: Any?): Int? = when (raw) {
            is Int -> raw
            is Long -> raw.toInt()
            is Double -> if (raw.isFinite() && raw == Math.floor(raw)) raw.toLong().toInt() else null
            is String -> ColorMath.parseHex(raw)
            else -> null
        }
        override fun encode(value: Int): Any = ColorMath.toHex(value, includeAlpha = true)
    }
}

/** Typed, prefix-tagged encoding for UI-local persisted values (used by the SharedPreferences store). */
object LocalCodec {
    private const val SEP = '\u001F'

    fun encode(value: Any): String? = when (value) {
        is Boolean -> "b:$value"
        is Double -> if (value.isFinite()) "n:$value" else null
        is Int -> "i:$value"
        is String -> "s:$value"
        is Collection<*> -> "S:" + value.filterIsInstance<String>().joinToString(SEP.toString())
        else -> null
    }

    fun decode(text: String?): Any? {
        if (text == null || text.length < 2 || text[1] != ':') return null
        val body = text.substring(2)
        return when (text[0]) {
            'b' -> body.toBooleanStrictOrNull()
            'n' -> body.toDoubleOrNull()?.takeIf { it.isFinite() }
            'i' -> body.toIntOrNull()
            's' -> body
            'S' -> if (body.isEmpty()) emptyList<String>() else body.split(SEP)
            else -> null
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Engine adapter contract
// ---------------------------------------------------------------------------------------------

enum class BindingKind { LOCAL, ENGINE }
enum class CommitPolicy { IMMEDIATE, ON_RELEASE, EXPLICIT }
enum class OpOutcome { PENDING, FAILED, COMPLETED, UNRESOLVED, ROLLED_BACK }
enum class ChangeSource { USER, PROGRAM, CONFIG, ENGINE }
enum class Availability { AVAILABLE, UNAVAILABLE, UNSUPPORTED }
enum class Trust { VERIFIED, UNVERIFIED, MISMATCH }

data class Capability(val availability: Availability, val reason: String? = null)

data class ChangeRequest(
    val requestId: String,
    val featureId: String,
    val value: Any,
    val expectedRevision: Long?,
    val sessionId: String,
)

data class ChangeResponse(
    val requestId: String,
    val featureId: String,
    /** COMPLETED, FAILED or ROLLED_BACK. */
    val outcome: OpOutcome,
    /** The value the engine reports as actually in effect, or null if it cannot confirm. */
    val confirmedValue: Any? = null,
    val revision: Long? = null,
    val error: String? = null,
    val retryable: Boolean = false,
)

/** Callbacks from an adapter. They may arrive on any thread; the store marshals them. */
interface EngineListener {
    fun onConnectionChanged(connected: Boolean)
    fun onSnapshot(values: Map<String, Any?>, revisions: Map<String, Long> = emptyMap())
    fun onResponse(response: ChangeResponse)
    fun onExternalChange(featureId: String, value: Any?, revision: Long?)
    fun onLog(level: DiagnosticsLog.Level, text: String)
}

/**
 * Typed boundary to an authorized engine. The toolkit never invents capabilities:
 * whatever is not reported here is shown as unsupported.
 */
interface EngineAdapter {
    /** Human-readable name shown in diagnostics, e.g. "Simulated adapter". */
    val displayName: String
    /** True for fixtures; the UI labels them so they are never mistaken for a real integration. */
    val isSimulated: Boolean
    fun connect(listener: EngineListener)
    fun disconnect()
    fun capabilities(): Map<String, Capability>
    fun submit(request: ChangeRequest)
    fun requestSnapshot()
}

/** Storage for UI-local preference values (never used for engine-bound state). */
interface LocalValueStore {
    fun read(key: String): Any?
    fun write(key: String, value: Any)
    fun remove(key: String)
}

// ---------------------------------------------------------------------------------------------
// Binding state
// ---------------------------------------------------------------------------------------------

data class BindingSnapshot<T : Any>(
    /** Last value confirmed by the engine (or committed locally). Null = never known. */
    val confirmed: T?,
    /** True while [confirmed] is only last-known (e.g. disconnected). */
    val stale: Boolean,
    /** Local, uncommitted preview value. */
    val draft: T?,
    /** Value submitted and awaiting an outcome. */
    val requested: T?,
    val outcome: OpOutcome?,
    val error: String?,
    val retryable: Boolean,
    val trust: Trust,
    val availability: Availability,
    val unavailableReason: String?,
    val revision: Long,
) {
    /** What a control should display: draft first, then in-flight request, then confirmed. */
    val display: T? get() = draft ?: requested ?: confirmed
    val isPending: Boolean get() = outcome == OpOutcome.PENDING
    val isUnknown: Boolean get() = confirmed == null || stale
}

class Binding<T : Any> internal constructor(
    val featureId: String,
    val kind: BindingKind,
    val defaultValue: T,
    internal val codec: ValueCodec<T>,
    private val store: StateStore,
    initial: BindingSnapshot<T>,
) {
    val valueType: ValueType get() = codec.type

    @Volatile
    internal var state: BindingSnapshot<T> = initial
        private set

    /** Returns an error message for invalid values, or null if valid. */
    var validator: ((T) -> String?)? = null

    private val listeners = Listeners<(BindingSnapshot<T>, ChangeSource) -> Unit>()
    private var emitting = false
    private var pendingEmit: ChangeSource? = null

    internal var lastRequestId: String? = null
    internal var lastRequestedValue: T? = null
    internal var timeout: Disposable? = null
    internal var awaitingResync = false

    fun snapshot(): BindingSnapshot<T> = state

    /** Confirmed value, or null when unknown. */
    val confirmedValue: T? get() = state.confirmed

    fun observe(listener: (BindingSnapshot<T>, ChangeSource) -> Unit): Disposable = listeners.add(listener)

    /** Local preview only — never sent to the engine. */
    fun setDraft(value: T, source: ChangeSource = ChangeSource.USER) {
        update(state.copy(draft = value, error = validator?.invoke(value)), source)
    }

    fun clearDraft(source: ChangeSource = ChangeSource.USER) {
        if (state.draft != null) update(state.copy(draft = null, error = null), source)
    }

    /** Requests a change. For ENGINE bindings this is a request, not a confirmed value. */
    fun commit(value: T? = state.draft, source: ChangeSource = ChangeSource.USER) {
        if (value == null) return
        store.commit(this, value, source)
    }

    fun resetToDefault(source: ChangeSource = ChangeSource.USER) = commit(defaultValue, source)

    /** Retries only after a definite failure; an unresolved request triggers a resync instead. */
    fun retry() = store.retry(this)

    internal fun update(newState: BindingSnapshot<T>, source: ChangeSource) {
        if (newState == state) return
        state = newState
        emit(source)
    }

    private fun emit(source: ChangeSource) {
        if (emitting) {
            pendingEmit = source
            return
        }
        emitting = true
        try {
            var current: ChangeSource? = source
            var guard = 0
            while (current != null && guard++ < 8) {
                pendingEmit = null
                val snap = state
                val src = current
                listeners.forEach { it(snap, src) }
                current = pendingEmit
            }
        } finally {
            emitting = false
            pendingEmit = null
        }
    }

    internal fun disposeAll() {
        timeout?.dispose()
        listeners.clear()
    }
}

// ---------------------------------------------------------------------------------------------
// StateStore: the single authority shared by Main, Mini, Bubble and editors
// ---------------------------------------------------------------------------------------------

class StateStore(
    private val scheduler: Scheduler,
    val adapter: EngineAdapter?,
    private val localStore: LocalValueStore?,
    var requestTimeoutMs: Long = 4000L,
) {
    private val bindings = LinkedHashMap<String, Binding<*>>()
    private val pending = HashMap<String, Binding<*>>()
    private val connectionListeners = Listeners<(Boolean) -> Unit>()
    private var capabilities: Map<String, Capability> = emptyMap()
    private var seq = 0L
    private var started = false
    val sessionId: String = "s" + scheduler.nowMs().toString(36)
    val log = DiagnosticsLog()

    var connected: Boolean = false
        private set

    val engineName: String get() = adapter?.displayName ?: "No engine"
    val engineIsSimulated: Boolean get() = adapter?.isSimulated == true

    fun observeConnection(listener: (Boolean) -> Unit): Disposable = connectionListeners.add(listener)

    fun binding(featureId: String): Binding<*>? = bindings[featureId]

    fun allBindings(): Collection<Binding<*>> = bindings.values

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> bind(featureId: String, codec: ValueCodec<T>, kind: BindingKind, defaultValue: T): Binding<T> {
        bindings[featureId]?.let { existing ->
            require(existing.valueType == codec.type && existing.kind == kind) {
                "Feature '$featureId' is already bound as ${existing.kind}/${existing.valueType}"
            }
            return existing as Binding<T>
        }
        val initial: BindingSnapshot<T> = when (kind) {
            BindingKind.LOCAL -> {
                val stored = localStore?.read(featureId)?.let { codec.decode(it) }
                snapshotOf<T>(confirmed = stored ?: defaultValue, availability = Availability.AVAILABLE)
            }
            BindingKind.ENGINE -> {
                val cap = capabilityFor(featureId)
                snapshotOf<T>(confirmed = null, availability = cap.availability, reason = cap.reason)
            }
        }
        val b = Binding(featureId, kind, defaultValue, codec, this, initial)
        bindings[featureId] = b
        if (kind == BindingKind.ENGINE && connected) adapter?.requestSnapshot()
        return b
    }

    fun unbind(featureId: String) {
        val b = bindings.remove(featureId) ?: return
        b.lastRequestId?.let { pending.remove(it) }
        b.disposeAll()
    }

    fun start() {
        if (started) return
        started = true
        adapter?.connect(marshallingListener)
    }

    fun stop() {
        if (!started) return
        started = false
        for (b in bindings.values) b.timeout?.dispose()
        pending.clear()
        runCatching { adapter?.disconnect() }
        connected = false
    }

    fun resync() {
        if (connected) adapter?.requestSnapshot()
    }

    // --- commits ---------------------------------------------------------------------------

    internal fun <T : Any> commit(b: Binding<T>, value: T, source: ChangeSource) {
        val s = b.state
        b.validator?.invoke(value)?.let { error ->
            b.update(s.copy(error = error, retryable = false), source)
            return
        }
        if (b.kind == BindingKind.LOCAL) {
            localStore?.write(b.featureId, b.codec.encode(value))
            b.update(
                s.copy(confirmed = value, stale = false, draft = null, requested = null,
                    outcome = OpOutcome.COMPLETED, error = null, retryable = false,
                    trust = Trust.VERIFIED, revision = s.revision + 1),
                source,
            )
            return
        }
        if (s.availability != Availability.AVAILABLE) {
            b.update(s.copy(draft = null, error = s.unavailableReason ?: "Unavailable", retryable = false), source)
            return
        }
        val engine = adapter
        b.lastRequestedValue = value
        if (engine == null || !connected) {
            b.update(
                s.copy(draft = null, requested = null, outcome = OpOutcome.FAILED,
                    error = "Engine not connected", retryable = true),
                source,
            )
            return
        }
        // A newer request supersedes the older one; its late response may still update confirmed state.
        b.lastRequestId?.let { pending.remove(it) }
        b.timeout?.dispose()
        b.awaitingResync = false
        val id = "r${++seq}"
        b.lastRequestId = id
        pending[id] = b
        b.update(
            s.copy(draft = null, requested = value, outcome = OpOutcome.PENDING, error = null, retryable = false),
            source,
        )
        b.timeout = scheduler.postDelayed(requestTimeoutMs) { onTimeout(b, id) }
        log("submit ${b.featureId} = ${b.codec.encode(value)} ($id)")
        runCatching {
            engine.submit(ChangeRequest(id, b.featureId, b.codec.encode(value), s.revision.takeIf { it > 0 }, sessionId))
        }.onFailure { e ->
            pending.remove(id)
            b.timeout?.dispose()
            b.update(b.state.copy(requested = null, outcome = OpOutcome.FAILED,
                error = e.message ?: "Submit failed", retryable = true), ChangeSource.ENGINE)
        }
    }

    internal fun <T : Any> retry(b: Binding<T>) {
        val s = b.state
        when {
            s.outcome == OpOutcome.UNRESOLVED -> resync()
            s.outcome == OpOutcome.FAILED && s.retryable -> b.lastRequestedValue?.let { commit(b, it, ChangeSource.USER) }
        }
    }

    private fun <T : Any> onTimeout(b: Binding<T>, id: String) {
        if (b.lastRequestId != id || b.state.outcome != OpOutcome.PENDING) return
        b.awaitingResync = true
        b.update(b.state.copy(outcome = OpOutcome.UNRESOLVED, error = "No response yet — checking", retryable = false),
            ChangeSource.ENGINE)
        log("timeout ${b.featureId} ($id) → resync", DiagnosticsLog.Level.WARN)
        resync()
    }

    // --- engine events (already on the scheduler thread) --------------------------------------

    private fun handleConnection(isConnected: Boolean) {
        if (connected == isConnected) return
        connected = isConnected
        log(if (isConnected) "connected" else "disconnected",
            if (isConnected) DiagnosticsLog.Level.INFO else DiagnosticsLog.Level.WARN)
        if (isConnected) {
            capabilities = runCatching { adapter?.capabilities() ?: emptyMap() }.getOrDefault(emptyMap())
            for (b in bindings.values) if (b.kind == BindingKind.ENGINE) refreshAvailability(b)
            adapter?.requestSnapshot()
        } else {
            for (b in bindings.values) if (b.kind == BindingKind.ENGINE) markDisconnected(b)
        }
        connectionListeners.forEach { it(isConnected) }
    }

    private fun <T : Any> refreshAvailability(b: Binding<T>) {
        val cap = capabilityFor(b.featureId)
        b.update(b.state.copy(availability = cap.availability, unavailableReason = cap.reason), ChangeSource.ENGINE)
    }

    private fun <T : Any> markDisconnected(b: Binding<T>) {
        b.timeout?.dispose()
        val s = b.state
        val wasInFlight = s.outcome == OpOutcome.PENDING
        if (wasInFlight) b.awaitingResync = true
        b.update(
            s.copy(
                stale = s.confirmed != null,
                outcome = if (wasInFlight) OpOutcome.UNRESOLVED else s.outcome,
                error = if (wasInFlight) "Disconnected before confirmation" else s.error,
            ),
            ChangeSource.ENGINE,
        )
    }

    private fun handleSnapshot(values: Map<String, Any?>, revisions: Map<String, Long>) {
        for (b in bindings.values) if (b.kind == BindingKind.ENGINE) applySnapshot(b, values, revisions)
    }

    private fun <T : Any> applySnapshot(b: Binding<T>, values: Map<String, Any?>, revisions: Map<String, Long>) {
        if (!values.containsKey(b.featureId)) return
        val decoded = b.codec.decode(values[b.featureId])
        val s = b.state
        val rev = revisions[b.featureId] ?: s.revision
        if (decoded == null) {
            b.update(s.copy(confirmed = null, stale = false, trust = Trust.UNVERIFIED), ChangeSource.ENGINE)
            return
        }
        var next = s.copy(confirmed = decoded, stale = false, trust = Trust.VERIFIED, revision = rev)
        if (b.awaitingResync) {
            b.awaitingResync = false
            b.lastRequestId?.let { pending.remove(it) }
            b.lastRequestId = null
            next = if (decoded == b.lastRequestedValue) {
                next.copy(requested = null, outcome = OpOutcome.COMPLETED, error = null)
            } else {
                next.copy(requested = null, outcome = OpOutcome.FAILED,
                    error = "Not applied (checked with engine)", retryable = true)
            }
        }
        b.update(next, ChangeSource.ENGINE)
    }

    private fun handleResponse(r: ChangeResponse) {
        val b = pending.remove(r.requestId)
        if (b == null) {
            // Duplicate, superseded or unknown request: only a newer confirmed value is meaningful.
            val target = bindings[r.featureId] ?: return
            applyLateConfirmation(target, r)
            return
        }
        applyResponse(b, r)
    }

    private fun <T : Any> applyLateConfirmation(b: Binding<T>, r: ChangeResponse) {
        val value = b.codec.decode(r.confirmedValue) ?: return
        val rev = r.revision ?: return
        if (rev <= b.state.revision) return
        b.update(b.state.copy(confirmed = value, stale = false, revision = rev), ChangeSource.ENGINE)
    }

    private fun <T : Any> applyResponse(b: Binding<T>, r: ChangeResponse) {
        b.timeout?.dispose()
        b.awaitingResync = false
        val s = b.state
        val confirmed = b.codec.decode(r.confirmedValue)
        val rev = r.revision ?: (s.revision + 1)
        val next = when (r.outcome) {
            OpOutcome.COMPLETED -> {
                val requested = s.requested ?: b.lastRequestedValue
                when {
                    confirmed == null -> s.copy(confirmed = requested, trust = Trust.UNVERIFIED)
                    confirmed != requested -> s.copy(confirmed = confirmed, trust = Trust.MISMATCH)
                    else -> s.copy(confirmed = confirmed, trust = Trust.VERIFIED)
                }.copy(requested = null, outcome = OpOutcome.COMPLETED, error = null, retryable = false,
                    stale = false, revision = rev)
            }
            OpOutcome.ROLLED_BACK -> s.copy(confirmed = confirmed ?: s.confirmed, requested = null,
                outcome = OpOutcome.ROLLED_BACK, error = r.error ?: "Rolled back", retryable = r.retryable,
                revision = rev)
            else -> s.copy(confirmed = confirmed ?: s.confirmed, requested = null, outcome = OpOutcome.FAILED,
                error = r.error ?: "Rejected by engine", retryable = r.retryable,
                revision = if (confirmed != null) rev else s.revision)
        }
        if (b.lastRequestId == r.requestId) b.lastRequestId = null
        log("response ${b.featureId} ${r.outcome} (${r.requestId})" + (r.error?.let { ": $it" } ?: ""),
            if (r.outcome == OpOutcome.COMPLETED) DiagnosticsLog.Level.INFO else DiagnosticsLog.Level.WARN)
        b.update(next, ChangeSource.ENGINE)
    }

    private fun handleExternal(featureId: String, raw: Any?, revision: Long?) {
        val b = bindings[featureId] ?: return
        applyExternal(b, raw, revision)
    }

    private fun <T : Any> applyExternal(b: Binding<T>, raw: Any?, revision: Long?) {
        val value = b.codec.decode(raw) ?: return
        if (revision != null && revision <= b.state.revision) return
        b.update(b.state.copy(confirmed = value, stale = false, trust = Trust.VERIFIED,
            revision = revision ?: (b.state.revision + 1)), ChangeSource.ENGINE)
    }

    private fun capabilityFor(id: String): Capability =
        if (adapter == null) Capability(Availability.UNSUPPORTED, "No engine adapter")
        else capabilities[id] ?: if (connected) Capability(Availability.UNSUPPORTED, "Not provided by engine")
        else Capability(Availability.AVAILABLE)

    private fun log(text: String, level: DiagnosticsLog.Level = DiagnosticsLog.Level.DEBUG) {
        log.add(DiagnosticsLog.Line(scheduler.nowMs(), level, "store", text))
    }

    private fun <T : Any> snapshotOf(confirmed: T?, availability: Availability, reason: String? = null) =
        BindingSnapshot(
            confirmed = confirmed, stale = false, draft = null, requested = null, outcome = null, error = null,
            retryable = false, trust = if (confirmed != null) Trust.VERIFIED else Trust.UNVERIFIED,
            availability = availability, unavailableReason = reason, revision = 0L,
        )

    private val marshallingListener = object : EngineListener {
        override fun onConnectionChanged(connected: Boolean) = scheduler.post { if (started) handleConnection(connected) }
        override fun onSnapshot(values: Map<String, Any?>, revisions: Map<String, Long>) {
            val v = HashMap(values)
            val r = HashMap(revisions)
            scheduler.post { if (started) handleSnapshot(v, r) }
        }
        override fun onResponse(response: ChangeResponse) = scheduler.post { if (started) handleResponse(response) }
        override fun onExternalChange(featureId: String, value: Any?, revision: Long?) =
            scheduler.post { if (started) handleExternal(featureId, value, revision) }
        override fun onLog(level: DiagnosticsLog.Level, text: String) =
            scheduler.post { log.add(DiagnosticsLog.Line(scheduler.nowMs(), level, "engine", text)) }
    }
}
