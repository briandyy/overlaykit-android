#include <cstdint>
#include <dlfcn.h>
#include <jni.h>

namespace {
// Only the two fixed fixture exports from our packaged engine are resolved.
struct Fixture {
    using Get = std::int32_t (*)() noexcept;
    using Set = bool (*)(std::int32_t) noexcept;
    void* engine = dlopen("libbriandyy.so", RTLD_NOW | RTLD_LOCAL);
    Get get = engine ? reinterpret_cast<Get>(dlsym(engine, "engine_fixture_get_health")) : nullptr;
    Set set = engine ? reinterpret_cast<Set>(dlsym(engine, "engine_fixture_set_health")) : nullptr;

    ~Fixture() { if (engine) dlclose(engine); }
};

Fixture& fixture() {
    static Fixture target;
    return target;
}

bool writeHealth(std::int32_t value) noexcept {
    const auto set = fixture().set;
    return set && set(value);
}
}

extern "C" std::int32_t target_health() noexcept {
    const auto get = fixture().get;
    return get ? get() : -1;
}

extern "C" void target_set_health(std::int32_t value) noexcept {
    writeHealth(value);
}

extern "C" std::int32_t target_health_address() noexcept {
    return 0; // Logical byte offset of health in the owned buffer.
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_overlaykit_target_TargetFixture_readNative(JNIEnv*, jclass) {
    return target_health();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_overlaykit_target_TargetFixture_writeNative(JNIEnv*, jclass, jint value) {
    return writeHealth(value);
}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_overlaykit_target_TargetFixture_offsetNative(JNIEnv*, jclass) {
    return target_health_address();
}
