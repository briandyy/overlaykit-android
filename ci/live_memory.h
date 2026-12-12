#pragma once

#include "../core/memory.h"

namespace engine {

class LiveMemory final : public IMemory {
public:
    std::size_t size() const noexcept override;
    bool read(std::size_t address, Bytes& destination) const noexcept override;
    bool write(std::size_t address, const Bytes& source) noexcept override;
};

}  // namespace engine
