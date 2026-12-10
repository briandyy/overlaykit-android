# Native code: JNI, ShadowHook, Dobby and KittyMemory

This guide shows how to connect panel controls to native code **inside your own app's process**:
your own `.so` libraries, or prebuilt libraries you ship in your APK and are licensed to modify.
OverlayKit itself contains no native code and none of these libraries. Everything here lives in
your app.

Hooking and patching only work on code loaded into the same process. They do not reach other
apps, and OverlayKit does not inject into other processes.

## Pick the simplest tool that works

| Situation | Use |
|---|---|
| You have the source of the native code | A JNI setter. No hooking needed. |
| A prebuilt library has a function whose behavior you want to wrap (timing, logging, a value you want to override) | An inline hook: ShadowHook or Dobby |
| You need to flip a few bytes in a prebuilt library you are allowed to modify, for example a debug check, in development builds | A memory patch: KittyMemory |

Hooks and patches depend on the exact binary. A library update can move or change the function,
so treat them as fragile and always report failure honestly to the panel (see below).

## The shape of the integration

```
Panel control ──► NativeAdapter (Kotlin, EngineAdapter)
                     │  submit() on a worker thread
                     ▼
                  JNI functions (C++)
                     │  apply the change, then read back what is in effect
                     ▼
                  your library, a hook, or a patch
                     │
                  ChangeResponse(confirmedValue = what was read back)
```

The rule from [adapter.md](adapter.md) still applies: confirm with the value the native side
actually reports after applying, not with the value that was requested. If installing a hook
fails, the toggle must end up off with an error, not on.

## Step 1: the Kotlin adapter

```kotlin
object NativeEngine {
    init { System.loadLibrary("engine_bridge") }

    external fun init(): Boolean
    external fun setTimingHook(enabled: Boolean): Boolean   // returns the state now in effect
    external fun setGammaOverride(value: Float): Float      // returns the value now in effect
    external fun setDebugPatch(enabled: Boolean): Boolean
    external fun lastError(): String?
}

class NativeAdapter : EngineAdapter {
    override val displayName = "Native engine"
    override val isSimulated = false
    private val worker = Executors.newSingleThreadExecutor()
    private var listener: EngineListener? = null
    private var ready = false

    override fun connect(listener: EngineListener) {
        this.listener = listener
        worker.execute {
            ready = NativeEngine.init()
            listener.onConnectionChanged(ready)
        }
    }

    override fun disconnect() { listener = null }

    override fun capabilities(): Map<String, Capability> {
        if (!ready) return emptyMap()
        val abiOk = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "armeabi-v7a" }
        val cap = if (abiOk) Capability(Availability.AVAILABLE)
                  else Capability(Availability.UNSUPPORTED, "Needs an ARM device")
        return mapOf("timing" to cap, "gamma" to cap, "debug_patch" to cap)
    }

    override fun requestSnapshot() {
        // Report only what you can read. Leave out what you cannot; it is shown as unknown.
    }

    override fun submit(request: ChangeRequest) = worker.execute {
        val applied: Any? = when (request.featureId) {
            "timing" -> NativeEngine.setTimingHook(request.value as Boolean)
            "gamma" -> NativeEngine.setGammaOverride((request.value as Double).toFloat()).toDouble()
            "debug_patch" -> NativeEngine.setDebugPatch(request.value as Boolean)
            else -> null
        }
        val error = NativeEngine.lastError()
        listener?.onResponse(
            if (applied != null && error == null)
                ChangeResponse(request.requestId, request.featureId, OpOutcome.COMPLETED, confirmedValue = applied)
            else
                ChangeResponse(request.requestId, request.featureId, OpOutcome.FAILED,
                    error = error ?: "Unknown feature", retryable = false)
        )
    }
}
```

Native calls run on a worker thread, never on the main thread, because installing a hook or
changing memory protection can take a few milliseconds.

The panel side is ordinary OverlayKit code:

```kotlin
val native = main.tab("native", "Native").section("engine", "Engine")
native.toggle("timing", "Frame timing hook")
native.slider("gamma", "Gamma", min = 0.5, max = 2.5, default = 1.0, step = 0.1)
native.toggle("debug_patch", "Skip debug check", description = "Development builds only")
```

## Step 2: shared state between the panel and the hook

A hook runs on whatever thread calls the hooked function, often a render thread. Keep the values
the panel controls in atomics:

```cpp
// engine_bridge.cpp
#include <jni.h>
#include <atomic>
#include <string>

static std::atomic<float> g_gamma{1.0f};
static std::atomic<bool> g_gamma_override{false};
static thread_local std::string g_last_error;   // read on the same worker thread

static void set_error(const char* msg) { g_last_error = msg ? msg : ""; }
```

## Option A: ShadowHook

[ShadowHook](https://github.com/bytedance/android-inline-hook) is ByteDance's inline hook library.
It supports `armeabi-v7a` and `arm64-v8a`, Android 4.1 and later, is MIT licensed, and ships as a
Maven package with Prefab.

```kotlin
// app/build.gradle.kts
android {
    buildFeatures { prefab = true }
    defaultConfig { ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") } }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
}
dependencies { implementation("com.bytedance.android:shadowhook:2.0.1") }
```

```cmake
# src/main/cpp/CMakeLists.txt
cmake_minimum_required(VERSION 3.22)
project(engine_bridge CXX)
find_package(shadowhook REQUIRED CONFIG)
add_library(engine_bridge SHARED engine_bridge.cpp)
target_link_libraries(engine_bridge shadowhook::shadowhook log)
```

Initialize once, then hook by library and symbol name. This example wraps a frame function in a
vendor library to measure it, and overrides a gamma getter when the slider is used:

```cpp
#include "shadowhook.h"
#include <time.h>

typedef void (*render_frame_t)(void* ctx);
typedef float (*get_gamma_t)(void* ctx);

static render_frame_t orig_render_frame = nullptr;
static get_gamma_t orig_get_gamma = nullptr;
static void* g_timing_stub = nullptr;
static void* g_gamma_stub = nullptr;

static void proxy_render_frame(void* ctx) {
    timespec a{}, b{};
    clock_gettime(CLOCK_MONOTONIC, &a);
    orig_render_frame(ctx);
    clock_gettime(CLOCK_MONOTONIC, &b);
    // record (b - a) somewhere the panel can read, for example a key-value row
}

static float proxy_get_gamma(void* ctx) {
    return g_gamma_override.load() ? g_gamma.load() : orig_get_gamma(ctx);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_NativeEngine_init(JNIEnv*, jobject) {
    int err = shadowhook_init(SHADOWHOOK_MODE_UNIQUE, /* debuggable */ false);
    if (err != SHADOWHOOK_ERRNO_OK) { set_error(shadowhook_to_errmsg(err)); return JNI_FALSE; }
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_NativeEngine_setTimingHook(JNIEnv*, jobject, jboolean enable) {
    set_error(nullptr);
    if (enable && g_timing_stub == nullptr) {
        g_timing_stub = shadowhook_hook_sym_name("libvendor.so", "vendor_render_frame",
            (void*)proxy_render_frame, (void**)&orig_render_frame);
        if (g_timing_stub == nullptr) set_error(shadowhook_to_errmsg(shadowhook_get_errno()));
    } else if (!enable && g_timing_stub != nullptr) {
        if (shadowhook_unhook(g_timing_stub) == 0) g_timing_stub = nullptr;
        else set_error(shadowhook_to_errmsg(shadowhook_get_errno()));
    }
    return g_timing_stub != nullptr;   // the real state, not the requested one
}

extern "C" JNIEXPORT jfloat JNICALL
Java_com_example_NativeEngine_setGammaOverride(JNIEnv*, jobject, jfloat value) {
    set_error(nullptr);
    if (g_gamma_stub == nullptr) {
        g_gamma_stub = shadowhook_hook_sym_name("libvendor.so", "vendor_get_gamma",
            (void*)proxy_get_gamma, (void**)&orig_get_gamma);
        if (g_gamma_stub == nullptr) { set_error(shadowhook_to_errmsg(shadowhook_get_errno())); return 0; }
    }
    g_gamma.store(value);
    g_gamma_override.store(true);
    return g_gamma.load();
}
```

Notes:

- In `UNIQUE` mode each address can be hooked once, and the proxy calls the original through
  the pointer you received. If several libraries in your app hook the same function, read the
  ShadowHook manual about `SHARED` mode and `SHADOWHOOK_CALL_PREV`.
- `shadowhook_hook_sym_name` can return a stub before the library is loaded; the hook is applied
  when it loads. `shadowhook_get_errno()` then reports `SHADOWHOOK_ERRNO_PENDING`. Decide whether
  your panel shows that as "applying" or waits for a snapshot.
- If an app ships ShadowHook in more than one module, only one copy of `libshadowhook.so` should
  end up in the APK. The ShadowHook README explains the packaging options.

## Option B: Dobby

[Dobby](https://github.com/jmpews/Dobby) is a multi-platform inline hook framework, Apache 2.0
licensed. It has no Maven package; you build it from source with your CMake project.

```cmake
# src/main/cpp/CMakeLists.txt
set(DOBBY_DIR ${CMAKE_CURRENT_SOURCE_DIR}/third_party/Dobby)   # a git submodule
macro(SET_OPTION option value)
  set(${option} ${value} CACHE INTERNAL "" FORCE)
endmacro()
SET_OPTION(DOBBY_DEBUG OFF)
SET_OPTION(DOBBY_GENERATE_SHARED OFF)
add_subdirectory(${DOBBY_DIR} dobby)

add_library(engine_bridge SHARED engine_bridge.cpp)
target_include_directories(engine_bridge PRIVATE ${DOBBY_DIR}/include)
target_link_libraries(engine_bridge dobby log)
```

The same timing hook with Dobby. It reuses `proxy_render_frame` and `orig_render_frame` from Option A:

```cpp
#include "dobby.h"

static void* g_render_addr = nullptr;

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_NativeEngine_setTimingHook(JNIEnv*, jobject, jboolean enable) {
    set_error(nullptr);
    if (g_render_addr == nullptr)
        g_render_addr = DobbySymbolResolver("libvendor.so", "vendor_render_frame");
    if (g_render_addr == nullptr) { set_error("vendor_render_frame not found"); return JNI_FALSE; }

    static bool hooked = false;
    if (enable && !hooked) {
        hooked = DobbyHook(g_render_addr, (void*)proxy_render_frame, (void**)&orig_render_frame) == 0;
        if (!hooked) set_error("DobbyHook failed");
    } else if (!enable && hooked) {
        hooked = DobbyDestroy(g_render_addr) != 0;
        if (hooked) set_error("DobbyDestroy failed");
    }
    return hooked;
}
```

Notes:

- `DobbySymbolResolver` needs the library to be loaded already. Resolve the address after your
  app has loaded it, and report the feature as unavailable until then.
- Dobby's header documents the functions but not the meaning of every return code. The examples
  here treat `0` as success, which is what Dobby's own examples check. Test on each ABI you ship.
- Check the project's recent activity before depending on it; ShadowHook is the actively
  maintained option for Android specifically.

## Option C: KittyMemory

[KittyMemory](https://github.com/MJx0/KittyMemory) patches bytes in memory and restores them,
and can read process maps and ELF symbols. It is MIT licensed, needs C++17 and API 21+, and is
added as source files. Its optional Keystone assembler can be left out with `kNO_KEYSTONE`.

```cmake
set(KITTYMEMORY_PATH ${CMAKE_CURRENT_SOURCE_DIR}/third_party/KittyMemory/KittyMemory)
file(GLOB KITTYMEMORY_SRC ${KITTYMEMORY_PATH}/*.cpp)
add_library(engine_bridge SHARED engine_bridge.cpp ${KITTYMEMORY_SRC})
target_compile_features(engine_bridge PRIVATE cxx_std_17)
target_compile_definitions(engine_bridge PRIVATE kNO_KEYSTONE)
target_link_libraries(engine_bridge log)
```

A patch maps naturally onto a toggle: `Modify()` is on, `Restore()` is off, and comparing the
current bytes with the patch bytes tells you which state is really in effect. That gives you an
honest `confirmedValue`.

```cpp
#include "MemoryPatch.hpp"
#include <dlfcn.h>

static MemoryPatch g_debug_patch;

// Builds the patch once, from an exported symbol in a library you ship.
static bool ensure_debug_patch() {
    if (g_debug_patch.isValid()) return true;
    void* lib = dlopen("libvendor.so", RTLD_NOW | RTLD_NOLOAD);
    void* fn = lib ? dlsym(lib, "vendor_debug_check") : nullptr;
    if (fn == nullptr) { set_error("vendor_debug_check not found"); return false; }
#if defined(__aarch64__)
    // mov w0, #1 ; ret   (the check always passes)
    g_debug_patch = MemoryPatch::createWithHex(reinterpret_cast<uintptr_t>(fn), "20 00 80 52 C0 03 5F D6");
#else
    set_error("Patch only defined for arm64");
    return false;
#endif
    if (!g_debug_patch.isValid()) { set_error("Could not create patch"); return false; }
    return true;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_NativeEngine_setDebugPatch(JNIEnv*, jobject, jboolean enable) {
    set_error(nullptr);
    if (!ensure_debug_patch()) return JNI_FALSE;
    bool ok = enable ? g_debug_patch.Modify() : g_debug_patch.Restore();
    if (!ok) set_error(enable ? "Modify failed" : "Restore failed");
    return g_debug_patch.get_CurrBytes() == g_debug_patch.get_PatchBytes();   // real state
}
```

Notes:

- `RTLD_NOLOAD` only finds a library that is already loaded, so this never loads code as a side
  effect of a panel action.
- The bytes are architecture-specific. Define them per ABI or report the feature as unsupported
  on the others, as above.
- Prefer exported symbols over hard-coded offsets. Offsets break with every rebuild of the library.

## Before you ship

- Gate hooks and patches behind your debug build type unless they are a deliberate product
  feature: `if (BuildConfig.DEBUG) native.toggle(...)`.
- Only hook or patch code you have the right to modify. Third-party SDK licenses often forbid it,
  and app store policies restrict apps that change other apps.
- Restore patches and remove hooks when the service stops (`OverlayHostService.onDestroy`, or a
  `sdk.observePresentation` listener), unless leaving them in place is intended.
- A hook that crashes takes the whole app down, including the panel. Test on every ABI and
  Android version you support.
