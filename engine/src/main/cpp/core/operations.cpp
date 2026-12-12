#include "operations.h"

#include <utility>

namespace engine {
Match scanPattern(const IMemory& memory, std::size_t offset, std::size_t length,
                  const Bytes& pattern, const Bytes& mask) {
    using Status = Match::Status;
    if (pattern.empty() || pattern.size() != mask.size()) return {Status::invalid_pattern};
    if (!contains(memory.size(), offset, length)) return {Status::invalid_range};
    if (pattern.size() > length) return {Status::not_found};
    Bytes bytes(length);
    if (!memory.read(offset, bytes)) return {Status::read_failed};

    for (std::size_t i = 0; i <= length - pattern.size(); ++i) {
        std::size_t j = 0;
        while (j < pattern.size() && ((bytes[i + j] ^ pattern[j]) & mask[j]) == 0) ++j;
        if (j == pattern.size()) return {Status::found, offset + i};
    }
    return {Status::not_found};
}

PatchStatus Patches::apply(const std::string& id, std::size_t offset,
                           const Bytes& expected, const Bytes& replacement) {
    if (id.empty() || expected.empty() || expected.size() != replacement.size())
        return PatchStatus::invalid_input;
    if (!contains(memory_.size(), offset, expected.size())) return PatchStatus::invalid_range;
    if (entries_.count(id)) return PatchStatus::duplicate_id;
    for (const auto& item : entries_) {
        const auto& entry = item.second;
        if (offset < entry.offset + entry.original.size() && entry.offset < offset + expected.size())
            return PatchStatus::overlap;
    }

    Bytes original(expected.size());
    if (!memory_.read(offset, original)) return PatchStatus::read_failed;
    if (original != expected) return PatchStatus::mismatch;
    auto entry = entries_.emplace(id, Entry{offset, std::move(original), replacement}).first;
    if (!memory_.write(offset, entry->second.replacement)) {
        entries_.erase(entry);
        return PatchStatus::write_failed;
    }
    return PatchStatus::ok;
}

PatchStatus Patches::revert(const std::string& id) {
    auto entry = entries_.find(id);
    if (entry == entries_.end()) return PatchStatus::unknown_id;
    const auto& patch = entry->second;
    if (!contains(memory_.size(), patch.offset, patch.original.size())) return PatchStatus::invalid_range;
    Bytes current(patch.original.size());
    if (!memory_.read(patch.offset, current)) return PatchStatus::read_failed;
    if (current != patch.replacement) return PatchStatus::mismatch;
    if (!memory_.write(patch.offset, patch.original)) return PatchStatus::write_failed;
    entries_.erase(entry);
    return PatchStatus::ok;
}

PatchStatus Patches::state(const std::string& id) const {
    if (id.empty()) return PatchStatus::invalid_input;
    return entries_.count(id) ? PatchStatus::ok : PatchStatus::unknown_id;
}
}
