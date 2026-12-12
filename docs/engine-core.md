# Engine memory core

The platform-independent core works with owned byte buffers through IMemory.
BufferMemory owns its storage. Its size is fixed and a rejected read or write
leaves the destination or buffer unchanged. All offsets are relative to that
storage. LiveMemory is an incomplete declaration reserved for future design.
There is no live memory backend.

| Function | Contract and boundary |
|---|---|
| IMemory::read and write | Copy bytes within the registered storage. Return false for an invalid range. A backend must leave bytes untouched on write failure. |
| findModule(filename) | Platform adapter returns read-only loader metadata for an exact basename, or an empty result. Base and size describe the aggregate PT_LOAD extent, which may include gaps. |
| resolveSymbol(elf, name) | Parse an explicit ELF byte buffer offline. Supports little-endian ELF32 and ELF64 with ordinary section tables. Returns a link-time value, or an empty result for missing or unsupported data. |
| scanPattern(memory, offset, length, pattern, mask) | Return the first matching offset, not-found, or a validation or read status. Zero mask bits ignore those bits. Pattern and mask lengths must match. |
| Patches::apply(id, offset, expected, replacement) | Compare expected bytes and patch the associated owned memory. Reject out-of-range offsets, duplicate IDs and overlapping active patches. |
| Patches::revert(id) | Restore the original bytes if the replacement still matches. Reject missing IDs or externally changed bytes. |

Callers serialize operations on a buffer and its patch registry. Statuses cover
ordinary input and backend failures. Allocations follow normal C++ exception
semantics. The module and ELF results are diagnostic metadata.

Run `bash scripts/engine-host-test.sh` on Linux with CMake and a C++17 compiler.
The fixture reads the integer supplied by the harness. The 1 to 42 to 1 test
changes an owned data buffer. The read-only test copies fixture data into owned
storage and verifies the original bytes are intact.
