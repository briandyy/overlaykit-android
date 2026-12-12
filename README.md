# OverlayKit

> **Catatan repo.** Sumber kebenaran proyek ini ada di GitLab:
> [gitlab.com/briandyy/overlaykit-android](https://gitlab.com/briandyy/overlaykit-android).
> Build berjalan di CI GitLab. GitHub hanya cermin — GitHub Actions sengaja
> dinonaktifkan (`.github/workflows-disabled/`) sampai penagihan akun beres.
> Panduan integrasi lengkap: **[docs/INTEGRATION.md](docs/INTEGRATION.md)**.

Floating control panels for Android, built on `WindowManager` and plain Views.

<p align="center">
  <img src="docs/images/demo.gif" width="320" alt="Moving the panel, opening a dropdown and the number editor, then minimizing to the Mini panel and the bubble">
</p>

A typical overlay menu shows what you tapped. OverlayKit shows what the other side actually
applied. Every control keeps the value you are dragging, the value it asked for, and the
value that was confirmed as three separate things. When a change is slow, rejected or lost
on a disconnect, the row says so in plain text instead of flipping a switch and hoping.

The same state is shared by three window sizes: a full panel with tabs and search, a compact
Mini panel for the controls you pin, and a 48dp bubble. Moving between them never resets a value.

![Main panel, number editor and Mini panel](docs/images/overview.png)

## Status

This is an early release (milestone P0 of the project spec). It builds, it has tests, and
it has run on one phone. Read this list before depending on it.

- Tested: 65 library tests and 2 app tests, run with `./gradlew test`. 49 cover the state model,
  validation, colors, geometry and the JSON schema. The rest render the real Views to PNG with
  Robolectric. Every image in this README comes from those tests.
- Lint reports no errors at `minSdk 21`, so every API-level branch is guarded.
- Run on hardware: one Android 15+ phone (earlier UI versions). The current UI has not been
  tried on a second device or on Android 5 to 8.
- Not measured: memory, frame time and battery. No numbers are claimed.
- Missing: Quick Strip, pinned widgets, profiles, Theme Studio and the other P1/P2 features.
  See [docs/status.md](docs/status.md).

## Requirements

| | |
|---|---|
| Runs on | Android 5.0 to Android 17 (API 21 to 37). No overlay-related changes are documented for the Android 18 beta. |
| Builds with | Android Gradle Plugin 9.4.1, Gradle 9.6.0, JDK 17, SDK Platform 37 |
| Dependencies | None at runtime. Kotlin standard library only. |
| Permission | "Display over other apps" (`SYSTEM_ALERT_WINDOW`), granted by the user in Settings |

## Try the demo

Download `OverlayKit-Demo-*.apk` from
[Releases](https://github.com/briandyy/overlaykit-android/releases), or build it yourself:

```bash
git clone https://github.com/briandyy/overlaykit-android.git
cd overlaykit-android
./gradlew :sample:installDebug
```

Open **OverlayKit Demo**, allow "Display over other apps", then tap **Start overlay**.
The Harness tab drives a simulated engine. Use it to make the engine slow, make it reject
changes, or disconnect it, and watch each row report what happened.

## Use it in your app

Add the JitPack repository and the dependency. JitPack builds the library from this repository's
Git tags the first time someone asks for a version:

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}

// app/build.gradle.kts
dependencies { implementation("com.github.briandyy:overlaykit-android:v0.1.0") }
```

The first request for a new tag can take a few minutes while JitPack builds it. You can also copy
the `overlaykit` folder into your project and use `implementation(project(":overlaykit"))`; see
[docs/getting-started.md](docs/getting-started.md).

The panel lives in a foreground service. Subclass `OverlayHostService` and describe your controls:

```kotlin
class ControlService : OverlayHostService() {
    override fun createAdapter(): EngineAdapter = MyEngineAdapter()

    override fun onBuildOverlay(sdk: OverlaySdk) {
        val main = sdk.window("main", "Controls")
        val general = main.tab("display", "Display").section("general", "General")

        val enabled = general.toggle("enabled", "Enable effect")
        val amount = general.slider("amount", "Amount", min = 0, max = 100, default = 50, unit = "%")
        amount.requires(enabled)

        general.dropdown("quality", "Quality", listOf(
            Option("low", "Low"), Option("medium", "Medium"), Option("high", "High"),
        ), selectedId = "medium")

        main.miniWindow { add(enabled); add(amount) }
    }
}
```

Declare it in your manifest. Android 14 and later require a foreground service type, and
`specialUse` needs a one-line reason:

```xml
<service
    android:name=".ControlService"
    android:exported="false"
    android:foregroundServiceType="specialUse">
    <property
        android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
        android:value="Floating control panel the user opens over other apps" />
</service>
```

Start it from a visible Activity. It returns an error message, or `null` on success:

```kotlin
val error = OverlayHostService.start(this, ControlService::class.java)
```

`MyEngineAdapter` is where you connect to whatever the panel controls. Pass `null` if every
control is a local preference. The adapter contract is in [docs/adapter.md](docs/adapter.md).

## Documentation

| Guide | Covers |
|---|---|
| **[Integration A–Z](docs/INTEGRATION.md)** | **Engine, profile, injecting into a game APK, target hunting** |
| [Getting started](docs/getting-started.md) | Setup, permissions, first panel, starting and stopping |
| [Concepts](docs/concepts.md) | Draft, requested and confirmed values; commit policies; threading |
| [Components](docs/components.md) | Every control, with code and screenshots |
| [Engine adapter](docs/adapter.md) | Writing an adapter, timeouts, resync, the simulated adapter |
| [Windows](docs/windows.md) | Main, Mini and bubble; gestures; keyboard; back handling |
| [JSON schema](docs/schema.md) | Building a panel from a validated JSON file |
| [Theming](docs/theming.md) | Graphite and Linen schemes, tokens, contrast |
| [Accessibility](docs/accessibility.md) | TalkBack, touch targets, motion |
| [Native code](docs/native-integration.md) | Connecting controls to native and Java code with JNI, ShadowHook, ByteHook, Frida Gum, KittyMemory or LSPlant |
| [Compatibility](docs/compatibility.md) | What changes between Android 5 and 18 |
| [Testing](docs/testing.md) | Unit tests, rendered screenshots, the demo harness |
| [Architecture](docs/architecture.md) and [Design](docs/design.md) | How it is built and why it looks the way it does |
| [Status](docs/status.md) | What is done, what is partial, known issues |

## Project layout

```
overlaykit/   the library
  core/       state, validation, colors, geometry, schema (plain Kotlin, JVM-tested)
  platform/   every Android version branch lives here
  ui/         windows, pages, menus, styling
  widgets/    one renderer per component, custom switch/slider/color controls
sample/       demo app with a simulated engine and a touch-test area
engine/       native engine: memory, patches, hooks, symbol resolver
test-target/  lab app that proves the engine on real memory
docs/         guides and the rendered screenshots
```

## Scope

OverlayKit draws its own windows with the public overlay API. It does not inject into other
apps, hook rendering, automate input or bypass Android's overlay protections. An adapter can
only expose settings that its host app already offers.
