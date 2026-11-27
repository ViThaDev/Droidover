// Diagnostic only: compare guest allocation policies in a real HotSpot process.
#include <jni.h>
#include <sys/mman.h>
#include <pthread.h>
#include <libkern/OSCacheControl.h>
#include <cerrno>
#include <cstdio>
#include <cstring>

static void probe(const char* name, int protection, int flags, bool use_jit) {
    constexpr size_t size = 262144;
    errno = 0;
    void* memory = mmap(nullptr, size, protection, flags, -1, 0);
    const int error = errno;
    if (memory == MAP_FAILED) {
        printf("%s: allocation failed, errno=%d (%s)\n", name, error, strerror(error));
        return;
    }
    if (use_jit) pthread_jit_write_protect_np(0);
    // ARM64: mov w0, #42; ret. Only execute after write protection is restored.
    const unsigned instructions[] = {0x52800540, 0xd65f03c0};
    memcpy(memory, instructions, sizeof(instructions));
    sys_icache_invalidate(memory, sizeof(instructions));
    if (use_jit) pthread_jit_write_protect_np(1);
    if (!(protection & PROT_EXEC) && mprotect(memory, size, PROT_READ | PROT_EXEC)) {
        const int protect_error = errno;
        printf("%s: RX transition failed, errno=%d (%s)\n", name, protect_error,
               strerror(protect_error));
    } else {
        int result = reinterpret_cast<int (*)()>(memory)();
        printf("%s: generated code returned %d\n", name, result);
    }
    munmap(memory, size);
}
extern "C" JNIEXPORT void JNICALL Java_JitMemoryProbe_probe(JNIEnv*, jclass) {
    probe("Mono-style persistent RWX", PROT_READ | PROT_WRITE | PROT_EXEC,
          MAP_PRIVATE | MAP_ANON, false);
    probe("Explicit RW to RX", PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANON, false);
    probe("MAP_JIT with thread write protection", PROT_READ | PROT_WRITE | PROT_EXEC,
          MAP_PRIVATE | MAP_ANON | MAP_JIT, true);
}
