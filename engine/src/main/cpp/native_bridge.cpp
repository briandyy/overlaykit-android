#include <jni.h>

#include "core/operations.h"
#include "platform/module.h"

#include <cstring>
#include <limits>
#include <mutex>
#include <optional>
#include <string>

namespace {
using engine::Bytes;
using engine::PatchStatus;

constexpr jint internalError = 10;

class Bridge {
public:
    explicit Bridge(engine::IMemory& memory) : memory(memory), patches(memory) {}
    engine::IMemory& memory;
    engine::Patches patches;
    std::mutex mutex;
};

Bytes encode(std::int32_t value) {
    Bytes bytes(sizeof value);
    std::memcpy(bytes.data(), &value, sizeof value);
    return bytes;
}

Bridge& bridge() {
    static engine::BufferMemory memory(encode(100));
    static Bridge session(memory);
    return session;
}

template<class T, class F>
T guarded(JNIEnv* env, T fallback, F action) noexcept {
    try {
        T value = action();
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return fallback;
        }
        return value;
    } catch (...) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return fallback;
    }
}

std::optional<std::string> string(JNIEnv* env, jstring input) {
    if (!input) return {};
    const char* chars = env->GetStringUTFChars(input, nullptr);
    if (!chars) return {};
    struct Release {
        JNIEnv* env;
        jstring input;
        const char* chars;
        ~Release() { env->ReleaseStringUTFChars(input, chars); }
    } release{env, input, chars};
    return std::string(chars);
}

jint code(PatchStatus status) { return static_cast<jint>(status); }

template<class F>
jint withId(JNIEnv* env, jstring input, F action) noexcept {
    return guarded(env, internalError, [&] {
        auto id = string(env, input);
        if (!id || id->empty()) return code(PatchStatus::invalid_input);
        auto& session = bridge();
        std::lock_guard<std::mutex> lock(session.mutex);
        return code(action(session, *id));
    });
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_overlaykit_engine_NativeEngine_moduleBaseNative(JNIEnv* env, jclass, jstring name) {
    return guarded(env, jlong{0}, [&]() -> jlong {
        auto input = string(env, name);
        if (!input || input->find('\0') != std::string::npos) return 0;
        auto module = engine::findModule(*input);
        return module ? static_cast<jlong>(module->base) : 0;
    });
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_overlaykit_engine_NativeEngine_patchApplyNative(JNIEnv* env, jclass, jstring id,
                                                        jlong address, jbyteArray expected,
                                                        jbyteArray replacement) {
    return withId(env, id, [&](Bridge& session, const std::string& key) {
        if (!expected || !replacement) return PatchStatus::invalid_input;
        const jsize length = env->GetArrayLength(expected);
        if (length == 0 || length != env->GetArrayLength(replacement))
            return PatchStatus::invalid_input;
        if (address < 0 || static_cast<std::uint64_t>(address) > std::numeric_limits<std::size_t>::max() ||
            !engine::contains(session.memory.size(), static_cast<std::size_t>(address), length))
            return PatchStatus::invalid_range;
        Bytes before(length), after(length);
        env->GetByteArrayRegion(expected, 0, length, reinterpret_cast<jbyte*>(before.data()));
        if (env->ExceptionCheck()) return PatchStatus::read_failed;
        env->GetByteArrayRegion(replacement, 0, length, reinterpret_cast<jbyte*>(after.data()));
        if (env->ExceptionCheck()) return PatchStatus::read_failed;
        return session.patches.apply(key, static_cast<std::size_t>(address), before, after);
    });
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_overlaykit_engine_NativeEngine_patchRevertNative(JNIEnv* env, jclass, jstring id) {
    return withId(env, id, [](Bridge& session, const std::string& key) { return session.patches.revert(key); });
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_overlaykit_engine_NativeEngine_patchStateNative(JNIEnv* env, jclass, jstring id) {
    return withId(env, id, [](Bridge& session, const std::string& key) { return session.patches.state(key); });
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_overlaykit_engine_NativeEngine_statusNameNative(JNIEnv* env, jclass, jint status) {
    static constexpr const char* names[] = {"ok", "invalid_input", "invalid_range", "duplicate_id",
        "overlap", "unknown_id", "mismatch", "read_failed", "write_failed", "unavailable", "internal_error"};
    return guarded(env, static_cast<jstring>(nullptr), [&] {
        const auto count = sizeof names / sizeof *names;
        return env->NewStringUTF(status >= 0 && static_cast<unsigned>(status) < count ?
                                 names[status] : "unknown_status");
    });
}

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
