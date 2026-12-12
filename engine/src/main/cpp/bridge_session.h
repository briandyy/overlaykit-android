#pragma once

#include "core/operations.h"

#include <mutex>

namespace engine::detail {
class Bridge {
public:
    explicit Bridge(IMemory& memory) : memory(memory), patches(memory) {}
    IMemory& memory;
    Patches patches;
    std::mutex mutex;
};

Bytes encode(std::int32_t value);
Bridge& bridge();
}
