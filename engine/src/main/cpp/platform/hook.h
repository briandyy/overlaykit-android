#pragma once

#include "core/hook.h"

#include <cstddef>
#include <string>

namespace engine {

bool hookAvailable() noexcept;

// Registers and installs in one step. A failed install leaves no entry behind.
HookStatus hookInstall(const HookSpec& spec) noexcept;

// Unhooks and forgets the entry. Unknown ids report unknown_id.
HookStatus hookRemove(const std::string& id) noexcept;

long hookCount(const std::string& id) noexcept;
void hookReset() noexcept;
std::size_t hookInstalledCount() noexcept;

}  // namespace engine
