#include "core/elf.h"
#include "core/operations.h"
#include "platform/module.h"

#include <algorithm>
#include <cstring>
#include <dlfcn.h>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>
#include <limits>

using namespace engine;

static Bytes encode(std::int32_t value) {
    Bytes bytes(sizeof value);
    std::memcpy(bytes.data(), &value, sizeof value);
    return bytes;
}

int main(int argc, char** argv) {
    if (argc != 2) return 2;
    void* fixture = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
    if (!fixture) {
        std::cerr << dlerror() << '\n';
        return 2;
    }
    std::ifstream input(argv[1], std::ios::binary);
    Bytes elf((std::istreambuf_iterator<char>(input)), {});
    auto call = reinterpret_cast<int (*)(const std::int32_t*)>(dlsym(fixture, "fixture_call"));
    const auto* value = static_cast<const std::int32_t*>(dlsym(fixture, "fixture_value"));
    const auto* marker = static_cast<const std::uint8_t*>(dlsym(fixture, "fixture_marker"));
    if (!call || !value || !marker || elf.empty()) {
        std::cerr << "Cannot load the owned fixture\n";
        dlclose(fixture);
        return 2;
    }

    int failures = 0;
    auto test = [&](const char* name, bool passed) {
        std::cout << (passed ? "PASS " : "FAIL ") << name << '\n';
        failures += !passed;
    };
    auto result = [&](const IMemory& memory) {
        Bytes bytes(sizeof(std::int32_t));
        if (!memory.read(0, bytes)) return -1;
        std::int32_t number;
        std::memcpy(&number, bytes.data(), sizeof number);
        return call(&number);
    };

    Dl_info reference{};
    auto module = findModule(std::filesystem::path(argv[1]).filename().string());
    test("module base matches loader metadata",
         module && dladdr(value, &reference) && module->base == reinterpret_cast<std::uintptr_t>(reference.dli_fbase) &&
         module->size > 0 && !findModule("missing-engine-fixture.so"));

    const auto hidden = resolveSymbol(elf, "fixture_result");
    test("offline ELF resolves hidden fixture symbol",
         hidden && *hidden != 0 && dlsym(fixture, "fixture_result") == nullptr &&
         resolveSymbol(elf, "fixture_call") && !resolveSymbol(elf, "fixture_absent") &&
         !resolveSymbol(Bytes{0x7f, 'E', 'L', 'F'}, "fixture_result"));

    const Bytes pattern{0xd1, 0x46, 0xc8, 0xa3, 0x62, 0xfb, 0x1c, 0xe7};
    const Bytes mask(pattern.size(), 0xff);
    BufferMemory file(elf);
    const auto match = scanPattern(file, 0, file.size(), pattern, mask);
    Bytes wrong = pattern;
    wrong[2] ^= 0x80;
    test("scan finds marker and rejects incorrect pattern",
         match.status == Match::Status::found &&
         scanPattern(file, 0, file.size(), wrong, mask).status == Match::Status::not_found);

    BufferMemory state(encode(*value));
    Patches patches(state);
    test("buffer patch changes result from 1 to 42",
         result(state) == 1 && patches.apply("demo", 0, encode(1), encode(42)) == PatchStatus::ok &&
         result(state) == 42);

    BufferMemory untouched(encode(*value));
    Patches rejected(untouched);
    test("expected-byte mismatch leaves result at 1",
         rejected.apply("reject", 0, encode(2), encode(42)) == PatchStatus::mismatch &&
         result(untouched) == 1 && rejected.revert("reject") == PatchStatus::unknown_id);
    test("rollback restores result to 1",
         patches.revert("demo") == PatchStatus::ok && result(state) == 1 &&
         patches.revert("demo") == PatchStatus::unknown_id);

    BufferMemory copy(Bytes(marker, marker + pattern.size()));
    Patches copyPatches(copy);
    Bytes snapshot(pattern.size());
    test("read-only fixture data can be copied and patched as owned data",
         copyPatches.apply("copy", 0, pattern, wrong) == PatchStatus::ok &&
         copy.read(0, snapshot) && snapshot == wrong &&
         std::equal(pattern.begin(), pattern.end(), marker));

    const auto huge = std::numeric_limits<std::size_t>::max();
    test("out-of-range and overflowing offsets are rejected",
         patches.apply("bad", huge, encode(1), encode(42)) == PatchStatus::invalid_range &&
         !state.write(state.size(), encode(42)) && !state.read(huge, snapshot) &&
         scanPattern(file, huge, 1, pattern, mask).status == Match::Status::invalid_range &&
         result(state) == 1);

    Bytes wildcard = mask;
    wildcard[2] = 0;
    const auto masked = scanPattern(file, match.offset, pattern.size(), wrong, wildcard);
    test("wildcard mask matches the ignored byte",
         masked.status == Match::Status::found && masked.offset == match.offset);

    dlclose(fixture);
    return failures != 0;
}
