#include "elf.h"


namespace engine {
namespace {
struct Section {
    std::uint64_t type, offset, size, link, stride;
};
}

std::optional<std::uint64_t> resolveSymbol(const Bytes& elf, std::string_view name) {
    if (name.empty() || elf.size() < 16 || elf[0] != 0x7f || elf[1] != 'E' ||
        elf[2] != 'L' || elf[3] != 'F' || elf[5] != 1 || elf[6] != 1) return {};
    const bool wide = elf[4] == 2;
    if (elf[4] != 1 && !wide) return {};
    if (elf.size() < (wide ? 64u : 52u)) return {};
    // All offsets passed here are checked by the header, section or entry bounds.
    auto read = [&](std::size_t offset, unsigned width) {
        std::uint64_t value = 0;
        for (unsigned i = 0; i < width; ++i) value |= std::uint64_t(elf[offset + i]) << (8 * i);
        return value;
    };
    auto inFile = [&](std::uint64_t offset, std::uint64_t length) {
        return offset <= elf.size() && length <= elf.size() - offset;
    };
    const auto offset = read(wide ? 40 : 32, wide ? 8 : 4);
    const auto stride = read(wide ? 58 : 46, 2);
    const auto count = read(wide ? 60 : 48, 2);
    if (count == 0 || stride < (wide ? 64u : 40u) || !inFile(offset, stride * count)) return {};
    auto section = [&](std::uint64_t index) {
        const auto p = static_cast<std::size_t>(offset + index * stride);
        return Section{read(p + 4, 4), read(p + (wide ? 24 : 16), wide ? 8 : 4),
                       read(p + (wide ? 32 : 20), wide ? 8 : 4),
                       read(p + (wide ? 40 : 24), 4),
                       read(p + (wide ? 56 : 36), wide ? 8 : 4)};
    };

    for (std::uint64_t i = 0; i < count; ++i) {
        const auto table = section(i);
        if (table.type != 2 && table.type != 11) continue; // SHT_SYMTAB and SHT_DYNSYM
        if (table.link >= count || table.stride < (wide ? 24u : 16u) ||
            !inFile(table.offset, table.size)) continue;
        const auto strings = section(table.link);
        if (strings.type != 3 || !inFile(strings.offset, strings.size)) continue;
        for (std::uint64_t entry = 0; entry < table.size / table.stride; ++entry) {
            const auto p = static_cast<std::size_t>(table.offset + entry * table.stride);
            const auto index = read(p, 4);
            if (read(p + (wide ? 6 : 14), 2) == 0 || index >= strings.size ||
                name.size() >= strings.size - index) continue;
            const auto start = static_cast<std::size_t>(strings.offset + index);
            if (elf[start + name.size()] == 0 &&
                std::string_view(reinterpret_cast<const char*>(elf.data() + start), name.size()) == name)
                return read(p + (wide ? 8 : 4), wide ? 8 : 4);
        }
    }
    return {};
}
}
