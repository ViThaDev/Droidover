#pragma once
#include <cstddef>
#include <cstdint>
#include <sys/types.h>
#include <sys/uio.h>

// Native guest IN_OPEN notifications. All errors here use HOST errno; the
// Bionic exports/syscall faces translate at their existing boundaries.
namespace macapk_inotify {
int create(int linux_flags);
int add_watch(int fd, const char* guest_path, const char* host_path, uint32_t mask);
int remove_watch(int fd, int wd);
bool read(int fd, void* buffer, size_t size, ssize_t& result);
bool readv(int fd, const iovec* iov, int count, ssize_t& result);
bool available_bytes(int fd, int* bytes, int& result);
void opened(const char* guest_path, int opened_fd);
void duplicated(int old_fd, int new_fd);
int close(int fd);
}
