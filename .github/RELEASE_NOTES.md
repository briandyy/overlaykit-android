First public build of OverlayKit: floating control panels for Android 5.0 to 17, written in
Kotlin with plain Views.

## What is in it

- Main panel with tabs and search, a Mini panel for pinned controls, and a bubble.
- Toggle, checkbox, slider, stepper, number input, dropdown, segmented control, multi-select,
  text input, color picker, button, label and key-value rows.
- Editors open inside the panel: number, text, list and color pages with a Done action in the header.
- Every control separates the value being edited, the requested value and the confirmed value,
  and shows pending, failed, timed-out and disconnected states in plain text.
- Graphite (dark), Linen (light) and high contrast themes.
- Panels described in JSON, validated before anything is created.
- English and Indonesian.

## The demo APK

`OverlayKit-Demo-*.apk` is the sample app. It uses a simulated engine, so nothing it shows is
connected to a real system. Install it, allow "Display over other apps", and tap Start.

The APK is signed with a debug key. It is meant for trying the library, not for distribution.

## Known limitations

See [docs/status.md](https://github.com/briandyy/overlaykit-android/blob/main/docs/status.md).
In short: verified with unit tests and rendered screenshots plus manual use on one phone, not on a
range of devices.

## Use it in your app

```kotlin
// settings.gradle.kts, inside dependencyResolutionManagement.repositories
maven("https://jitpack.io")

// app/build.gradle.kts
implementation("com.github.briandyy:overlaykit-android:v0.1.0")
```
