#pragma once
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>
#include <arpa/inet.h>
#include <string>
#include <cerrno>

namespace macapk_accounts {
constexpr size_t kMaxFrame = 1024 * 1024;
inline bool transfer(int fd, void* bytes, size_t length, bool writing) {
    auto* p = static_cast<char*>(bytes);
    while (length) {
        ssize_t n = writing ? ::write(fd, p, length) : ::read(fd, p, length);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return false;
        p += n; length -= static_cast<size_t>(n);
    }
    return true;
}
inline bool sendFrame(int fd, const std::string& value) {
    if (value.empty() || value.size() > kMaxFrame) return false;
    uint32_t size = htonl(static_cast<uint32_t>(value.size()));
    return transfer(fd, &size, 4, true) && transfer(fd, const_cast<char*>(value.data()), value.size(), true);
}
inline bool readFrame(int fd, std::string& value) {
    uint32_t size = 0;
    if (!transfer(fd, &size, 4, false)) return false;
    size = ntohl(size);
    if (!size || size > kMaxFrame) return false;
    value.resize(size);
    return transfer(fd, value.data(), size, false);
}
}
