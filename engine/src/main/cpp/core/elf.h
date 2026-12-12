#pragma once

#include "memory.h"

#include <optional>
#include <string_view>

namespace engine {
// Returns an ELF link-time value, never a process address.
std::optional<std::uint64_t> resolveSymbol(const Bytes& elf, std::string_view name);
}
