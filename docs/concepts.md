# Concepts

## Handles and views

Calling `section.toggle(...)` returns a `ToggleHandle`. A handle is a small description of a
control with a stable id. It is not a View.

Views are created only for what is on screen: the selected tab of the Main panel, the
controls pinned to Mini, and search results. When a window closes, its views are thrown away
and every listener they registered is removed. The handle and its value stay.

This is why moving from Main to Mini to the bubble and back never resets anything, and why a
panel with hundreds of controls only builds the dozen you can see.

## Three values per control

Each value-carrying control has a `Binding`. Its snapshot holds:

| Field | Meaning |
|---|---|
| `draft` | What the user is previewing right now, for example while dragging a slider. Never sent anywhere. |
| `requested` | What was submitted to the engine and has no answer yet. |
| `confirmed` | What the engine reported as actually applied. `null` means unknown. |
| `outcome` | `PENDING`, `COMPLETED`, `FAILED`, `UNRESOLVED` or `ROLLED_BACK` for the last request. |
| `stale` | `true` while `confirmed` is only the last known value, for example after a disconnect. |
| `trust` | `VERIFIED`, `UNVERIFIED` (engine could not report the value) or `MISMATCH` (engine applied something else). |
| `availability` | `AVAILABLE`, `UNAVAILABLE` (with a reason) or `UNSUPPORTED`. |

A control displays `draft ?: requested ?: confirmed` and adds a status line when the state is
not plainly confirmed:

| Situation | Status line |
|---|---|
| Request sent, no answer | Applying… |
| No answer before the timeout | Not confirmed yet, checking with the engine |
| Engine rejected it | Failed: reason · Tap to retry |
| Disconnected | Disconnected · last known: 64 % |
| Never reported | Unknown, not confirmed by the engine yet |
| Engine applied a different value | Engine applied 60 % instead |
| Blocked by a dependency | Requires "Enable effect" |

`getValue()` on a handle returns the confirmed value, never the requested one.

## Local and engine bindings

```kotlin
section.toggle("haptics", "Haptics", binding = BindingKind.LOCAL)   // stored on the device
section.toggle("effect", "Effect")                                   // ENGINE, the default
```

A `LOCAL` value is committed immediately and saved in SharedPreferences. An `ENGINE` value is
never saved by OverlayKit and never re-applied on startup. After a restart it is unknown until
the adapter sends a snapshot.

## Commit policies

Sliders choose when a drag becomes a request:

| Policy | Behavior |
|---|---|
| `ON_RELEASE` (slider default) | Drafts while dragging, one request when the finger lifts |
| `IMMEDIATE` | Also sends during the drag, at most every 150 ms |
| `EXPLICIT` | Only through the number editor's Done |

Steppers wait 350 ms after the last tap, so five quick taps become one request.

## Dependencies

```kotlin
amount.requires(enabled)
```

`amount` is disabled until `enabled` is confirmed on. The reason is shown as its status. In the
JSON schema the same thing is written as `"requires": ["enabled"]`, and cycles are rejected.

## Threading

All UI work happens on the main thread. Handle methods called from other threads are posted to
the main thread. Adapter callbacks may arrive on any thread; the state store moves them to the
main thread before applying them.

## Batching

Property changes (`setLabel`, `setEnabled`, `setOptions` and so on) are collected and applied
once per main-loop pass. Changing ten properties in a row redraws each affected row once.

## Events

```kotlin
val d = amount.onConfirmedChange { value -> log("amount is now $value") }
amount.onError { message -> showToast(message) }
amount.observe { snapshot, source -> /* every change, with its source */ }
d.dispose()
```

`source` is `USER`, `PROGRAM`, `CONFIG` or `ENGINE`. Programmatic changes never trigger button
actions.
