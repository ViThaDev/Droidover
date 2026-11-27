// Build with the production bridge; run against the real paired headset.
#import <Foundation/Foundation.h>
#include <jni.h>
#include <cstdio>
#include <string>
#include <thread>
#include <atomic>
namespace macapk::bluetooth { void RegisterBluetoothBridgeMethods(JNIEnv*); }
int main(int argc,char** argv) {
 @autoreleasepool {
  if(argc!=3) return 2;
  JavaVM* vm; JNIEnv* env;
  std::string cp=std::string("-Djava.class.path=")+argv[1];
  JavaVMOption opts[2]={{cp.data(),nullptr},{const_cast<char*>("-Djava.awt.headless=true"),nullptr}};
  JavaVMInitArgs args{}; args.version=JNI_VERSION_1_8; args.nOptions=2; args.options=opts;
  if(JNI_CreateJavaVM(&vm,(void**)&env,&args)!=JNI_OK) return 3;
  macapk::bluetooth::RegisterBluetoothBridgeMethods(env);
  jclass cls=env->FindClass("BluetoothHostCheck");
  if(!cls) { env->ExceptionDescribe(); return 4; }
  auto method=env->GetStaticMethodID(cls,"run","(Ljava/lang/String;)V");
  auto global=(jclass)env->NewGlobalRef(cls);
  std::atomic<bool> done{false}; std::atomic<int> result{0};
  std::string model=argv[2];
  std::thread test([&] {
   JNIEnv* threadEnv; vm->AttachCurrentThread((void**)&threadEnv,nullptr);
   threadEnv->CallStaticVoidMethod(global,method,threadEnv->NewStringUTF(model.c_str()));
   if(threadEnv->ExceptionCheck()) { threadEnv->ExceptionDescribe(); result=5; }
   vm->DetachCurrentThread(); done=true;
  });
  while(!done) [[NSRunLoop currentRunLoop] runMode:NSDefaultRunLoopMode beforeDate:[NSDate dateWithTimeIntervalSinceNow:.02]];
  test.join();
  // The production process owns its host runloop until process exit too.
  return result;
 }
}
