#include <signal.h>
#include <sys/ucontext.h>
#include <pthread.h>
#include <atomic>
#include <cstdio>
#include <unistd.h>
#include <cstdint>
extern "C" int __macapk_sigchain_sigaction(int,const void*,void*);
extern "C" int __macapk_sigchain_deliver(int,siginfo_t*,void*);
extern "C" int __macapk_sigchain_raise_begin(int);
extern "C" void __macapk_sigchain_raise_end(int);
extern "C" int __macapk_arm64_sigaltstack(const void*,void*) { return -1; }
extern "C" int __macapk_arm64_tgkill(int,int,int) { return -1; }
extern "C" int __macapk_arm64_sigprocmask(int,const uint64_t*,uint64_t*) { return -1; }
extern "C" int __macapk_arm64_sigsuspend(const uint64_t*) { return -1; }
extern "C" int __macapk_arm64_sigaction(int,const void*,void*) { return -1; }
extern "C" int __macapk_errno_mac2lin(int e) { return e; }
struct Action { int flags; int pad; void* handler; uint64_t mask; void* restorer; };
thread_local int received=0, bad=0, rejected=0;
static void guest(int,void* si,void*) { ++received; if (*((int*)si+2)!=-6) ++bad; }
static void front(int s,siginfo_t* si,void* ctx) { if (!__macapk_sigchain_deliver(s,si,ctx)) { ++rejected; ((ucontext_t*)ctx)->uc_mcontext->__ss.__pc += 4; } }
static void* worker(void*) { for(int i=0;i<8;i++){int old=__macapk_sigchain_raise_begin(SIGTRAP); raise(SIGTRAP); __macapk_sigchain_raise_end(old);} return (void*)(uintptr_t)(received==8 && bad==0 && rejected==0); }
int main(){ struct sigaction a{}; a.sa_sigaction=front; a.sa_flags=SA_SIGINFO; sigemptyset(&a.sa_mask); sigaction(SIGTRAP,&a,nullptr); Action g{4,0,(void*)guest,0,nullptr}; __macapk_sigchain_sigaction(5,&g,nullptr); pthread_t t; pthread_create(&t,nullptr,worker,nullptr); void* out; pthread_join(t,&out); if(!out || !worker(nullptr)) return 1; received=bad=rejected=0; asm volatile("brk #0"); if(rejected!=1 || received!=3) {printf("fault received=%d rejected=%d\n",received,rejected);return 2;} puts("PASS repeated raises, Linux SI_TKILL, thread isolation, and stuck fault guard"); }
