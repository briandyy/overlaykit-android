#include "hook.h"

#include "platform/module.h"

#include <shadowhook.h>

#include <cstdint>

namespace engine {
namespace {

// ShadowHook passes the stub as the first handler argument. Every mode returns
// without running the original, so the register file of the caller never has to
// be forwarded and one handler covers any signature.
std::uint64_t handler(void* stub) {
    HookSpec* spec = hooks().byStub(stub);
    if (spec == nullptr) return 0;
    hooks().noteCall(spec->id);
    if (spec->mode == HookMode::force_return) return maskToWidth(spec->value, spec->width);
    return 0;
}

}  // namespace

bool hookAvailable() noexcept { return true; }

HookStatus hookInstall(const HookSpec& spec) noexcept {
    const HookStatus registered = hooks().add(spec);
    if (registered != HookStatus::ok) return registered;

    const auto module = findModule(spec.module);
    if (!module) {
        hooks().remove(spec.id);
        return HookStatus::unavailable;
    }

    const auto target = module->base + spec.rva;
    void* stub = shadowhook_hook_sym_addr(reinterpret_cast<void*>(target),
                                          reinterpret_cast<void*>(&handler), nullptr);
    if (stub == nullptr) {
        hooks().remove(spec.id);
        return HookStatus::install_failed;
    }
    hooks().markInstalled(spec.id, stub);
    return HookStatus::ok;
}

HookStatus hookRemove(const std::string& id) noexcept {
    HookSpec* spec = hooks().find(id);
    if (spec == nullptr) return HookStatus::unknown_id;
    if (spec->stub != nullptr) {
        if (shadowhook_unhook(spec->stub) != 0) return HookStatus::install_failed;
    }
    return hooks().remove(id);
}

long hookCount(const std::string& id) noexcept { return hooks().calls(id); }

void hookReset() noexcept { hooks().resetCalls(); }

std::size_t hookInstalledCount() noexcept { return hooks().size(); }

}  // namespace engine
