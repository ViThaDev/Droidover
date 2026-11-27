#!/usr/bin/env python3
"""Check the actual mmap bridge in isolation; no APK or installed runtime changes.

The test extracts the production flag converter and mmap wrapper. Host mapping
failures and logging side effects are injected to check errno preservation.
It also probes the exact anonymous RWX request seen in XSuite's Mono log.
"""
from pathlib import Path
import shutil
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
source = (root / "runtime/translator/src/bionic_shim.cpp").read_text()
start = source.index("static inline int macapk_bionic_to_mac_mmap_flags(")
end = source.index("// mmap64 is a SEPARATE", start)
bridge = source[start:end].replace("= mmap(", "= test_mmap(")
bridge = bridge.replace("std::fprintf(stderr,", "test_log(stderr,")

prefix = r'''
#include <atomic>
#include <cassert>
#include <cerrno>
#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <sys/mman.h>
#include <unistd.h>
// These hooks belong to the separately tested executable-memory broker.
// This isolated test checks the mmap/errno boundary, not signal handling.
static void macapk_guest_rwx_register(void*, size_t) {}
static void macapk_guest_rwx_unregister(void*, size_t) {}
static int forced_error = 0;
static int host_errno = 0;
static char diagnostic[2048];
static void* test_mmap(void* a, size_t n, int p, int f, int fd, off_t o) {
    void* result;
    if (forced_error) { errno = forced_error; result = MAP_FAILED; }
    else result = ::mmap(a, n, p, f, fd, o);
    host_errno = errno;
    return result;
}
static int test_log(FILE*, const char* format, ...) {
    va_list args;
    va_start(args, format);
    int result = vsnprintf(diagnostic, sizeof(diagnostic), format, args);
    va_end(args);
    // A failed write to a log must not replace the mapping's error.
    errno = ENOSPC;
    return result;
}
'''
checks = r'''
int main() {
    size_t page = static_cast<size_t>(sysconf(_SC_PAGESIZE));
    assert(macapk_bionic_to_mac_mmap_flags(0x22) == (MAP_PRIVATE | MAP_ANON));
    assert(macapk_bionic_to_mac_mmap_flags(0x4022) ==
           (MAP_PRIVATE | MAP_ANON | MAP_NORESERVE));
    // Both allocation attempts made by Mono, with controlled host errors.
    for (int failure : {EACCES, ENOMEM, EINVAL}) {
        forced_error = failure;
        for (int fd : {-1, 20}) {
            void* p = __macapk_arm64_mmap(nullptr, 262144, 7, 0x22, fd, 0);
            assert(p == MAP_FAILED);
            assert(errno == failure);
            assert(strstr(diagnostic, "(FAILED) errno="));
            assert(strstr(diagnostic, strerror(failure)));
        }
    }
    forced_error = 0;
    void* data = __macapk_arm64_mmap(nullptr, page, PROT_READ | PROT_WRITE,
                                    0x22, -1, 0);
    assert(data != MAP_FAILED);
    assert(errno == host_errno);
    assert(strstr(diagnostic, "errno=0 (success)"));
    memset(data, 0x5a, page);
    assert(munmap(data, page) == 0);
    // Real host error rather than a simulated refusal.
    void* bad = __macapk_arm64_mmap(nullptr, page, PROT_READ, 2, -1, 0);
    assert(bad == MAP_FAILED && errno == EBADF);
    assert(strstr(diagnostic, strerror(EBADF)));
    puts("PASS: Linux flags, real RW allocation, failure diagnostics, errno preservation");
    void* jit = __macapk_arm64_mmap(nullptr, 262144, 7, 0x22, -1, 0);
    printf("Mono-style RWX probe (isolated helper, not the JVM process): %s\n", diagnostic);
    if (jit != MAP_FAILED) munmap(jit, 262144);
}
'''

compiler = shutil.which("clang++")
if compiler is None:
    raise SystemExit("clang++ missing; install Apple's Command Line Tools")
with tempfile.TemporaryDirectory(prefix="droidover-mmap-") as directory:
    test_source = Path(directory) / "mmap_check.cpp"
    executable = Path(directory) / "mmap_check"
    test_source.write_text("#include <initializer_list>\n" + prefix + bridge + checks)
    subprocess.run([compiler, "-std=c++20", "-Wall", "-Wextra", "-Werror",
                    str(test_source), "-o", str(executable)], check=True)
    subprocess.run([str(executable)], check=True)
