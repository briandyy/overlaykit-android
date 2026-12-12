# Native engine

`:engine` is an Android library with a C++ JNI ping. It builds `libbriandyy.so` and packages it in an AAR. The Java wrapper calls `System.loadLibrary("briandyy")` when it is first used.

## Build

Use JDK 17, Android SDK Platform 37.0, Build Tools 37.0.0, NDK 27.3.13750724 and CMake 3.22.1.

```sh
./gradlew :engine:assembleRelease
./gradlew :engine:assembleRelease -PtargetAbi=x86
```

The default build includes `arm64-v8a`, `armeabi-v7a`, `x86_64` and `x86`. Set `-PtargetAbi` to any one of those names to package just that ABI. The output is `engine/build/outputs/aar/engine-release.aar`. Each binary is stored at `jni/<abi>/libbriandyy.so` inside the AAR.

## Use from an Android app

In this repository, add `implementation(project(":engine"))` to the app's dependencies. To use the built AAR in another Gradle project, copy it to the app module's `libs/` directory and add `implementation(files("libs/engine-release.aar"))`.

```java
import dev.overlaykit.engine.NativeEngine;

String ping = NativeEngine.nativePing();
String status = ping != null ? ping : NativeEngine.loadError();
```

The ping returns text such as `0.1.0 (arm64-v8a)`. If the library cannot load, `isLoaded()` returns `false`, `nativePing()` returns `null`, and `loadError()` returns the error text. After a successful load, `isLoaded()` returns `true` and `loadError()` returns `null`. The demo displays the version and ABI or the load error in its Status card.

## Verified

- Local release builds passed for all four ABIs using `-PtargetAbi`. Each AAR contained the one requested `libbriandyy.so`. Linux `readelf` confirmed that each file exports `Java_dev_overlaykit_engine_NativeEngine_nativePing`.
- A Java smoke test used the classes and shared libraries from those AARs. `isLoaded()` returned `true`, `loadError()` returned `null` and `nativePing()` returned the expected version and ABI on Android Runtime API 24 under QEMU. The test environment used compatibility shims for the runtime. Physical devices and other Android API levels are unverified.
- A Java smoke test with an empty library path confirmed that a failed load leaves the class callable and reports an error.
- The GitHub Actions x86 pilot was blocked before any build step by an account billing lock. GitHub-hosted build results and uploaded artifacts are unverified.
