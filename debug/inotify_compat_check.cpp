#include "inotify_compat.h"
#include <cassert>
#include <cerrno>
#include <chrono>
#include <cstring>
#include <filesystem>
#include <fcntl.h>
#include <future>
#include <iostream>
#include <poll.h>
#include <sys/event.h>
#include <sys/mman.h>
#include <sys/select.h>
#include <thread>
#include <unistd.h>
#include <vector>
using namespace std::chrono_literals;
namespace notify = macapk_inotify;
constexpr uint32_t OPEN=0x20, IGNORED=0x8000, ONESHOT=0x80000000, ISDIR=0x40000000;
struct Event { int32_t wd; uint32_t mask,cookie,len; };
struct Record { Event event; std::string name; };
static std::vector<Record> drain(int fd, size_t size=8192) {
    std::vector<char> bytes(size);
    ssize_t result; assert(notify::read(fd,bytes.data(),bytes.size(),result));
    assert(result>0);
    std::vector<Record> records;
    for (size_t i=0; i<size_t(result);) {
        Event e{}; std::memcpy(&e,bytes.data()+i,sizeof(e));
        assert(i+sizeof(e)+e.len <= size_t(result) && e.cookie==0 && e.len%4==0);
        records.push_back({e,e.len?std::string(bytes.data()+i+sizeof(e)):""});
        i+=sizeof(e)+e.len;
    }
    return records;
}
static void empty(int fd) {
    char bytes[1024]; ssize_t result;
    assert(notify::read(fd,bytes,sizeof(bytes),result) && result==-1 && errno==EAGAIN);
    pollfd p{fd,POLLIN,0}; assert(::poll(&p,1,0)==0);
}
static void open_guest(const std::string& host,const char* logical=nullptr) {
    const int fd=::open(host.c_str(),O_RDONLY);
    assert(fd>=0);
    errno=EDOM;
    notify::opened(logical?logical:host.c_str(),fd);
    assert(errno==EDOM);
    ::close(fd);
}
static size_t fd_count() {
    size_t result=0;
    for(int i=0;i<1024;++i) if(::fcntl(i,F_GETFD)>=0)++result;
    return result;
}
int main() {
    const size_t before_fds=fd_count();
    char temp[]="/tmp/macapk-inotify-check-XXXXXX";
    const char* root=::mkdtemp(temp); assert(root);
    const std::filesystem::path dir(root);
    const std::string file=(dir/"file").string(), other=(dir/"other").string();
    for (const auto& p:{file,other}) {int fd=::open(p.c_str(),O_CREAT|O_WRONLY,0600);assert(fd>=0);::close(fd);}
    assert(notify::create(1)==-1 && errno==EINVAL);
    int fd=notify::create(0x80800); assert(fd>=0);
    assert(::fcntl(fd,F_GETFD)&FD_CLOEXEC);assert(::fcntl(fd,F_GETFL)&O_NONBLOCK);
    assert(notify::add_watch(fd,file.c_str(),file.c_str(),2)==-1 && errno==ENOTSUP);
    assert(notify::add_watch(fd,file.c_str(),file.c_str(),0)==-1 && errno==EINVAL);
    assert(notify::add_watch(fd,file.c_str(),file.c_str(),OPEN|0x01000000)==-1 && errno==ENOTDIR);
    assert(notify::add_watch(fd,"/nonexistent","/nonexistent",OPEN)==-1 && errno==ENOENT);
    assert(notify::add_watch(-1,file.c_str(),file.c_str(),OPEN)==-1 && errno==EBADF);
    assert(notify::add_watch(fd,nullptr,nullptr,OPEN)==-1 && errno==EFAULT);
    empty(fd);
    int wd=notify::add_watch(fd,file.c_str(),file.c_str(),OPEN|ONESHOT);assert(wd>0);
    empty(fd); // adding a watch/pinning an inode does not open it as a guest
    open_guest(other);empty(fd);
    notify::opened(file.c_str(),-1);empty(fd);
    open_guest(file);
    pollfd poller{fd,POLLIN,0};assert(::poll(&poller,1,0)==1 && (poller.revents&POLLIN));
    fd_set ready;FD_ZERO(&ready);FD_SET(fd,&ready);timeval timeout{};
    assert(::select(fd+1,&ready,nullptr,nullptr,&timeout)==1);
    int kq=::kqueue(); assert(kq>=0);
    struct kevent change,event;EV_SET(&change,fd,EVFILT_READ,EV_ADD|EV_CLEAR,0,0,nullptr);
    timespec immediate{};assert(::kevent(kq,&change,1,&event,1,&immediate)==1);
    int available=0,result=0;assert(notify::available_bytes(fd,&available,result)&&result==0&&available==32);
    char too_small[15];ssize_t n;
    assert(notify::read(fd,too_small,sizeof(too_small),n)&&n==-1&&errno==EINVAL);
    assert(notify::available_bytes(fd,&available,result)&&available==32);
    // Invalid output memory reports EFAULT, retaining both queued records.
    const size_t page=size_t(::sysconf(_SC_PAGESIZE));
    void* inaccessible=::mmap(nullptr,page,PROT_NONE,MAP_PRIVATE|MAP_ANON,-1,0);
    assert(inaccessible!=MAP_FAILED);
    assert(notify::read(fd,inaccessible,32,n)&&n==-1&&errno==EFAULT);
    iovec invalid_iov{inaccessible,32};
    assert(notify::readv(fd,&invalid_iov,1,n)&&n==-1&&errno==EFAULT);
    assert(notify::available_bytes(fd,static_cast<int*>(inaccessible),result)&&result==-1&&errno==EFAULT);
    assert(notify::available_bytes(fd,&available,result)&&available==32);
    ::munmap(inaccessible,page);
    auto records=drain(fd,16);assert(records.size()==1&&records[0].event.wd==wd&&records[0].event.mask==OPEN);
    records=drain(fd);assert(records.size()==1&&records[0].event.mask==IGNORED);
    open_guest(file);empty(fd);
    assert(notify::remove_watch(fd,wd)==-1&&errno==EINVAL);
    ::close(kq);
    // Hard links and followed symbolic links are the same watched object.
    std::string hard=(dir/"hard").string(),sym=(dir/"sym").string();
    assert(::link(file.c_str(),hard.c_str())==0);assert(::symlink(file.c_str(),sym.c_str())==0);
    wd=notify::add_watch(fd,file.c_str(),file.c_str(),OPEN);assert(wd>0);
    assert(notify::add_watch(fd,hard.c_str(),hard.c_str(),OPEN)==wd);
    assert(notify::add_watch(fd,sym.c_str(),sym.c_str(),OPEN|0x10000000)==-1&&errno==EEXIST);
    assert(notify::add_watch(fd,file.c_str(),file.c_str(),OPEN|0x30000000)==-1&&errno==EINVAL);
    open_guest(sym);records=drain(fd);assert(records.size()==1&&records[0].event.wd==wd);
    open_guest(hard);drain(fd);
    assert(notify::remove_watch(fd,wd)==0);records=drain(fd);assert(records[0].event.mask==IGNORED);
    int dir_wd=notify::add_watch(fd,root,root,OPEN);assert(dir_wd>0);
    open_guest(file);records=drain(fd);assert(records.size()==1&&records[0].name=="file"&&records[0].event.wd==dir_wd);
    open_guest(dir.string());records=drain(fd);assert(records[0].name.empty()&&(records[0].event.mask&ISDIR));
    assert(notify::remove_watch(fd,dir_wd)==0);drain(fd);
    // Queue records can span iovecs, but a short aggregate buffer retains them.
    wd=notify::add_watch(fd,file.c_str(),file.c_str(),OPEN|ONESHOT);open_guest(file);
    char a[7],b[25];iovec iov[]={{a,sizeof(a)},{b,sizeof(b)}};
    assert(notify::readv(fd,iov,2,n)&&n==32);empty(fd);
    // Duplicates retain the watch instance and share nonblocking status.
    wd=notify::add_watch(fd,file.c_str(),file.c_str(),OPEN);
    int alias=::dup(fd);assert(alias>=0);notify::duplicated(fd,alias);
    assert(notify::close(fd)==0);open_guest(file);records=drain(alias);assert(records[0].event.wd==wd);
    // dup2 replacing another watch instance drops the overwritten instance.
    int second=notify::create(0x800);assert(second>=0);
    assert(notify::add_watch(second,other.c_str(),other.c_str(),OPEN)>0);
    assert(::dup2(alias,second)==second);notify::duplicated(alias,second);
    open_guest(other);empty(second);
    open_guest(file);drain(second);empty(alias);
    notify::close(second);notify::close(alias);
    // A reused descriptor must not inherit stale queue state, even if host
    // code closed it without going through the guest close wrapper.
    fd=notify::create(0x800);assert(notify::add_watch(fd,file.c_str(),file.c_str(),OPEN)>0);
    ::close(fd);int ordinary=::open(file.c_str(),O_RDONLY);assert(ordinary==fd);
    assert(!notify::read(ordinary,a,sizeof(a),n));::close(ordinary);
    // Synthetic proc snapshots may be regenerated onto different host inodes.
    fd=notify::create(0x800);wd=notify::add_watch(fd,"/proc/self/maps",file.c_str(),OPEN|ONESHOT);
    std::string pidpath="/proc/"+std::to_string(::getpid())+"/maps";
    open_guest(other,pidpath.c_str());records=drain(fd);assert(records[0].event.wd==wd&&records.size()==2);
    notify::close(fd);
    fd=notify::create(0x800);wd=notify::add_watch(fd,"/proc/self/maps",file.c_str(),OPEN|ONESHOT);
    assert(::unlink(file.c_str())==0);
    int regenerated=::open(file.c_str(),O_CREAT|O_WRONLY,0600);assert(regenerated>=0);::close(regenerated);
    open_guest(file,"maps");records=drain(fd);assert(records[0].event.wd==wd&&records.size()==2);
    notify::close(fd);
    // Blocking reads really wait, and an in-flight read retains the instance
    // when the last guest descriptor is closed, just like a kernel read.
    fd=notify::create(0);assert(!(::fcntl(fd,F_GETFL)&O_NONBLOCK));
    assert(notify::add_watch(fd,file.c_str(),file.c_str(),OPEN|ONESHOT)>0);
    std::promise<void> entered;
    auto blocked=std::async(std::launch::async,[&]{entered.set_value();return drain(fd);});
    entered.get_future().wait();assert(blocked.wait_for(40ms)==std::future_status::timeout);
    notify::close(fd);open_guest(file);
    assert(blocked.wait_for(2s)==std::future_status::ready);assert(blocked.get().size()==2);
    // Two readers must not duplicate a record or hold a mutex while waiting.
    fd=notify::create(0);assert(notify::add_watch(fd,file.c_str(),file.c_str(),OPEN)>0);
    std::promise<void> entered1,entered2;
    auto reader=[&](std::promise<void>& start){start.set_value();return drain(fd,16);};
    auto first=std::async(std::launch::async,[&]{return reader(entered1);});
    auto next=std::async(std::launch::async,[&]{return reader(entered2);});
    entered1.get_future().wait();entered2.get_future().wait();std::this_thread::sleep_for(30ms);
    open_guest(file);
    // Ensure one consumed the first event before producing the second.
    for(int i=0;i<200;++i){
        if(first.wait_for(0ms)==std::future_status::ready||next.wait_for(0ms)==std::future_status::ready)break;
        std::this_thread::sleep_for(1ms);
    }
    open_guest(file);
    assert(first.wait_for(2s)==std::future_status::ready&&next.wait_for(2s)==std::future_status::ready);
    assert(first.get().size()==1&&next.get().size()==1);notify::close(fd);
    // Overflow is visible, bounded, and readiness recovers after draining.
    fd=notify::create(0x800);assert(notify::add_watch(fd,root,root,OPEN)>0);
    for(int i=0;i<16400;++i) open_guest((i%2)?file:other);
    bool overflow=false;
    while(::poll(&(poller=pollfd{fd,POLLIN,0}),1,0)>0)
        for(const auto& record:drain(fd)) if(record.event.mask==0x4000) {assert(record.event.wd==-1);overflow=true;}
    assert(overflow);empty(fd);open_guest(file);assert(drain(fd).size()==1);notify::close(fd);
    for(int i=0;i<128;++i) {
        fd=notify::create(0x800);assert(fd>=0);
        assert(notify::add_watch(fd,file.c_str(),file.c_str(),OPEN)>0);
        assert(notify::close(fd)==0);
    }
    assert(fd_count()==before_fds);
    std::filesystem::remove_all(dir);
    std::cout<<"PASS: real opens, one-shot/ignored events, identities, directory children, reads/readv, readiness, aliases, blocking/concurrent readers, reuse, EFAULT, overflow and cleanup\n";
}
