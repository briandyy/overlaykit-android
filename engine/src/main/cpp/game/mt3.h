#pragma once

#include <string_view>

namespace engine::game {

// A handler runs inside a hook installed at the target function. It receives
// the same first argument the original did, so `self` is the GamePlayCore.
using Handler = void (*)(void* self);

// Returns nullptr for an unknown name. Names are matched exactly and are used
// as the hook `mode` value in the profile.
Handler handlerByName(std::string_view name);

// Plays the song by itself: walks the active tile list and hits every tile the
// game itself would accept, on the frame it becomes acceptable.
void mt3Autopilot(void* self);

}  // namespace engine::game
