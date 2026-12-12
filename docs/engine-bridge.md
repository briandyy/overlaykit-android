# Engine JNI bridge

The bridge injects an IMemory instance into a patch session. Its only backend
is BufferMemory, initialized with a native-endian 32-bit health value of 100.
Operations in the session are serialized and patch IDs are case-sensitive.
LiveMemory remains an incomplete declaration.

| Java method | Result |
|---|---|
| nativeModuleBase(name) | The read-only loader base for an exact filename. Returns 0 for missing modules, invalid input or failure. This value cannot be used as a patch offset. |
| nativePatchApply(id, address, expected, replacement) | Applies a verified patch. The address means a byte offset in the owned buffer. Null arrays, empty arrays, unequal lengths and null or empty IDs return invalid_input. |
| nativePatchRevert(id) | Restores the original bytes if the current replacement still matches. Unknown IDs return unknown_id. |
| nativePatchState(id) | Returns ok for a registered patch and unknown_id for an absent ID. Registration does not assert that the current bytes match. |
| nativeStatusName(status) | Returns the stable status name, or unknown_status for an unrecognized integer. Returns unavailable if the native library failed to load. |

| Code | Name |
|---:|---|
| 0 | ok |
| 1 | invalid_input |
| 2 | invalid_range |
| 3 | duplicate_id |
| 4 | overlap |
| 5 | unknown_id |
| 6 | mismatch |
| 7 | read_failed |
| 8 | write_failed |
| 9 | unavailable |
| 10 | internal_error |

Codes 0 through 8 follow core PatchStatus. The Java wrapper returns 9 when the
library cannot load. Code 10 covers contained JNI or native failures. Code 11 is
a failed hook install.

## Hooks

`nativeHookInstall(id, module, rva, mode, value, width)` hooks `module` at `rva`
and returns a status code. The address is the module base plus the same `rva`
number an IL2CPP dumper prints, so a stripped library works without symbols.

Every mode skips the original function, which means one handler serves any
signature and the caller's registers never need forwarding.

| mode | Effect |
|---|---|
| `count` | counts calls, returns 0 |
| `return` | counts calls, returns `value` |
| `block` | counts calls, returns 0 and ignores `value` |

`width` is 1, 4 or 8 and truncates the returned value; use 1 for booleans and 4
for an `int` return. Only integer returns are forced. A float or double return
still gets a clean 0 in `x0` but not a meaningful value.

`nativeHookRemove(id)` unhooks and forgets the entry. `nativeHookCount(id)`
returns the call count, or -1 for an unknown id. `nativeHookReset()` zeroes every
counter. `nativeHookAvailable()` is false on x86 and when the library is missing.

Hooks live in the engine process only. They are gone after the process dies and
are not persisted anywhere.

## Test target

`:test-target` is a local Android app and is outside the publishing commands.
At launch its health ticks down while the activity is visible. Grant the overlay
permission from the panel button, then tap the button again. God Mode applies
a patch to 100 and pauses the tick. Turning it off restores the prior value.
Set health applies a checked patch and stores the value as the new fixture
baseline. Set health is blocked by overlap while God Mode is active.

The Android engine debug build enables `ENGINE_FIXTURE_ACCESSORS`. The harness
compiles the same accessor file explicitly. Engine release builds omit that file,
and the release verifier rejects fixture symbols.

The test target's fixed exports forward to the same owned health slot in the
engine. `target_health_address()` returns logical offset 0. The Java fixture setter reports
whether the fixture accepted the value. The fixture does not dereference any
address supplied by the UI.

Run `bash scripts/engine-jni-test.sh` on Linux with a JDK and a C++17 compiler.
It loads the JNI bridge and fixture through the JVM and checks the actual
buffer values. The Android APK build is a separate check.
