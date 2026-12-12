#include <jni.h>

#include "platform/hook.h"

#include <cstdint>

namespace {
constexpr jint hookUnavailable = 9;
constexpr jint hookFailed = 10;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_overlaykit_engine_NativeEngine_hookAvailableNative(JNIEnv*, jclass) {
    return engine::hookAvailable() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_overlaykit_engine_NativeEngine_hookInstallNative(JNIEnv*, jclass) {
    if (!engine::hookAvailable()) return hookUnavailable;
    return engine::hookInstall() ? 0 : hookFailed;
}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_overlaykit_engine_NativeEngine_hookCountNative(JNIEnv*, jclass) {
    return static_cast<jlong>(engine::hookCount());
}

extern "C" JNIEXPORT void JNICALL
Java_dev_overlaykit_engine_NativeEngine_hookResetNative(JNIEnv*, jclass) {
    engine::hookReset();
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_overlaykit_engine_NativeEngine_hookRemoveNative(JNIEnv*, jclass) {
    return engine::hookRemove() ? 0 : hookFailed;
}
