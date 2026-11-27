// IN_OPEN is observed at the guest I/O boundary: kqueue's vnode filter cannot
// report opens. Host bookkeeping (including pinning a watch) never calls opened.
// This deliberately does not claim notifications for unrelated host processes.
#include "inotify_compat.h"
#include <algorithm>
#include <atomic>
#include <cerrno>
#include <climits>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <filesystem>
#include <fcntl.h>
#include <map>
#include <mach/mach.h>
#include <mach/mach_vm.h>
#include <memory>
#include <mutex>
#include <poll.h>
#include <string>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

namespace macapk_inotify {
namespace {
constexpr uint32_t kOpen = 0x20, kIgnored = 0x8000, kOverflow = 0x4000;
constexpr uint32_t kIsDir = 0x40000000, kOneshot = 0x80000000;
constexpr uint32_t kOnlyDir = 0x01000000, kNoFollow = 0x02000000;
constexpr uint32_t kMaskCreate = 0x10000000, kMaskAdd = 0x20000000;
constexpr size_t kMaxEvents = 16384;
struct Event { int32_t wd; uint32_t mask, cookie, len; };
static_assert(sizeof(Event) == 16);
struct Identity {
    dev_t device{};
    ino_t inode{};
    mode_t mode{};
    bool same(const Identity& b) const { return device == b.device && inode == b.inode; }
};
struct Watch {
    int wd;
    uint32_t mask;
    Identity identity;
    std::string logical;  // only synthetic /proc objects lack durable host inodes
    std::string backing_path;
    int pin;
};
struct Instance {
    int reader = -1, writer = -1;
    Identity carrier;
    std::mutex mutex;
    std::map<int, Watch> watches;
    std::deque<std::vector<unsigned char>> events;
    uint64_t next_wd = 1;
    bool overflow = false;
    ~Instance() {
        for (auto& w : watches) ::close(w.second.pin);
        if (reader >= 0) ::close(reader);
        if (writer >= 0) ::close(writer);
    }
};
// Heap lifetime avoids destructor ordering against the shim's own shutdown.
struct Registry {
    std::mutex mutex;
    std::map<int, std::shared_ptr<Instance>> handles;
    std::vector<std::weak_ptr<Instance>> instances;
    std::atomic<bool> active{false};
};
Registry& registry() { static auto* value = new Registry; return *value; }
bool identify(int fd, Identity& id) {
    struct stat st{};
    if (::fstat(fd, &st) != 0) return false;
    id = {st.st_dev, st.st_ino, st.st_mode};
    return true;
}
// A close outside our boundary must not let a recycled fd inherit old watches.
void prune_locked(Registry& r) {
    for (auto i = r.handles.begin(); i != r.handles.end();) {
        Identity current;
        if (!identify(i->first, current) || !current.same(i->second->carrier))
            i = r.handles.erase(i);
        else ++i;
    }
    std::erase_if(r.instances, [](const auto& value) { return value.expired(); });
    r.active.store(!r.instances.empty(), std::memory_order_release);
}
std::shared_ptr<Instance> lookup(int fd) {
    auto& r = registry();
    if (!r.active.load(std::memory_order_acquire)) return {};
    std::lock_guard<std::mutex> lock(r.mutex);
    auto found = r.handles.find(fd);
    if (found == r.handles.end()) return {};
    Identity current;
    if (identify(fd, current) && current.same(found->second->carrier)) return found->second;
    r.handles.erase(found);
    return {};
}
std::string synthetic_key(const char* path) {
    if (!path || std::strncmp(path, "/proc/", 6) != 0) return {};
    std::string value = std::filesystem::path(path).lexically_normal().string();
    const std::string pid = "/proc/" + std::to_string(::getpid());
    if (value == pid || value.rfind(pid + "/", 0) == 0)
        value.replace(0, pid.size(), "/proc/self");
    return value;
}
void enqueue(Instance& state, int wd, uint32_t mask, const std::string& name = {}) {
    if (state.events.size() >= kMaxEvents) {
        if (state.overflow) return;
        state.overflow = true;
        wd = -1; mask = kOverflow;
    }
    const uint32_t len = name.empty() || mask == kOverflow ? 0 : uint32_t((name.size() + 4) & ~size_t(3));
    Event header{wd, mask, 0, len};
    std::vector<unsigned char> bytes(sizeof(header) + len, 0);
    std::memcpy(bytes.data(), &header, sizeof(header));
    if (len) std::memcpy(bytes.data() + sizeof(header), name.c_str(), name.size());
    // Linux coalesces identical consecutive unread records (except overflow).
    if (!state.events.empty() && state.events.back() == bytes && mask != kOverflow) return;
    const bool empty = state.events.empty();
    state.events.push_back(std::move(bytes));
    if (empty) {
        const char token = 1;
        ssize_t result;
        do { result = ::write(state.writer, &token, 1); } while (result < 0 && errno == EINTR);
    }
}
void drop_watch(Instance& state, std::map<int, Watch>::iterator found) {
    const int wd = found->first;
    ::close(found->second.pin);
    state.watches.erase(found);
    enqueue(state, wd, kIgnored);
}
// Copy through the kernel so a bad guest buffer returns EFAULT instead of
// crashing the runtime. Queue records are committed only after copyout.
bool copyout(void* destination, const void* source, size_t count) {
    return mach_vm_write(mach_task_self(), reinterpret_cast<mach_vm_address_t>(destination),
        reinterpret_cast<vm_offset_t>(source), static_cast<mach_msg_type_number_t>(count)) == KERN_SUCCESS;
}
template<class Copy>
ssize_t read_instance(Instance& state, size_t size, Copy copy) {
    for (;;) {
        {
            std::lock_guard<std::mutex> lock(state.mutex);
            if (!state.events.empty()) {
                if (size < state.events.front().size()) { errno = EINVAL; return -1; }
                size_t used = 0, records = 0;
                for (const auto& record : state.events) {
                    if (record.size() > size - used) break;
                    used += record.size(); ++records;
                }
                std::vector<unsigned char> payload;
                payload.reserve(used);
                auto next = state.events.begin();
                for (size_t i = 0; i < records; ++i, ++next)
                    payload.insert(payload.end(), next->begin(), next->end());
                if (!copy(payload.data(), payload.size())) { errno = EFAULT; return -1; }
                for (size_t i = 0; i < records; ++i) {
                    Event header; std::memcpy(&header, state.events.front().data(), sizeof(header));
                    if (header.mask == kOverflow) state.overflow = false;
                    state.events.pop_front();
                }
                if (state.events.empty()) {
                    char token;
                    // Only this mutex's owner drains readiness. One token is
                    // present for every nonempty queue, never one per record.
                    ssize_t result;
                    do { result = ::read(state.reader, &token, 1); } while (result < 0 && errno == EINTR);
                }
                return ssize_t(used);
            }
        }
        int flags = ::fcntl(state.reader, F_GETFL);
        if (flags < 0) return -1;
        if (flags & O_NONBLOCK) { errno = EAGAIN; return -1; }
        pollfd ready{state.reader, POLLIN, 0};
        // No mutex across a blocking wait. An in-flight read retains the open
        // instance even when its last guest descriptor is closed (Linux).
        if (::poll(&ready, 1, -1) < 0) return -1;
        if (ready.revents & (POLLERR | POLLNVAL)) { errno = EBADF; return -1; }
    }
}
} // namespace

int create(int flags) {
    if (flags & ~(0x800 | 0x80000)) { errno = EINVAL; return -1; }
    int pipes[2];
    if (::pipe(pipes) < 0) return -1;
    auto state = std::make_shared<Instance>();
    state->writer = pipes[1];
    // Keep an internal alias so read already in flight survives close(fd).
    state->reader = ::fcntl(pipes[0], F_DUPFD_CLOEXEC, 0);
    if (state->reader < 0) { const int error = errno; ::close(pipes[0]); errno = error; return -1; }
    if (::fcntl(state->writer, F_SETFD, FD_CLOEXEC) < 0
            || ::fcntl(state->writer, F_SETFL, O_NONBLOCK) < 0
            || ((flags & 0x80000) && ::fcntl(pipes[0], F_SETFD, FD_CLOEXEC) < 0)
            || ((flags & 0x800) && ::fcntl(pipes[0], F_SETFL, O_NONBLOCK) < 0)) {
        const int error = errno; ::close(pipes[0]); errno = error; return -1;
    }
    if (!identify(pipes[0], state->carrier)) { const int error = errno; ::close(pipes[0]); errno = error; return -1; }
    auto& r = registry();
    {
        std::lock_guard<std::mutex> lock(r.mutex);
        prune_locked(r);
        r.handles[pipes[0]] = state;
        r.instances.push_back(state);
        r.active.store(true, std::memory_order_release);
    }
    return pipes[0];
}

int add_watch(int fd, const char* guest_path, const char* host_path, uint32_t mask) {
    auto state = lookup(fd);
    if (!state) { errno = ::fcntl(fd, F_GETFD) < 0 ? EBADF : EINVAL; return -1; }
    if (!host_path || !guest_path) { errno = EFAULT; return -1; }
    constexpr uint32_t modifiers = kOneshot | kOnlyDir | kNoFollow | kMaskAdd | kMaskCreate;
    if ((mask & kMaskAdd) && (mask & kMaskCreate)) { errno = EINVAL; return -1; }
    if (mask & ~(uint32_t(0xfff) | modifiers)) { errno = EINVAL; return -1; }
    if ((mask & 0xfff) != kOpen) { errno = (mask & 0xfff) ? ENOTSUP : EINVAL; return -1; }
    int open_flags = O_RDONLY | O_CLOEXEC | O_NONBLOCK;
    if (mask & kNoFollow) open_flags |= O_SYMLINK;
    const int pin = ::open(host_path, open_flags);
    if (pin < 0) return -1;
    Identity identity;
    if (!identify(pin, identity)) { const int error = errno; ::close(pin); errno = error; return -1; }
    if ((mask & kOnlyDir) && !S_ISDIR(identity.mode)) { ::close(pin); errno = ENOTDIR; return -1; }
    const std::string logical = synthetic_key(guest_path);
    std::lock_guard<std::mutex> lock(state->mutex);
    for (auto& pair : state->watches) {
        Watch& w = pair.second;
        if ((!logical.empty() && w.logical == logical) || (logical.empty() && w.logical.empty() && w.identity.same(identity))) {
            ::close(pin);
            if (mask & kMaskCreate) { errno = EEXIST; return -1; }
            w.mask = (mask & kMaskAdd) ? w.mask | mask : mask;
            return w.wd;
        }
    }
    if (state->next_wd > INT_MAX || state->watches.size() >= 8192) { ::close(pin); errno = ENOSPC; return -1; }
    const int wd = int(state->next_wd++);
    char backing[PATH_MAX]{};
    const std::string backing_path = !logical.empty() && ::fcntl(pin, F_GETPATH, backing) == 0 ? backing : "";
    state->watches.emplace(wd, Watch{wd, mask, identity, logical, backing_path, pin});
    static std::atomic<int> trace_count{0};
    if (std::getenv("MACAPK_INOTIFY_TRACE") && trace_count.fetch_add(1) < 128) {
        const int saved = errno;
        std::fprintf(stderr, "[inotify] watch fd=%d wd=%d mask=0x%x path=%s\n", fd, wd, mask, guest_path);
        errno = saved;
    }
    return wd;
}
int remove_watch(int fd, int wd) {
    auto state = lookup(fd);
    if (!state) { errno = ::fcntl(fd, F_GETFD) < 0 ? EBADF : EINVAL; return -1; }
    std::lock_guard<std::mutex> lock(state->mutex);
    auto found = state->watches.find(wd);
    if (found == state->watches.end()) { errno = EINVAL; return -1; }
    drop_watch(*state, found);
    return 0;
}
bool read(int fd, void* buffer, size_t size, ssize_t& result) {
    auto state = lookup(fd);
    if (!state) return false;
    result = read_instance(*state, size, [&](const void* data, size_t count) { return copyout(buffer, data, count); });
    return true;
}
bool readv(int fd, const iovec* iov, int count, ssize_t& result) {
    auto state = lookup(fd);
    if (!state) return false;
    if (count < 0 || count > IOV_MAX) { errno = EINVAL; result = -1; return true; }
    std::vector<iovec> vectors(size_t(count), iovec{});
    mach_vm_size_t copied = 0;
    if (count && mach_vm_read_overwrite(mach_task_self(), reinterpret_cast<mach_vm_address_t>(iov),
            vectors.size() * sizeof(iovec), reinterpret_cast<mach_vm_address_t>(vectors.data()), &copied) != KERN_SUCCESS) {
        errno = EFAULT; result = -1; return true;
    }
    size_t total = 0;
    for (const auto& vector : vectors) {
        if (vector.iov_len > size_t(SSIZE_MAX) - total) { errno = EINVAL; result = -1; return true; }
        total += vector.iov_len;
    }
    if (!total) { result = 0; return true; }
    result = read_instance(*state, total, [&](const void* data, size_t count_bytes) {
        size_t used = 0;
        for (const auto& vector : vectors) {
            const size_t n = std::min(vector.iov_len, count_bytes - used);
            if (n && !copyout(vector.iov_base, static_cast<const unsigned char*>(data) + used, n)) return false;
            used += n;
            if (used == count_bytes) break;
        }
        return true;
    });
    return true;
}
bool available_bytes(int fd, int* bytes, int& result) {
    auto state = lookup(fd);
    if (!state) return false;
    if (!bytes) { errno = EFAULT; result = -1; return true; }
    std::lock_guard<std::mutex> lock(state->mutex);
    size_t total = 0;
    for (const auto& event : state->events) total += event.size();
    const int value = int(std::min(total, size_t(INT_MAX)));
    result = copyout(bytes, &value, sizeof(value)) ? 0 : -1;
    if (result < 0) errno = EFAULT;
    return true;
}
void opened(const char* guest_path, int fd) {
    const int saved = errno;
    auto& r = registry();
    if (!r.active.load(std::memory_order_acquire) || fd < 0) { errno = saved; return; }
    Identity identity;
    if (!identify(fd, identity)) { errno = saved; return; }
    const auto logical = synthetic_key(guest_path);
    char full[PATH_MAX]{};
    std::string child;
    Identity parent;
    bool has_parent = false;
    if (::fcntl(fd, F_GETPATH, full) == 0) {
        std::filesystem::path path(full);
        child = path.filename().string();
        struct stat st{};
        if (::stat(path.parent_path().c_str(), &st) == 0) {
            parent = {st.st_dev, st.st_ino, st.st_mode}; has_parent = true;
        }
    }
    std::vector<std::shared_ptr<Instance>> instances;
    {
        std::lock_guard<std::mutex> lock(r.mutex);
        prune_locked(r);
        for (auto& weak : r.instances) if (auto state = weak.lock()) instances.push_back(std::move(state));
    }
    for (auto& state : instances) {
        std::lock_guard<std::mutex> lock(state->mutex);
        for (auto it = state->watches.begin(); it != state->watches.end();) {
            const Watch& w = it->second;
            const bool self = w.logical.empty() ? w.identity.same(identity)
                : !logical.empty() ? w.logical == logical
                : w.identity.same(identity) || (!w.backing_path.empty() && w.backing_path == full);
            const bool contained = S_ISDIR(w.identity.mode) && (w.logical.empty()
                ? has_parent && w.identity.same(parent)
                : !logical.empty() && std::filesystem::path(logical).parent_path() == w.logical);
            if (!self && !contained) { ++it; continue; }
            enqueue(*state, w.wd, kOpen | (S_ISDIR(identity.mode) ? kIsDir : 0), contained && !self ? (w.logical.empty() ? child : std::filesystem::path(logical).filename().string()) : "");
            if (w.mask & kOneshot) { auto remove = it++; drop_watch(*state, remove); }
            else ++it;
        }
    }
    errno = saved;
}
void duplicated(int old_fd, int new_fd) {
    const int saved = errno;
    if (new_fd < 0 || old_fd == new_fd) { errno = saved; return; }
    auto state = lookup(old_fd);
    auto& r = registry();
    std::lock_guard<std::mutex> lock(r.mutex);
    r.handles.erase(new_fd);
    if (state) r.handles[new_fd] = std::move(state);
    errno = saved;
}
int close(int fd) {
    auto& r = registry();
    if (!r.active.load(std::memory_order_acquire)) return ::close(fd);
    std::lock_guard<std::mutex> lock(r.mutex);
    const int result = ::close(fd);
    const int error = errno;
    if (result == 0) { r.handles.erase(fd); prune_locked(r); }
    errno = error;
    return result;
}
} // namespace macapk_inotify
