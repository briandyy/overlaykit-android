#include "memory.h"

#include <algorithm>
#include <utility>

namespace engine {
BufferMemory::BufferMemory(Bytes data) : data_(std::move(data)) {}

std::size_t BufferMemory::size() const noexcept {
    return data_.size();
}

bool BufferMemory::read(std::size_t offset, Bytes& destination) const noexcept {
    if (!contains(size(), offset, destination.size())) return false;
    std::copy_n(data_.begin() + offset, destination.size(), destination.begin());
    return true;
}

bool BufferMemory::write(std::size_t offset, const Bytes& source) noexcept {
    if (!contains(size(), offset, source.size())) return false;
    std::copy(source.begin(), source.end(), data_.begin() + offset);
    return true;
}
}
