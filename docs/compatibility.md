# Compatibility

`minSdk 21`, `compileSdk 37`, `targetSdk 37`. All version checks are in
`overlaykit/.../platform/` and use `Build.VERSION.SDK_INT` directly, so Android Lint can verify
them. Lint reports no `NewApi` errors.

## Why the floor is Android 5.0

Below API 21 the platform lacks things the UI is built on: Material themes, ripple feedback,
vector drawables, outline clipping and accessibility actions. A lint probe at `minSdk 19`
reported about 80 missing APIs. Supporting those versions would need a second, separate UI that
could not be tested. It was left out on purpose.

## Version differences handled

| Area | API 21 to 25 | API 26 to 29 | API 30 to 37 |
|---|---|---|---|
| Window type | `TYPE_PHONE` | `TYPE_APPLICATION_OVERLAY` | same |
| Overlay permission | Granted at install (21, 22); `Settings.canDrawOverlays` from 23 | same | same |
| Window context | Application context | same | `createWindowContext(TYPE_APPLICATION_OVERLAY)` |
| Usable screen area | Real display size minus status and navigation bar sizes (approximate) | same | `WindowMetrics` minus system bar and cutout insets |
| Cutout mode | none | `SHORT_EDGES` from 28 | `ALWAYS`; `fitInsetsTypes = 0` |
| Service start | `startService` | `startForegroundService` | same; start refusals on 12+ are reported, never retried |
| Foreground service type | n/a | n/a until 29 | `specialUse` from 34 |
| Notification | `Notification.Builder(context)` with low priority | channel | `FOREGROUND_SERVICE_IMMEDIATE` from 31; notification permission optional from 33 |
| Back while editing | key event | key event | `OnBackInvokedCallback` from 33 |
| Keyboard | `InputMethodManager` | same | `WindowInsetsController` |
| Launcher icon (sample) | layer-list | adaptive from 26 | same |

## Android 12 and later: untrusted touches

Android blocks touches that pass through another app's overlay. OverlayKit windows are sized to
their content and are touchable, so touches outside them never pass through them. The only
pass-through window, the bubble's ✕ target, uses 80% opacity, which is within the allowed limit.

## Android 17

The memory limits that apply to all apps, the lock-free `MessageQueue` and the ban on changing
static final fields do not affect OverlayKit: it uses no reflection, no native code and keeps no
large caches.

## Android 18 (beta)

No overlay, keyboard or back-navigation change is documented. One change matters: Android 18
adds soft memory limits for processes that have no visible activity and run certain foreground
services, `specialUse` included. A process that only shows overlays is in that group.
OverlayKit removes hidden windows and their views, so the cost while hidden is small, but it has
not been measured. Check with `adb shell am memory-limiter status` on a release build.

## Known gaps

- On Android 5 to 10 the usable area is estimated. A side cutout in landscape may overlap a panel.
  Drag it away, or use "Reset panel positions" in the demo app.
- No device below Android 15 has run the current UI.
