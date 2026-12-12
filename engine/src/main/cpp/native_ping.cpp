#include <jni.h>

extern "C" JNIEXPORT jstring JNICALL
Java_dev_overlaykit_engine_NativeEngine_nativePing(JNIEnv* env, jclass) {
    return env->NewStringUTF(ENGINE_VERSION " (" ENGINE_ABI ")");
}

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return JNI_ERR;
    }

    jclass engine = env->FindClass("dev/overlaykit/engine/NativeEngine");
    if (engine == nullptr) {
        return JNI_ERR;
    }

    // The public Java wrapper handles load failures. Register its private native entry point here.
    char name[] = "pingNative";
    char signature[] = "()Ljava/lang/String;";
    const JNINativeMethod method = {
        name,
        signature,
        reinterpret_cast<void*>(Java_dev_overlaykit_engine_NativeEngine_nativePing),
    };
    const jint result = env->RegisterNatives(engine, &method, 1);
    env->DeleteLocalRef(engine);
    return result == JNI_OK ? JNI_VERSION_1_6 : JNI_ERR;
}
