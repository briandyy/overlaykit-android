#include <jni.h>

#include "bridge_session.h"

#include <cstring>

using engine::Bytes;
using engine::detail::bridge;
using engine::detail::encode;

// Fixed fixture accessors. The only storage they touch is the owned four-byte slot.
extern "C" JNIEXPORT std::int32_t engine_fixture_get_health() noexcept {
    try {
        auto& session = bridge();
        std::lock_guard<std::mutex> lock(session.mutex);
        std::int32_t value;
        Bytes bytes(sizeof value);
        if (!session.memory.read(0, bytes)) return -1;
        std::memcpy(&value, bytes.data(), sizeof value);
        return value;
    } catch (...) {
        return -1;
    }
}

extern "C" JNIEXPORT bool engine_fixture_set_health(std::int32_t value) noexcept {
    try {
        if (value < 0 || value > 100) return false;
        auto& session = bridge();
        std::lock_guard<std::mutex> lock(session.mutex);
        return !session.patches.hasActive() && session.memory.write(0, encode(value));
    } catch (...) {
        return false;
    }
}
