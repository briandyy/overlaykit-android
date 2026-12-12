#pragma once

namespace engine {

bool hookAvailable() noexcept;
bool hookInstall() noexcept;
long hookCount() noexcept;
void hookReset() noexcept;
bool hookRemove() noexcept;

}  // namespace engine
