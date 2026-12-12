#pragma once

#include <cstddef>
#include <cstdint>
#include <map>
#include <optional>
#include <string>
#include <string_view>

namespace engine {

// Every mode skips the original function. None of them needs to forward the
// caller's registers, which keeps one handler usable for any signature.
enum class HookMode {
    count,          // count calls, return 0
    force_return,   // count calls, return the configured value
    block,          // count calls, return 0 without touching the value
};

enum class HookStatus {
    ok, invalid_input, duplicate_id, unknown_id, unavailable, install_failed,
};

struct HookSpec {
    std::string id;
    std::string module;
    std::uintptr_t rva = 0;
    HookMode mode = HookMode::count;
    std::uint64_t value = 0;
    std::uint8_t width = 8;
    void* stub = nullptr;
};

std::optional<HookMode> parseHookMode(std::string_view name);
const char* hookModeName(HookMode mode);
bool validHookWidth(std::uint8_t width);

// Truncates a return value to the declared width so a bool hook cannot leak
// into the upper bits of x0.
std::uint64_t maskToWidth(std::uint64_t value, std::uint8_t width);

class Hooks {
public:
    HookStatus add(const HookSpec& spec);
    HookStatus remove(const std::string& id);
    HookStatus markInstalled(const std::string& id, void* stub);
    HookStatus markFailed(const std::string& id);

    HookSpec* find(const std::string& id);
    const HookSpec* find(const std::string& id) const;
    HookSpec* byStub(void* stub);
    std::string* idOfStub(void* stub);

    void noteCall(const std::string& id);
    long calls(const std::string& id) const;
    void resetCalls();
    std::size_t size() const noexcept { return specs_.size(); }

private:
    std::map<std::string, HookSpec> specs_;
    std::map<void*, std::string> stubs_;
    std::map<std::string, long> calls_;
};

Hooks& hooks();

}  // namespace engine
