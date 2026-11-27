// Exercise the production stream code with deterministic transport events.
#include "../runtime/src/bluetooth_bridge.mm"
#include <thread>
#include <cassert>
#include <cstdio>
int main(int argc,char** argv) {
 @autoreleasepool {
  assert(argc==2);
  JavaVM* testVM; JNIEnv* env;
  std::string cp=std::string("-Djava.class.path=")+argv[1];
  JavaVMOption option{cp.data(),nullptr}; JavaVMInitArgs args{};
  args.version=JNI_VERSION_1_8; args.options=&option; args.nOptions=1;
  assert(JNI_CreateJavaVM(&testVM,(void**)&env,&args)==JNI_OK);
  auto make=[](long id) { auto state=std::make_shared<SocketState>();
    std::lock_guard<std::mutex> lock(socketsMu); sockets[id]=state; return state; };
  jbyteArray bytes=env->NewByteArray(8);
  auto state=make(9001); state->connected=true; state->completed=true; state->incoming={1,2,3};
  assert(macapk::bluetooth::Read(env,nullptr,9001,bytes,2,2)==2);
  jbyte copy[8]={}; env->GetByteArrayRegion(bytes,0,8,copy); assert(copy[2]==1 && copy[3]==2);
  assert(macapk::bluetooth::SocketInfo(env,nullptr,9001,2)==1);
  state->connected=false; // Remote close still drains queued bytes before EOF.
  assert(macapk::bluetooth::Read(env,nullptr,9001,bytes,0,8)==1);
  assert(macapk::bluetooth::Read(env,nullptr,9001,bytes,0,8)==-1);
  macapk::bluetooth::Read(env,nullptr,9001,bytes,7,2);
  assert(env->ExceptionCheck()); env->ExceptionClear();
  macapk::bluetooth::Close(env,nullptr,9001);
  assert(!Socket(9001));
  state=make(9002); state->connected=true; state->completed=true;
  std::atomic<bool> reading{false},closedRead{false};
  std::thread reader([&] {
    JNIEnv* e; testVM->AttachCurrentThread((void**)&e,nullptr);
    jbyteArray b=e->NewByteArray(1); reading=true;
    macapk::bluetooth::Read(e,nullptr,9002,b,0,1);
    closedRead=e->ExceptionCheck(); e->ExceptionClear(); testVM->DetachCurrentThread();
  });
  while(!reading) std::this_thread::yield();
  macapk::bluetooth::Close(env,nullptr,9002); reader.join(); assert(closedRead);
  state=make(9003); state->connected=true;
  macapk::bluetooth::Write(env,nullptr,9003,bytes,0,1);
  assert(env->ExceptionCheck()); env->ExceptionClear(); // No host channel => failure.
  macapk::bluetooth::Close(env,nullptr,9003);
  macapk::bluetooth::Read(env,nullptr,9003,bytes,0,1);
  assert(env->ExceptionCheck()); env->ExceptionClear();
  puts("PASS: stream offsets, queued data, EOF, invalid ranges, failed writes and close-during-read");
  return 0;
 }
}
