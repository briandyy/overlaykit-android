#include "live_memory.h"

#include <sys/mman.h>
#include <unistd.h>

#include <cstdio>
#include <cstring>
#include <limits>

namespace engine {
namespace {

constexpr std::size_t kAddressSpace = (std::numeric_limits<std::size_t>::max)();

bool mappingAllows(std::uintptr_t address, std::size_t length, bool needWrite) {
    if (length == 0 || address > kAddressSpace - length) return false;
    const std::uintptr_t end = address + length;
    // Bionic rejects the glibc "e" flag, so the mode is plain "r".
    std::FILE* maps = std::fopen("/proc/self/maps", "r");
    if (!maps) return true;
    char line[512];
    bool allowed = false;
    while (std::fgets(line, sizeof line, maps)) {
        unsigned long long begin = 0, finish = 0;
        char perms[8] = {0};
        if (std::sscanf(line, "%llx-%llx %7s", &begin, &finish, perms) != 3) continue;
        if (address >= begin && end <= finish) {
            allowed = !needWrite || perms[1] == 'w';
            break;
        }
    }
    std::fclose(maps);
    return allowed;
}

bool relaxPage(void* address, std::size_t length) {
    const std::size_t page = static_cast<std::size_t>(sysconf(_SC_PAGESIZE));
    const std::uintptr_t raw = reinterpret_cast<std::uintptr_t>(address);
    const std::uintptr_t begin = raw & ~(page - 1);
    const std::uintptr_t end = (raw + length + page - 1) & ~(page - 1);
    const std::size_t span = end - begin;
    if (::mprotect(reinterpret_cast<void*>(begin), span, PROT_READ | PROT_WRITE) == 0) {
        return true;
    }
    // W^X policies reject PROT_EXEC on data pages; this is the code target fallback.
    return ::mprotect(reinterpret_cast<void*>(begin), span,
                      PROT_READ | PROT_WRITE | PROT_EXEC) == 0;
}

}  // namespace

std::size_t LiveMemory::size() const noexcept { return kAddressSpace; }

bool LiveMemory::read(std::size_t address, Bytes& destination) const noexcept {
    if (destination.empty()) return false;
    if (!mappingAllows(address, destination.size(), false)) return false;
    std::memcpy(destination.data(), reinterpret_cast<void*>(address), destination.size());
    return true;
}

bool LiveMemory::write(std::size_t address, const Bytes& source) noexcept {
    if (source.empty()) return false;
    void* target = reinterpret_cast<void*>(address);
    if (!mappingAllows(address, source.size(), false)) return false;
    if (!relaxPage(target, source.size())) return false;
    std::memcpy(target, source.data(), source.size());
    __builtin___clear_cache(static_cast<char*>(target),
                            static_cast<char*>(target) + source.size());
    return true;
}

}  // namespace engine
