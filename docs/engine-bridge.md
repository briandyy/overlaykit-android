# Engine JNI bridge

The bridge selects its backend at compile time. The Linux JNI harness builds
with `ENGINE_TEST_BACKEND` and injects an owned BufferMemory. In that build,
`address` is a checked byte offset inside the buffer. Its patch operations
are serialized and patch IDs are case-sensitive.

Android builds omit that flag. LiveMemory is a forward declaration with no
implementation, so Android has no patch session. For nonempty IDs the patch,
revert and state calls return `unavailable`. The read-only module query and
status names remain available. No build accepts an absolute patch address.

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
library cannot load. Code 10 covers contained JNI or native failures.

## Test target

`:test-target` is a local Android app and is outside the publishing commands.
At launch its health ticks down while the activity is visible. Grant overlay
permission from the panel button, then tap it again. The app loads its own
`libtarget.so`, which owns the health value and has no engine dependency.

God Mode validates the expected health, saves it, sets health to 100 and
pauses the tick. Turning God Mode off validates the current health and
restores the saved value. Set health compares the expected value before
writing and is blocked while God Mode is active. These typed operations act
on the named fixture slot. The fixture provides no address accessor.

Run `bash scripts/engine-jni-test.sh` on Linux with a JDK and a C++17 compiler.
It loads both native libraries independently and verifies buffer patching,
typed fixture changes, ticking, rollback and independence of the two stores.
The Android APK build is a separate check.
