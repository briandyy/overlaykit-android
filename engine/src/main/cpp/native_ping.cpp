#include <jni.h>

extern "C" JNIEXPORT jstring JNICALL
Java_dev_overlaykit_engine_NativeEngine_nativePing(JNIEnv* env, jclass) {
    return env->NewStringUTF(ENGINE_VERSION " (" ENGINE_ABI ")");
}
