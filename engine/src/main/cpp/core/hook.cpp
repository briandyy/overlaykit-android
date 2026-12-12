#include "hook.h"

namespace engine {

std::optional<HookMode> parseHookMode(std::string_view name) {
    if (name == "count") return HookMode::count;
    if (name == "return") return HookMode::force_return;
    if (name == "block") return HookMode::block;
    return {};
}

const char* hookModeName(HookMode mode) {
    switch (mode) {
        case HookMode::count: return "count";
        case HookMode::force_return: return "return";
        case HookMode::block: return "block";
    }
    return "count";
}

bool validHookWidth(std::uint8_t width) { return width == 1 || width == 4 || width == 8; }

std::uint64_t maskToWidth(std::uint64_t value, std::uint8_t width) {
    switch (width) {
        case 1: return value & 0xFFu;
        case 4: return value & 0xFFFFFFFFu;
        default: return value;
    }
}

HookStatus Hooks::add(const HookSpec& spec) {
    if (spec.id.empty() || spec.module.empty() || spec.rva == 0) return HookStatus::invalid_input;
    if (spec.module.find('/') != std::string::npos) return HookStatus::invalid_input;
    if (!validHookWidth(spec.width)) return HookStatus::invalid_input;
    if (specs_.find(spec.id) != specs_.end()) return HookStatus::duplicate_id;
    HookSpec copy = spec;
    copy.stub = nullptr;
    specs_.emplace(copy.id, copy);
    calls_.emplace(copy.id, 0);
    return HookStatus::ok;
}

HookStatus Hooks::remove(const std::string& id) {
    const auto entry = specs_.find(id);
    if (entry == specs_.end()) return HookStatus::unknown_id;
    if (entry->second.stub != nullptr) stubs_.erase(entry->second.stub);
    specs_.erase(entry);
    calls_.erase(id);
    return HookStatus::ok;
}

HookStatus Hooks::markInstalled(const std::string& id, void* stub) {
    const auto entry = specs_.find(id);
    if (entry == specs_.end()) return HookStatus::unknown_id;
    if (stub == nullptr) return HookStatus::install_failed;
    entry->second.stub = stub;
    stubs_[stub] = id;
    return HookStatus::ok;
}

HookStatus Hooks::markFailed(const std::string& id) {
    const auto entry = specs_.find(id);
    if (entry == specs_.end()) return HookStatus::unknown_id;
    if (entry->second.stub != nullptr) stubs_.erase(entry->second.stub);
    entry->second.stub = nullptr;
    return HookStatus::ok;
}

HookSpec* Hooks::find(const std::string& id) {
    const auto entry = specs_.find(id);
    return entry == specs_.end() ? nullptr : &entry->second;
}

const HookSpec* Hooks::find(const std::string& id) const {
    const auto entry = specs_.find(id);
    return entry == specs_.end() ? nullptr : &entry->second;
}

std::string* Hooks::idOfStub(void* stub) {
    const auto entry = stubs_.find(stub);
    return entry == stubs_.end() ? nullptr : &entry->second;
}

HookSpec* Hooks::byStub(void* stub) {
    std::string* id = idOfStub(stub);
    return id == nullptr ? nullptr : find(*id);
}

void Hooks::noteCall(const std::string& id) {
    const auto entry = calls_.find(id);
    if (entry != calls_.end()) entry->second += 1;
}

long Hooks::calls(const std::string& id) const {
    const auto entry = calls_.find(id);
    return entry == calls_.end() ? -1 : entry->second;
}

void Hooks::resetCalls() {
    for (auto& entry : calls_) entry.second = 0;
}

Hooks& hooks() {
    static Hooks instance;
    return instance;
}

}  // namespace engine
