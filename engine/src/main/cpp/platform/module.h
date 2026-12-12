#pragma once

#include <cstdint>
#include <optional>
#include <string_view>

namespace engine {
struct ModuleInfo {
    std::uintptr_t loadBias;
    std::uintptr_t base;
    std::uintptr_t size;
};

std::optional<ModuleInfo> findModule(std::string_view filename);
}
