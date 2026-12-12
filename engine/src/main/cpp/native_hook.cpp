#include <jni.h>

#include "core/hook.h"
#include "platform/hook.h"

#include <cstdint>
#include <string>

namespace {

std::string toStd(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

jint codeOf(engine::HookStatus status) {
    switch (status) {
        case engine::HookStatus::ok: return 0;
        case engine::HookStatus::invalid_input: return 1;
        case engine::HookStatus::duplicate_id: return 3;
        case engine::HookStatus::unknown_id: return 5;
        case engine::HookStatus::unavailable: return 9;
        case engine::HookStatus::install_failed: return 11;
    }
    return 10;
}

}  // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_overlaykit_engine_NativeEngine_hookAvailableNative(JNIEnv*, jclass) {
    return engine::hookAvailable() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_overlaykit_engine_NativeEngine_hookInstallNative(JNIEnv* env, jclass, jstring id,
                                                          jstring module, jlong rva, jstring mode,
                                                          jlong value, jint width) {
    if (!engine::hookAvailable()) return 9;
    const std::string key = toStd(env, id);
    const std::string lib = toStd(env, module);
    const auto parsed = engine::parseHookMode(toStd(env, mode));
    if (key.empty() || lib.empty() || !parsed) return 1;
    if (width != 1 && width != 4 && width != 8) return 1;
    if (rva <= 0) return 1;

    engine::HookSpec spec;
    spec.id = key;
    spec.module = lib;
    spec.rva = static_cast<std::uintptr_t>(rva);
    spec.mode = *parsed;
    spec.value = static_cast<std::uint64_t>(value);
    spec.width = static_cast<std::uint8_t>(width);
    return codeOf(engine::hookInstall(spec));
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_overlaykit_engine_NativeEngine_hookRemoveNative(JNIEnv* env, jclass, jstring id) {
    const std::string key = toStd(env, id);
    if (key.empty()) return 1;
    return codeOf(engine::hookRemove(key));
}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_overlaykit_engine_NativeEngine_hookCountNative(JNIEnv* env, jclass, jstring id) {
    const std::string key = toStd(env, id);
    if (key.empty()) return -1;
    return static_cast<jlong>(engine::hookCount(key));
}

extern "C" JNIEXPORT void JNICALL
Java_dev_overlaykit_engine_NativeEngine_hookResetNative(JNIEnv*, jclass) { engine::hookReset(); }
