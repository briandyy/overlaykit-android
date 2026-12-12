#include "module.h"

#include <algorithm>
#include <limits>
#include <link.h>

namespace engine {
std::optional<ModuleInfo> findModule(std::string_view filename) {
    if (filename.empty() || filename.find('/') != std::string_view::npos) return {};
    struct Search {
        std::string_view filename;
        std::optional<ModuleInfo> result;
    } search{filename, {}};
    dl_iterate_phdr([](dl_phdr_info* info, std::size_t, void* data) {
        auto& query = *static_cast<Search*>(data);
        std::string_view path(info->dlpi_name ? info->dlpi_name : "");
        if (path.substr(path.find_last_of('/') + 1) != query.filename) return 0;
        constexpr auto max = std::numeric_limits<std::uintptr_t>::max();
        std::uintptr_t low = max, high = 0;
        for (unsigned i = 0; i < info->dlpi_phnum; ++i) {
            const auto& segment = info->dlpi_phdr[i];
            if (segment.p_type != PT_LOAD || segment.p_memsz == 0) continue;
            if (segment.p_vaddr > max - info->dlpi_addr) return 0;
            const auto start = info->dlpi_addr + segment.p_vaddr;
            if (segment.p_memsz > max - start) return 0;
            low = std::min(low, static_cast<std::uintptr_t>(start));
            high = std::max(high, static_cast<std::uintptr_t>(start + segment.p_memsz));
        }
        if (low < high) query.result = ModuleInfo{info->dlpi_addr, low, high - low};
        return query.result ? 1 : 0;
    }, &search);
    return search.result;
}
}
