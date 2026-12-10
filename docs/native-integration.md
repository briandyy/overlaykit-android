# Native code and hooking libraries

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
| A prebuilt library calls a function in another library (`open`, `malloc`, a vendor API) and you want to wrap those calls | A PLT hook: [ByteHook](#option-d-bytehook) |
| You want to wrap a function's own body, including internal calls | An inline hook: [ShadowHook](#option-a-shadowhook), or [Frida Gum](#option-e-frida-gum) |
| You need to flip a few bytes in a prebuilt library you are allowed to modify | A memory patch: [KittyMemory](#option-c-kittymemory) or [Frida Gum](#option-e-frida-gum) |
| The code you want to wrap is Java or Kotlin, in a library you bundle | An ART method hook: [LSPlant](#option-f-lsplant) |

## The libraries at a glance

Checked in December 2026. "Last commit" is the newest commit on the default branch.

| Library | What it hooks | ABIs | Android | Package | License | Last commit |
|---|---|---|---|---|---|---|
| ShadowHook 2.0.1 | Native functions, inline | arm, arm64 | 4.1 to 17 | Maven + Prefab | MIT | Nov 2026 |
| ByteHook 1.1.2 | Native calls between libraries, PLT/GOT | arm, arm64, x86, x86_64 | 4.1 to 17 | Maven + Prefab | MIT | Jun 2026 |
| Frida Gum 17.31.1 | Native functions, inline; memory scan and patch | arm, arm64, x86, x86_64 | see Frida's release notes | Prebuilt devkit | wxWindows Library Licence 3.1 | Dec 2026 |
| KittyMemory | Memory patch, maps, ELF symbols | see its README | 5.0+ | Source files | MIT | Oct 2026 |
| LSPlant | Java methods in ART | arm, arm64, x86, x86_64, riscv64 | 5.0 to 17 | Maven + Prefab | LGPL 3.0 | Dec 2026 |
| Dobby | Native functions, inline | arm, arm64, x86, x86_64 | not stated | Source | Apache 2.0 | **Mar 2024** |

Dobby has had no commits since March 2024. It is kept below for reference, but prefer ShadowHook
or Frida Gum for new work.

ShadowHook and ByteHook come from the same team at ByteDance and can be used together: ShadowHook
for inline hooks, ByteHook for PLT hooks.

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

## Option B: Dobby (no longer maintained)

Dobby's last commit was in March 2024 and it has many open issues. The section stays for projects
that already use it.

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

## Option D: ByteHook

[ByteHook](https://github.com/bytedance/bhook) is a PLT hook library from the ShadowHook team.
Instead of rewriting a function's code, it changes the address that one library uses to call a
function in another library. That makes it safer than an inline hook, but it only sees calls that
cross a library boundary: if `libvendor.so` calls its own internal function, ByteHook cannot see it.

```kotlin
// app/build.gradle.kts
android { buildFeatures { prefab = true } }
dependencies { implementation("com.bytedance:bytehook:1.1.2") }
```

```cmake
find_package(bytehook REQUIRED CONFIG)
target_link_libraries(engine_bridge bytehook::bytehook log)
```

Initialize from Kotlin once, for example in `Application.onCreate` or before the adapter connects:

```kotlin
com.bytedance.android.bytehook.ByteHook.init()
```

This example counts the files `libvendor.so` opens, and shows the number in a key-value row:

```cpp
#include "bytehook.h"
#include <fcntl.h>
#include <atomic>

static std::atomic<long> g_open_count{0};
static bytehook_stub_t g_open_stub = nullptr;

static int proxy_open(const char* path, int flags, mode_t mode) {
    BYTEHOOK_STACK_SCOPE();                         // required in every proxy
    g_open_count.fetch_add(1);
    return BYTEHOOK_CALL_PREV(proxy_open, path, flags, mode);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_NativeEngine_setOpenCounter(JNIEnv*, jobject, jboolean enable) {
    set_error(nullptr);
    if (enable && g_open_stub == nullptr) {
        // caller: libvendor.so only. callee: any library (nullptr). symbol: open.
        g_open_stub = bytehook_hook_single("libvendor.so", nullptr, "open",
                                           (void*)proxy_open, nullptr, nullptr);
        if (g_open_stub == nullptr) set_error("bytehook_hook_single failed");
    } else if (!enable && g_open_stub != nullptr) {
        if (bytehook_unhook(g_open_stub) == BYTEHOOK_STATUS_CODE_OK) g_open_stub = nullptr;
        else set_error("bytehook_unhook failed");
    }
    return g_open_stub != nullptr;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_NativeEngine_openCount(JNIEnv*, jobject) { return g_open_count.load(); }
```

Notes:

- Always call the original through `BYTEHOOK_CALL_PREV`, and always use `BYTEHOOK_STACK_SCOPE()`
  (or `BYTEHOOK_POP_STACK()` before every return). ByteHook uses them to let several hooks on the
  same function coexist and to stop proxies from calling each other in a loop.
- `bytehook_hook_partial` and `bytehook_hook_all` hook calls from a filtered set of libraries or
  from all of them. Keep the scope as small as possible.
- The hook result is reported asynchronously through the `hooked` callback, which this example
  leaves out. If you need to know exactly when the hook took effect, pass a callback and send a
  snapshot from it.
- To show a live number such as `openCount()` in the panel, poll it from the adapter every second
  or so and call `listener.onExternalChange("open_count", value, null)`, or update a
  `KeyValueHandle` with `setValue`.

## Option E: Frida Gum

[Frida Gum](https://github.com/frida/frida-gum) is the instrumentation engine inside Frida. Used as
a library, it gives you inline hooks (the Interceptor), memory reading, scanning and code patching,
module and symbol lookup, and more, in one package. It is the most complete option here and the
most actively developed, at the cost of size and complexity.

Frida Gum is not on Maven. Each Frida release publishes a "devkit" per ABI: an archive with one
header, `frida-gum.h`, and one static library, `libfrida-gum.a`. Download the archives named
`frida-gum-devkit-<version>-android-<arch>.tar.xz` from the
[Frida releases page](https://github.com/frida/frida/releases) and unpack them as:

```
src/main/cpp/third_party/frida-gum/arm64-v8a/frida-gum.h
src/main/cpp/third_party/frida-gum/arm64-v8a/libfrida-gum.a
src/main/cpp/third_party/frida-gum/armeabi-v7a/...
```

```cmake
set(GUM_DIR ${CMAKE_CURRENT_SOURCE_DIR}/third_party/frida-gum/${ANDROID_ABI})
add_library(frida-gum STATIC IMPORTED)
set_target_properties(frida-gum PROPERTIES IMPORTED_LOCATION ${GUM_DIR}/libfrida-gum.a)

add_library(engine_bridge SHARED engine_bridge.cpp)
target_include_directories(engine_bridge PRIVATE ${GUM_DIR})
target_link_libraries(engine_bridge frida-gum log dl)
```

The gamma override from Option A, written with Gum's Interceptor:

```cpp
#include "frida-gum.h"

static GumInterceptor* g_interceptor = nullptr;
static gpointer g_gamma_target = nullptr;
static get_gamma_t orig_get_gamma_gum = nullptr;

static float gum_proxy_get_gamma(void* ctx) {
    return g_gamma_override.load() ? g_gamma.load() : orig_get_gamma_gum(ctx);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_NativeEngine_init(JNIEnv*, jobject) {
    gum_init_embedded();
    g_interceptor = gum_interceptor_obtain();
    return JNI_TRUE;
}

static bool install_gamma_hook() {
    GumModule* vendor = gum_process_find_module_by_name("libvendor.so");
    if (vendor == nullptr) { set_error("libvendor.so is not loaded"); return false; }
    GumAddress addr = gum_module_find_export_by_name(vendor, "vendor_get_gamma");
    g_object_unref(vendor);
    if (addr == 0) { set_error("vendor_get_gamma not found"); return false; }

    g_gamma_target = GSIZE_TO_POINTER(addr);
    gum_interceptor_begin_transaction(g_interceptor);
    GumReplaceReturn r = gum_interceptor_replace(g_interceptor, g_gamma_target,
        (gpointer)gum_proxy_get_gamma, (gpointer*)&orig_get_gamma_gum, nullptr);
    gum_interceptor_end_transaction(g_interceptor);
    if (r != GUM_REPLACE_OK) { set_error("gum_interceptor_replace failed"); g_gamma_target = nullptr; }
    return r == GUM_REPLACE_OK;
}

static void remove_gamma_hook() {
    if (g_gamma_target == nullptr) return;
    gum_interceptor_revert(g_interceptor, g_gamma_target);
    g_gamma_target = nullptr;
}
```

Gum can also patch code, which covers what KittyMemory does. `gum_memory_patch_code` makes the
page writable, calls your function with a writable view of the address, then restores protection
and flushes the instruction cache:

```cpp
struct PatchBytes { const guint8* data; gsize size; };

static void write_bytes(gpointer mem, gpointer user_data) {
    auto* p = static_cast<PatchBytes*>(user_data);
    memcpy(mem, p->data, p->size);
}

static bool patch(gpointer address, const guint8* bytes, gsize size) {
    PatchBytes p{bytes, size};
    return gum_memory_patch_code(address, size, write_bytes, &p);
}
```

Save the original bytes first (`gum_memory_read` or a plain `memcpy`) so you can restore them,
and confirm the state by comparing the bytes at the address afterwards, as in Option C.

Notes:

- `gum_process_find_module_by_name` returns a module object you own; release it with
  `g_object_unref` as shown.
- The API here matches the 17.31.1 headers. Frida 17 changed several module and symbol functions
  compared with Frida 16, so older examples found online may not compile.
- The static library is large. Expect each ABI of your app to grow by several megabytes.
- Read the wxWindows Library Licence before shipping. It is the LGPL with an extra permission for
  distributing binaries built from it.

## Option F: LSPlant

[LSPlant](https://github.com/LSPosed/LSPlant) hooks **Java methods** in the Android runtime (ART),
not native functions. It is the engine behind LSPosed. Use it when the code whose behavior you want
to wrap is Java or Kotlin inside a library you bundle and cannot change.

LSPlant needs three things from you at startup: an inline hooker, an inline unhooker, and two
symbol resolvers for `libart.so`. The resolvers must find symbols in both `.dynsym` and `.symtab`
(on many devices the `.symtab` of `libart.so` is only available as a compressed copy in
`.gnu_debugdata`), and one of them must match by prefix. The setup below uses:

- **ShadowHook** as the inline hooker and unhooker;
- **[xDL](https://github.com/hexhacking/xDL)** (MIT, maintained by ShadowHook's lead developer) for symbol
  lookup, because it reads `.symtab` including the compressed copy. xDL has no prefix lookup, so a
  small one is added below, using the same approach as LSPlant's own test project.

### Files

```
src/main/cpp/
  CMakeLists.txt
  engine_bridge.cpp      LSPlant setup and JNI functions
  art_symbols.c          prefix lookup on top of xDL
  art_symbols.h
  third_party/xDL/       git submodule: https://github.com/hexhacking/xDL
```

### Gradle

```kotlin
// app/build.gradle.kts
android {
    buildFeatures { prefab = true }
    defaultConfig {
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
        externalNativeBuild {
            // The regular lsplant package links against the shared C++ runtime.
            // Use "org.lsposed.lsplant:lsplant-standalone" instead to avoid libc++_shared.so.
            cmake { arguments += "-DANDROID_STL=c++_shared" }
        }
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
}
dependencies {
    implementation("org.lsposed.lsplant:lsplant:<version>")   // pick a release from Maven Central
    implementation("com.bytedance.android:shadowhook:2.0.1")
}
```

### CMakeLists.txt

```cmake
cmake_minimum_required(VERSION 3.22)
project(engine_bridge C CXX)
set(CMAKE_CXX_STANDARD 20)          # lsplant.hpp uses std::span

set(XDL_DIR ${CMAKE_CURRENT_SOURCE_DIR}/third_party/xDL/xdl/src/main/cpp)

find_package(shadowhook REQUIRED CONFIG)
find_package(lsplant REQUIRED CONFIG)

add_library(engine_bridge SHARED
    engine_bridge.cpp
    art_symbols.c                   # includes xdl.c itself, so xdl.c is not listed here
    ${XDL_DIR}/xdl_iterate.c
    ${XDL_DIR}/xdl_linker.c
    ${XDL_DIR}/xdl_lzma.c
    ${XDL_DIR}/xdl_util.c)
target_include_directories(engine_bridge PRIVATE ${XDL_DIR} ${XDL_DIR}/include)
target_link_libraries(engine_bridge shadowhook::shadowhook lsplant::lsplant log)
```

### art_symbols.h

```c
#pragma once
#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

// Exact lookup in .dynsym, then .symtab (including the compressed .gnu_debugdata copy).
void *art_sym(void *handle, const char *name);

// First .symtab symbol whose name equals `prefix` or starts with it.
void *art_sym_prefix(void *handle, const char *prefix);

#ifdef __cplusplus
}
#endif
```

### art_symbols.c

xDL keeps the loaded symbol table in a private struct. To walk it, this file compiles xDL's
`xdl.c` into itself so its internal types and helpers are visible. That ties the file to xDL's
internals: pin the submodule to a known commit and re-check after updating it. The helpers used
here (`xdl_ensure_symtab_loaded`, `xdl_dsym_is_match`, `xdl_resolve_symbol_address`,
`XDL_SYMTAB_IS_EXPORT_SYM`) exist in xDL's main branch as of December 2026.

```c
#include "art_symbols.h"

#include <string.h>

#include "xdl.c"        // brings in xdl_t and xDL's static helpers
#include "xdl_util.h"   // xdl_util_starts_with

void *art_sym(void *handle, const char *name) {
    void *addr = xdl_sym(handle, name, NULL);        // .dynsym
    if (addr == NULL) addr = xdl_dsym(handle, name, NULL);   // .symtab
    return addr;
}

void *art_sym_prefix(void *handle, const char *prefix) {
    if (handle == NULL || prefix == NULL) return NULL;

    void *exact = xdl_sym(handle, prefix, NULL);
    if (exact != NULL) return exact;

    xdl_t *self = (xdl_t *)handle;
    xdl_ensure_symtab_loaded(self);                  // loads .symtab once, thread safe
    if (self->symtab == NULL) return NULL;

    size_t prefix_len = strlen(prefix);
    for (size_t i = 0; i < self->symtab_cnt; i++) {
        ElfW(Sym) *sym = self->symtab + i;
        if (!XDL_SYMTAB_IS_EXPORT_SYM(sym->st_shndx)) continue;   // skip undefined and special
        if (sym->st_name >= self->strtab_sz) continue;            // corrupt entry
        const char *name = self->strtab + sym->st_name;
        // xdl_dsym_is_match also accepts compiler suffixes such as ".llvm.1234"
        if (!xdl_dsym_is_match(name, prefix, prefix_len) && !xdl_util_starts_with(name, prefix))
            continue;
        return xdl_resolve_symbol_address(self, sym, NULL);
    }
    return NULL;
}
```

### engine_bridge.cpp

```cpp
#include <jni.h>
#include <lsplant.hpp>
#include <mutex>
#include <string>
#include <unordered_map>

#include "shadowhook.h"
#include "xdl.h"
#include "art_symbols.h"

namespace {

std::mutex g_stub_lock;
std::unordered_map<void*, void*> g_stubs;   // hooked address -> ShadowHook stub
void* g_art = nullptr;                      // xDL handle for libart.so, kept open
bool g_lsplant_ready = false;

// LSPlant calls this to hook an ART-internal function. Return the "call original" pointer.
void* inline_hooker(void* target, void* replacement) {
    void* orig = nullptr;
    void* stub = shadowhook_hook_func_addr(target, replacement, &orig);
    if (stub == nullptr) return nullptr;
    std::lock_guard<std::mutex> lock(g_stub_lock);
    g_stubs[target] = stub;
    return orig;
}

// LSPlant passes the address it hooked; ShadowHook needs the stub, hence the map.
bool inline_unhooker(void* target) {
    std::lock_guard<std::mutex> lock(g_stub_lock);
    auto it = g_stubs.find(target);
    if (it == g_stubs.end()) return false;
    if (shadowhook_unhook(it->second) != 0) return false;
    g_stubs.erase(it);
    return true;
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;

    // Failures below leave g_lsplant_ready false. The library still loads, and the
    // adapter reports the Java hooks as unavailable instead of crashing the app.
    if (shadowhook_init(SHADOWHOOK_MODE_UNIQUE, false) != SHADOWHOOK_ERRNO_OK) return JNI_VERSION_1_6;

    g_art = xdl_open("libart.so", XDL_DEFAULT);
    if (g_art == nullptr) return JNI_VERSION_1_6;

    lsplant::InitInfo info{
        .inline_hooker = inline_hooker,
        .inline_unhooker = inline_unhooker,
        .art_symbol_resolver = [](std::string_view name) {
            return art_sym(g_art, std::string(name).c_str());
        },
        .art_symbol_prefix_resolver = [](std::string_view prefix) {
            return art_sym_prefix(g_art, std::string(prefix).c_str());
        },
    };
    g_lsplant_ready = lsplant::Init(env, info);
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_JavaHooks_isReady(JNIEnv*, jclass) {
    return g_lsplant_ready;
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_example_JavaHooks_hook(JNIEnv* env, jclass, jobject target, jobject hooker, jobject callback) {
    return g_lsplant_ready ? lsplant::Hook(env, target, hooker, callback) : nullptr;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_JavaHooks_unhook(JNIEnv* env, jclass, jobject target) {
    return g_lsplant_ready && lsplant::UnHook(env, target);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_JavaHooks_deoptimize(JNIEnv* env, jclass, jobject method) {
    return g_lsplant_ready && lsplant::Deoptimize(env, method);
}
```

Why the details matter:

- `std::string(name).c_str()`: LSPlant passes `std::string_view`, which is not guaranteed to end
  with a null character. xDL expects a C string.
- `g_art` stays open for the life of the process, because LSPlant may resolve symbols later, not
  only inside `Init`.
- LSPlant's documentation says the hooker and resolvers must not call JNI or wait on ART threads.
  Neither ShadowHook nor xDL does.
- Use a `JNIEnv` from `JNI_OnLoad`, as above. LSPlant needs one without hidden API restrictions.

On the Kotlin side, a hooker object holds the backup method and the value from the panel. The
callback must be `public Object name(Object[] args)`; in Kotlin that is
`fun name(args: Array<Any?>): Any?`. For instance methods, `args[0]` is `this`.

```kotlin
object JavaHooks {
    init { System.loadLibrary("engine_bridge") }
    @JvmStatic external fun isReady(): Boolean
    @JvmStatic external fun hook(target: Method, hooker: Any, callback: Method): Method?
    @JvmStatic external fun unhook(target: Method): Boolean
    @JvmStatic external fun deoptimize(method: Method): Boolean
}

class GammaHooker {
    @Volatile var override: Float? = null
    private var backup: Method? = null
    private val target = Class.forName("com.vendor.Renderer").getDeclaredMethod("getGamma")

    fun callback(args: Array<Any?>): Any? {
        override?.let { return it }
        return backup!!.invoke(args[0], *args.copyOfRange(1, args.size))
    }

    fun install(): Boolean {
        val cb = GammaHooker::class.java.getDeclaredMethod("callback", Array<Any?>::class.java)
        backup = JavaHooks.hook(target, this, cb)?.apply { isAccessible = true }
        return backup != null
    }

    fun remove(): Boolean = JavaHooks.unhook(target).also { if (it) backup = null }
}
```

In the adapter, `install()` and `remove()` go behind a toggle and `override` behind a slider,
exactly like the native examples.

Notes:

- ART may inline a short method into its callers, and then the hook is never reached from there.
  Call `JavaHooks.deoptimize(caller)` on those callers.
- Report `JavaHooks.isReady()` as the capability: if it is false, mark the Java hook controls
  `UNAVAILABLE` with a reason instead of letting requests fail one by one.
- Calling the backup after `UnHook` is undefined behavior; clear it as shown.
- LSPlant is LGPL 3.0. Linking it as a shared library from Maven is the usual setup; changes to
  LSPlant itself must be published under the same license.

## Before you ship

- Gate hooks and patches behind your debug build type unless they are a deliberate product
  feature: `if (BuildConfig.DEBUG) native.toggle(...)`.
- Only hook or patch code you have the right to modify. Third-party SDK licenses often forbid it,
  and app store policies restrict apps that change other apps.
- Restore patches and remove hooks when the service stops (`OverlayHostService.onDestroy`, or a
  `sdk.observePresentation` listener), unless leaving them in place is intended.
- A hook that crashes takes the whole app down, including the panel. Test on every ABI and
  Android version you support.
