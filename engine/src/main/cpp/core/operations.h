#pragma once

#include "memory.h"

#include <map>
#include <optional>
#include <string>

namespace engine {
struct Match {
    enum class Status { found, not_found, invalid_range, invalid_pattern, read_failed };
    Status status;
    std::size_t offset = 0;
};

Match scanPattern(const IMemory& memory, std::size_t offset, std::size_t length,
                  const Bytes& pattern, const Bytes& mask);

enum class PatchStatus {
    ok, invalid_input, invalid_range, duplicate_id, overlap, unknown_id,
    mismatch, read_failed, write_failed,
};

class Patches {
public:
    explicit Patches(IMemory& memory) : memory_(memory) {}
    Patches(const Patches&) = delete;
    Patches& operator=(const Patches&) = delete;
    PatchStatus apply(const std::string& id, std::size_t offset,
                      const Bytes& expected, const Bytes& replacement);
    PatchStatus revert(const std::string& id);
    PatchStatus state(const std::string& id) const;
    bool hasActive() const noexcept { return !entries_.empty(); }

private:
    struct Entry {
        std::size_t offset;
        Bytes original;
        Bytes replacement;
    };
    IMemory& memory_;
    std::map<std::string, Entry> entries_;
};
}
