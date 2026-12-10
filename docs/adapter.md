# Engine adapter

An adapter connects `ENGINE` controls to the thing they control: your own app's renderer,
a settings store, a device. OverlayKit never invents state. A feature the adapter does not
report is shown as unsupported, and a value the adapter does not confirm is shown as unknown.

## The interface

```kotlin
interface EngineAdapter {
    val displayName: String          // shown in the panel header
    val isSimulated: Boolean         // true for fixtures; the UI labels them "Simulated"
    fun connect(listener: EngineListener)
    fun disconnect()
    fun capabilities(): Map<String, Capability>
    fun submit(request: ChangeRequest)
    fun requestSnapshot()
}
```

Report back through the listener, from any thread:

```kotlin
interface EngineListener {
    fun onConnectionChanged(connected: Boolean)
    fun onSnapshot(values: Map<String, Any?>, revisions: Map<String, Long> = emptyMap())
    fun onResponse(response: ChangeResponse)
    fun onExternalChange(featureId: String, value: Any?, revision: Long?)
    fun onLog(level: DiagnosticsLog.Level, text: String)
}
```

Values use these types: `Boolean`, `Double` (any `Number` is accepted), `String` for option ids
and text, `List<String>` for multi-select, and `#RRGGBBAA` strings or ARGB ints for colors.

## A minimal adapter

This one wraps an in-process settings object. It confirms with the value actually stored.

```kotlin
class SettingsAdapter(private val settings: MySettings) : EngineAdapter {
    override val displayName = "Renderer"
    override val isSimulated = false
    private var listener: EngineListener? = null
    private var revision = 0L

    override fun connect(listener: EngineListener) {
        this.listener = listener
        listener.onConnectionChanged(true)
    }

    override fun disconnect() { listener = null }

    override fun capabilities() = mapOf(
        "enabled" to Capability(Availability.AVAILABLE),
        "amount" to Capability(Availability.AVAILABLE),
        "hdr" to if (settings.hdrSupported) Capability(Availability.AVAILABLE)
                 else Capability(Availability.UNAVAILABLE, "Display does not support HDR"),
    )

    override fun requestSnapshot() {
        listener?.onSnapshot(mapOf("enabled" to settings.enabled, "amount" to settings.amount))
    }

    override fun submit(request: ChangeRequest) {
        val ok = settings.apply(request.featureId, request.value)
        listener?.onResponse(
            if (ok) ChangeResponse(request.requestId, request.featureId, OpOutcome.COMPLETED,
                confirmedValue = settings.read(request.featureId), revision = ++revision)
            else ChangeResponse(request.requestId, request.featureId, OpOutcome.FAILED,
                error = "Renderer refused the value", retryable = true)
        )
    }
}
```

## What happens to a request

1. The user changes a control. The row shows the new value and "Applying…".
2. `submit` receives a `ChangeRequest` with a unique `requestId`, the feature id, the value and
   the last known revision.
3. Your response decides the outcome:
   - `COMPLETED` with `confirmedValue`: the row settles on that value. If it differs from what
     was asked, the row says "Engine applied … instead".
   - `COMPLETED` without a value: shown as applied but unverified.
   - `FAILED`: the row returns to the last confirmed value and shows your error.
     With `retryable = true` the user can tap to retry.
   - `ROLLED_BACK`: like failed, with "Rolled back".
4. No answer within 4 seconds (`sdk.state.requestTimeoutMs`): the outcome becomes `UNRESOLVED` and
   OverlayKit calls `requestSnapshot()`. The snapshot decides whether it was applied. A request
   in this state is never retried blindly.

A newer request for the same feature supersedes an older one. Late or duplicate responses are
ignored, except that a response with a newer revision still updates the confirmed value.

## Disconnects

Call `onConnectionChanged(false)` when the link drops. Confirmed values become "last known",
pending requests become unresolved, and new changes fail with "Engine not connected" instead of
being queued. On reconnect, OverlayKit asks for capabilities and a snapshot.

## Changes from elsewhere

If something other than the panel changes a value, call `onExternalChange`. Older revisions
are ignored.

## The simulated adapter

`sample/.../SimulatedEngineAdapter.kt` is a fixture with a configurable delay. It can reject
everything, apply without answering (to trigger the timeout path), send duplicate responses and
push external changes. The demo's Harness tab exposes all of these. It always reports
`isSimulated = true`, and the header says "Simulated" so it cannot be mistaken for a real link.
