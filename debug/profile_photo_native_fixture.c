#include <jni.h>
JNIEXPORT jstring JNICALL Java_com_macapk_gms_ProtectedAccounts_requestNative(JNIEnv* env,jclass type,jstring request){
 jclass fixture=(*env)->FindClass(env,"com/macapk/gms/ProfilePhotoBridgeCheck");
 jmethodID reply=(*env)->GetStaticMethodID(env,fixture,"reply","(Ljava/lang/String;)Ljava/lang/String;");
 return (jstring)(*env)->CallStaticObjectMethod(env,fixture,reply,request);
}
