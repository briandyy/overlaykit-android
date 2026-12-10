# Architecture

```
overlaykit/src/main/java/dev/overlaykit/
  core/        Plain Kotlin. No android.* imports. Tested on the JVM.
    Basics.kt    Disposable, listener lists, Scheduler, bounded diagnostics log
    State.kt     Value codecs, adapter contract, Binding, StateStore
    Logic.kt     Options, numeric parsing, color math, geometry, presentation state machine
    Theme.kt     Color schemes, density, appearance, contrast checks
    Schema.kt    Bounded JSON parser and schema validation
  platform/    Every Build.VERSION check lives here
    Platform.kt       Window types, flags, usable bounds, service start, notifications
    OverlayWindow.kt  WindowManager add/update/remove that never throws, focus, keyboard, back
  ui/          Android Views
    Style.kt     Styler (drawables, text styles, buttons), OverlayRoot
    Mount.kt     Renderer registry, Row, status line
    Pages.kt     PanelController: pages, menus, editors, confirmations
    Windows.kt   Main panel, Mini panel, bubble, bubble menu
    Gestures.kt  Drag with touch slop, long press, fling
    Motion.kt    The three short transitions
  widgets/     Custom drawn controls and the built-in renderers
  Handles.kt, OverlaySdk.kt, OverlayHostService.kt, OverlayPreferences.kt   Public API
```

## Layers

1. **State.** `StateStore` owns one `Binding` per value control. It talks to the adapter, runs
   timeouts through a `Scheduler` and notifies observers. It knows nothing about views, so the
   rules in [concepts.md](concepts.md) are tested without Android.
2. **Handles.** The public objects you hold. A handle has an id, properties and (for value
   controls) a binding. Property changes are batched and flushed once per main-loop pass.
3. **Renderers.** For each component type, a `Renderer` builds a `Mounted` view for a handle in a
   given surface (Main, Mini, popup, search). The view subscribes to the handle and the binding
   through a `CompositeDisposable`, which is disposed when the view is unmounted.
4. **Windows.** `MainWindowView`, `MiniWindowView` and `BubbleWindow` each own one
   `OverlayWindow`. Only the current presentation exists. Switching tabs, closing a window or
   collapsing a section unmounts views and releases their listeners.
5. **Service.** `OverlayHostService` creates the `OverlaySdk`, keeps it alive as a foreground
   service and handles notification actions.

## Pages inside the window

Editors are not separate windows. Each panel has a `PanelController` that pushes pages into the
same window: the header switches to Back plus a title, and the body is swapped. This keeps
editors in front of the panel on every Android version, and there is only one window to focus
for the keyboard.

Anchored menus are drawn in a layer of `OverlayRoot`. `OverlayRoot.onMeasure` leaves that layer
out of the size calculation, so a menu never stretches a window that wraps its content. A
regression test covers this.

## Ids and registration

`ComponentRegistry` maps a type string (`toggle`, `slider`, `dropdown`, …) to a renderer. The
built-ins are registered by `registerBuiltIns`. The same type strings are used by the schema
loader. Registering a renderer for a new type is possible but the API for it is not stable yet.

## Persistence

`OverlayPreferences` stores, in one SharedPreferences file: local control values, window geometry
per orientation, appearance, the last presentation, the Mini contents and the bubble size.
Engine values are never written.

## Errors

Adapter exceptions, renderer exceptions and window manager failures are caught at the boundary,
written to the diagnostics log and reported through `sdk.observeErrors`. A failing control shows
an error row; the rest of the panel keeps working.
