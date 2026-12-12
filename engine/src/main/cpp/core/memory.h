#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

namespace engine {
using Bytes = std::vector<std::uint8_t>;

class IMemory {
public:
    virtual ~IMemory() = default;
    virtual std::size_t size() const noexcept = 0;
    virtual bool read(std::size_t offset, Bytes& destination) const noexcept = 0;
    // A false result must leave all bytes untouched.
    virtual bool write(std::size_t offset, const Bytes& source) noexcept = 0;
};

class BufferMemory final : public IMemory {
public:
    explicit BufferMemory(Bytes data);
    std::size_t size() const noexcept override;
    bool read(std::size_t offset, Bytes& destination) const noexcept override;
    bool write(std::size_t offset, const Bytes& source) noexcept override;

private:
    Bytes data_;
};

class LiveMemory; // Reserved stub. No live address access or page protection backend.

inline bool contains(std::size_t size, std::size_t offset, std::size_t length) noexcept {
    return offset <= size && length <= size - offset;
}
}
