# Getting started

This guide takes you from an empty app to a panel floating over other apps.

## 1. Add the library

### From JitPack

[JitPack](https://jitpack.io) builds the library from a Git tag of this repository when the tag is
first requested, then serves the result like any Maven repository.

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

```kotlin
// app/build.gradle.kts
dependencies {
    implementation("com.github.briandyy:overlaykit-android:v0.1.0")
}
```

If Gradle cannot find that coordinate, use the per-module form JitPack also provides:
`com.github.briandyy.overlaykit-android:overlaykit:v0.1.0`. The build log for a tag is at
`https://jitpack.io/com/github/briandyy/overlaykit-android/v0.1.0/build.log`.

What JitPack runs is in `jitpack.yml`: it publishes only the `overlaykit` module, without tests or
the sample app.

### As source

Copy the `overlaykit` folder next to your app module and include it:

```kotlin
// settings.gradle.kts
include(":app", ":overlaykit")
```

```kotlin
// app/build.gradle.kts
dependencies {
    implementation(project(":overlaykit"))
}
```

This is also the way to go if you want to change the library itself.

The library declares the permissions it needs (`SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`,
`FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`). The manifest merger adds them to your app.

## 2. Write the host service

The panel is owned by a foreground service, so it keeps running while another app is in front.

```kotlin
class ControlService : OverlayHostService() {
    // Opened when the user taps the service notification.
    override val launcherActivity: Class<out Activity> = MainActivity::class.java

    // Return null if every control is a local preference.
    override fun createAdapter(): EngineAdapter? = null

    override fun onBuildOverlay(sdk: OverlaySdk) {
        val main = sdk.window("main", "Controls")
        val section = main.tab("general", "General").section("basics", "Basics")
        val compact = section.toggle("compact", "Compact mode", binding = BindingKind.LOCAL)
        main.miniWindow { add(compact) }
    }
}
```

`BindingKind.LOCAL` means the value is a preference stored on the device. The default,
`BindingKind.ENGINE`, sends changes to your adapter and waits for confirmation. The
difference is explained in [concepts.md](concepts.md).

## 3. Declare the service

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

The `<property>` text is shown to Google Play reviewers. Describe what your panel is for.

## 4. Ask for the overlay permission

Android 6.0 and later ask the user to allow "Display over other apps" in Settings. On 5.x the
permission is granted at install time.

```kotlin
if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
}
```

On Android 13 and later you can also request `POST_NOTIFICATIONS`. It is optional. Without
it the service still runs, but the Show, Hide and Stop notification actions are not visible,
so keep a way to recover the panel from your Activity.

## 5. Start, hide and stop

Call these from a visible Activity:

```kotlin
// Shows the panel. Returns an error message, or null when it started.
val error = OverlayHostService.start(this, ControlService::class.java)

// Removes every overlay window but keeps the service and all values.
OverlayHostService.send(this, ControlService::class.java, OverlayHostService.ACTION_HIDE)

// Ends the service.
OverlayHostService.send(this, ControlService::class.java, OverlayHostService.ACTION_STOP)
```

`start` never retries on its own. If Android refuses a foreground service start (for example
because your app is in the background on Android 12 or later), it returns the reason and
you can show it.

The service is `START_NOT_STICKY`. If the process is killed, the user restarts the panel from
your app. This avoids background starts that recent Android versions block.

## 6. Recovery

`OverlayPreferences.resetLayoutAndAppearance(context)` forgets window positions, sizes and the
theme. It does not touch any control value. Offer it in your Activity in case a panel ends up
somewhere awkward.

## Next

- [Components](components.md) lists every control you can add.
- [Engine adapter](adapter.md) shows how to connect controls to something real.
