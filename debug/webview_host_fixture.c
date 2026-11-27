#include <jni.h>

JNIEXPORT void JNICALL Java_android_webkit_MacApkWebViewBridge_nativeSetFrame(
        JNIEnv* env, jclass type, jint id, jint x, jint y, jint w, jint h,
        jint surfaceW, jint surfaceH, jboolean visible) {
    jclass fixture = (*env)->FindClass(env, "android/webkit/WebViewHostRestoreCheck");
    if (!fixture) return;
    jmethodID record = (*env)->GetStaticMethodID(env, fixture, "record", "(IIIZ)V");
    if (record) (*env)->CallStaticVoidMethod(env, fixture, record, id, w, h, visible);
}
JNIEXPORT void JNICALL Java_android_webkit_MacApkWebViewBridge_nativeSetAppearance(
        JNIEnv* env, jclass type, jint id, jboolean dark) {}
JNIEXPORT void JNICALL Java_android_webkit_MacApkWebViewBridge_nativeSetOccluders(
        JNIEnv* env, jclass type, jint id, jintArray rects) {}
