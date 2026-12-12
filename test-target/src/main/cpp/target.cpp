#include <cstdint>
#include <jni.h>
#include <mutex>
#include <optional>

namespace {
static std::int32_t g_health = 100;
std::optional<std::int32_t> savedHealth;
std::mutex healthMutex;

enum Status : jint {
    ok = 0,
    invalidInput = 1,
    alreadyEnabled = 3,
    active = 4,
    notEnabled = 5,
    mismatch = 6,
    internalError = 10,
};

template<class T, class F>
T withHealth(T fallback, F action) noexcept {
    try {
        std::lock_guard<std::mutex> lock(healthMutex);
        return action();
    } catch (...) {
        return fallback;
    }
}

Status setHealth(std::int32_t expected, std::int32_t value) noexcept {
    return withHealth(internalError, [&] {
        if (value < 0 || value > 100) return invalidInput;
        if (savedHealth) return active;
        if (g_health != expected) return mismatch;
        g_health = value;
        return ok;
    });
}

Status setGodMode(bool enabled, std::int32_t expected) noexcept {
    return withHealth(internalError, [&] {
        if (enabled == savedHealth.has_value()) return enabled ? alreadyEnabled : notEnabled;
        if (g_health != expected || (!enabled && g_health != 100)) return mismatch;

        if (enabled) {
            savedHealth = g_health;
            g_health = 100;
        } else {
            g_health = *savedHealth;
            savedHealth.reset();
        }
        return ok;
    });
}
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_overlaykit_target_TargetFixture_readNative(JNIEnv*, jclass) {
    return withHealth(-1, [] { return g_health; });
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_overlaykit_target_TargetFixture_setHealthNative(JNIEnv*, jclass, jint expected, jint value) {
    return setHealth(expected, value);
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_overlaykit_target_TargetFixture_setGodModeNative(JNIEnv*, jclass, jboolean enabled, jint expected) {
    return setGodMode(enabled == JNI_TRUE, expected);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_overlaykit_target_TargetFixture_godEnabledNative(JNIEnv*, jclass) {
    return withHealth(false, [] { return savedHealth.has_value(); });
}

extern "C" JNIEXPORT void JNICALL
Java_dev_overlaykit_target_TargetFixture_tickNative(JNIEnv*, jclass) {
    withHealth(false, [] {
        if (!savedHealth && g_health > 0) --g_health;
        return true;
    });
}
