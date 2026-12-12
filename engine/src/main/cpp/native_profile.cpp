#include <jni.h>

#include <cstdint>
#include <dlfcn.h>
#include <link.h>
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

struct Lookup {
    const std::string* name;
    void* handle;
};

int matchModule(dl_phdr_info* info, size_t, void* data) {
    auto* lookup = static_cast<Lookup*>(data);
    if (info->dlpi_name == nullptr) return 0;
    const std::string path(info->dlpi_name);
    const std::string base = path.substr(path.find_last_of('/') + 1);
    if (base == *lookup->name) {
        lookup->handle = dlopen(path.c_str(), RTLD_NOW | RTLD_NOLOAD);
        return 1;
    }
    return 0;
}

void* openLoaded(const std::string& name) {
    void* handle = dlopen(name.c_str(), RTLD_NOW | RTLD_NOLOAD);
    if (handle != nullptr) return handle;
    Lookup lookup{&name, nullptr};
    dl_iterate_phdr(matchModule, &lookup);
    return lookup.handle;
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_dev_overlaykit_engine_NativeEngine_resolveSymbolNative(JNIEnv* env, jclass,
                                                            jstring module, jstring symbol) {
    const std::string lib = toStd(env, module);
    const std::string name = toStd(env, symbol);
    if (lib.empty() || name.empty()) return 0;
    void* handle = openLoaded(lib);
    if (handle == nullptr) return 0;
    void* address = dlsym(handle, name.c_str());
    dlclose(handle);
    return static_cast<jlong>(reinterpret_cast<std::uintptr_t>(address));
}
