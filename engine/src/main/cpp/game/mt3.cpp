#include "game/mt3.h"

#include "platform/module.h"

#include <cstdint>
#include <string_view>

namespace engine::game {
namespace {

struct Vec3 {
    float x;
    float y;
    float z;
};

using PositionFn = Vec3 (*)(void*);
using JudgeFn = bool (*)(void*, void*, Vec3);
using HitFn = void (*)(void*, Vec3, bool);

constexpr const char* kModule = "libil2cpp.so";

// Field offsets and method RVAs come from the Il2CppDumper output of build
// 13.122.005. They are relative to libil2cpp.so, which is not stripped of
// offsets even though it has no dynamic symbols.
constexpr std::uintptr_t kPerfectLine = 0x150;
constexpr std::uintptr_t kActiveTiles = 0x1B0;
constexpr std::uintptr_t kIsPlaying = 0x210;
constexpr std::uintptr_t kTileTrans = 0x50;
constexpr std::uintptr_t kTileIsHit = 0x90;
constexpr std::uintptr_t kTileShield = 0x91;

constexpr std::uintptr_t kRvaGetPosition = 0x309D398;  // Transform.get_position
constexpr std::uintptr_t kRvaJudge = 0x18D5480;        // GamePlayCore.ShouldBeCountAsHit
constexpr std::uintptr_t kRvaHit = 0x1C266CC;          // TileBase.Hit

// Il2Cpp List<T>: _items at 0x10, _size at 0x18. Il2Cpp array data starts at 0x20.
constexpr std::uintptr_t kListItems = 0x10;
constexpr std::uintptr_t kListSize = 0x18;
constexpr std::uintptr_t kArrayData = 0x20;
constexpr int kMaxTiles = 256;

std::uintptr_t base() {
    static std::uintptr_t cached = 0;
    if (cached == 0) {
        const auto module = findModule(kModule);
        if (module) cached = module->base;
    }
    return cached;
}

}  // namespace

void mt3Autopilot(void* self) {
    if (self == nullptr) return;
    const std::uintptr_t module = base();
    if (module == 0) return;

    if (*reinterpret_cast<bool*>(static_cast<char*>(self) + kIsPlaying) == false) return;

    auto* line = *reinterpret_cast<void**>(static_cast<char*>(self) + kPerfectLine);
    auto* list = *reinterpret_cast<void**>(static_cast<char*>(self) + kActiveTiles);
    if (line == nullptr || list == nullptr) return;

    auto* items = *reinterpret_cast<void**>(static_cast<char*>(list) + kListItems);
    if (items == nullptr) return;

    int size = *reinterpret_cast<int*>(static_cast<char*>(list) + kListSize);
    if (size <= 0 || size > kMaxTiles) return;

    const auto position = reinterpret_cast<PositionFn>(module + kRvaGetPosition);
    const auto judge = reinterpret_cast<JudgeFn>(module + kRvaJudge);
    const auto hit = reinterpret_cast<HitFn>(module + kRvaHit);

    // Backwards: Hit can remove entries from the list while we walk it.
    for (int index = size - 1; index >= 0; --index) {
        auto* tile = *reinterpret_cast<void**>(static_cast<char*>(items) + kArrayData + index * 8);
        if (tile == nullptr) continue;
        if (*reinterpret_cast<bool*>(static_cast<char*>(tile) + kTileIsHit)) continue;
        if (*reinterpret_cast<bool*>(static_cast<char*>(tile) + kTileShield)) continue;

        auto* trans = *reinterpret_cast<void**>(static_cast<char*>(tile) + kTileTrans);
        if (trans == nullptr) continue;

        // The tile's own centre makes the hitbox test trivially true, so the
        // judge is left deciding the timing: is the tile on the perfect line yet.
        const Vec3 point = position(trans);
        if (!judge(self, tile, point)) continue;
        hit(tile, point, true);
    }
}

Handler handlerByName(std::string_view name) {
    if (name == "mt3_autopilot") return &mt3Autopilot;
    return nullptr;
}

}  // namespace engine::game
