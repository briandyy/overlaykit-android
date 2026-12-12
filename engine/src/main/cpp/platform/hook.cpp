#include "hook.h"

#include <shadowhook.h>

#include <atomic>
#include <cstdio>

namespace engine {
namespace {

struct HookState {
    std::atomic<long> count{0};
    void* stub = nullptr;
    bool installed = false;
};

HookState& state() {
    static HookState instance;
    return instance;
}

using FopenFn = std::FILE* (*)(const char*, const char*);
FopenFn g_original = nullptr;

std::FILE* hookFopen(const char* path, const char* mode) {
    state().count.fetch_add(1, std::memory_order_relaxed);
    if (g_original != nullptr) return g_original(path, mode);
    return nullptr;
}

}  // namespace

bool hookAvailable() noexcept { return true; }

bool hookInstall() noexcept {
    if (state().installed) return true;
    void* stub = shadowhook_hook_sym_name(
        "libc.so", "fopen", reinterpret_cast<void*>(&hookFopen),
        reinterpret_cast<void**>(&g_original));
    if (stub == nullptr) return false;
    state().stub = stub;
    state().installed = true;
    return true;
}

long hookCount() noexcept { return state().count.load(std::memory_order_relaxed); }

void hookReset() noexcept { state().count.store(0, std::memory_order_relaxed); }

bool hookRemove() noexcept {
    if (!state().installed || state().stub == nullptr) return false;
    const int result = shadowhook_unhook(state().stub);
    if (result != 0) return false;
    state().stub = nullptr;
    state().installed = false;
    g_original = nullptr;
    return true;
}

}  // namespace engine
