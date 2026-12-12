#include <cstdint>
#include <jni.h>

// Exported so the engine can find it by name through the active profile.
extern "C" __attribute__((visibility("default"))) std::int32_t ok_health = 100;

extern "C" std::int32_t target_health() noexcept { return ok_health; }

extern "C" void target_set_health(std::int32_t value) noexcept { ok_health = value; }

extern "C" std::int64_t target_health_address() noexcept {
    return static_cast<std::int64_t>(reinterpret_cast<std::uintptr_t>(&ok_health));
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_overlaykit_target_TargetFixture_readNative(JNIEnv*, jclass) {
    return ok_health;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_overlaykit_target_TargetFixture_writeNative(JNIEnv*, jclass, jint value) {
    ok_health = value;
    return JNI_TRUE;
}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_overlaykit_target_TargetFixture_offsetNative(JNIEnv*, jclass) {
    return static_cast<jlong>(target_health_address());
}
