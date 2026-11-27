#!/usr/bin/env python3
"""Use the actual built Bionic exports, raw syscall face, and poll/epoll."""
import ctypes as C
import os
from pathlib import Path
import select
import struct
import sys
import tempfile

root=Path(__file__).resolve().parents[1]
path=Path(sys.argv[1]).resolve() if len(sys.argv)>1 else root/'runtime/build/bin/libmacapk-bionic-shim.dylib'
shim=C.CDLL(str(path),use_errno=True)
libc=C.CDLL(None,use_errno=True)
def function(name,result,*args):
    f=getattr(shim,'__macapk_arm64_'+name);f.restype=result;f.argtypes=list(args);return f
init=function('inotify_init1',C.c_int,C.c_int)
add=function('inotify_add_watch',C.c_int,C.c_int,C.c_char_p,C.c_uint32)
rm=function('inotify_rm_watch',C.c_int,C.c_int,C.c_int)
read=function('read',C.c_ssize_t,C.c_int,C.c_void_p,C.c_size_t)
checked=function('__read_chk',C.c_ssize_t,C.c_int,C.c_void_p,C.c_size_t,C.c_size_t)
opened=function('open',C.c_int,C.c_char_p,C.c_int,C.c_uint)
openat=function('openat',C.c_int,C.c_int,C.c_char_p,C.c_int,C.c_uint)
fopen=function('fopen',C.c_void_p,C.c_char_p,C.c_char_p)
opendir=function('opendir',C.c_void_p,C.c_char_p)
closedir=function('closedir',C.c_int,C.c_void_p)
close=function('close',C.c_int,C.c_int)
dup=function('dup',C.c_int,C.c_int)
dup2=function('dup2',C.c_int,C.c_int,C.c_int)
dup3=function('dup3',C.c_int,C.c_int,C.c_int,C.c_int)
fcntl=function('fcntl',C.c_int,C.c_int,C.c_int,C.c_void_p)
ioctl=function('ioctl',C.c_int,C.c_int,C.c_int,C.c_void_p)
raw=function('raw_syscall',C.c_long,*([C.c_long]*7))
libcall=function('syscall',C.c_long,*([C.c_long]*7))
epoll_create=function('epoll_create1',C.c_int,C.c_int)
epoll_ctl=function('epoll_ctl',C.c_int,C.c_int,C.c_int,C.c_int,C.c_void_p)
epoll_wait=function('epoll_wait',C.c_int,C.c_int,C.c_void_p,C.c_int,C.c_int)
class Epoll(C.Structure):_fields_=[('events',C.c_uint32),('padding',C.c_uint32),('data',C.c_uint64)]
class Iov(C.Structure):_fields_=[('base',C.c_void_p),('size',C.c_size_t)]
readv=function('readv',C.c_ssize_t,C.c_int,C.POINTER(Iov),C.c_int)
def syscall(number,*args):return raw(number,*args,*([0]*(6-len(args))))
def events(fd,reader=read):
    data=C.create_string_buffer(8192)
    count=reader(fd,data,len(data))
    assert count>0,(count,C.get_errno())
    result=[];offset=0
    while offset<count:
        wd,mask,cookie,length=struct.unpack_from('<iIII',data.raw,offset)
        result.append((wd,mask,data.raw[offset+16:offset+16+length].rstrip(b'\0')))
        assert cookie==0
        offset+=16+length
    assert offset==count
    return result
with tempfile.TemporaryDirectory(prefix='inotify-shim-') as temp:
    p=Path(temp)/'watched';p.write_bytes(b'fixture')
    q=Path(temp)/'other';q.write_bytes(b'other')
    filename=os.fsencode(p);dirname=os.fsencode(temp)
    fd=init(0x80800);assert fd>=0
    assert init(1)==-1 and C.get_errno()==22
    assert add(fd,filename,2)==-1 and C.get_errno()==95 # Linux EOPNOTSUPP
    assert syscall(27,fd,C.cast(C.c_char_p(filename),C.c_void_p).value,2)==-95
    assert libcall(27,fd,C.cast(C.c_char_p(filename),C.c_void_p).value,2,0,0,0)==-1 and C.get_errno()==95
    wd=add(fd,filename,0x80000020);assert wd>0
    filefd=opened(filename,0,0);assert filefd>=0;close(filefd)
    assert select.select([fd],[],[],0)[0]==[fd]
    ep=epoll_create(0);registration=Epoll(1,0,123)
    assert epoll_ctl(ep,1,fd,C.byref(registration))==0
    received=Epoll();assert epoll_wait(ep,C.byref(received),1,0)==1 and received.data==123
    queued=C.c_int();assert ioctl(fd,0x541b,C.byref(queued))==0 and queued.value==32
    assert [e[1] for e in events(fd)]==[0x20,0x8000]
    data=C.create_string_buffer(32)
    assert read(fd,data,32)==-1 and C.get_errno()==11 # Linux EAGAIN
    assert syscall(63,fd,C.addressof(data),32)==-11
    # Alternate read entry points all drain complete Linux records.
    for method in ('read_chk','readv','raw_readv'):
        wd=add(fd,filename,0x80000020);filefd=opened(filename,0,0);close(filefd)
        if method=='read_chk':count=checked(fd,data,32,32)
        else:
            iov=(Iov*2)(Iov(C.addressof(data),7),Iov(C.addressof(data)+7,25))
            count=readv(fd,iov,2) if method=='readv' else syscall(65,fd,C.addressof(iov),2)
        assert count==32,(method,count,C.get_errno())
        assert struct.unpack_from('<iIII',data.raw)[0]==wd
    # fopen / relative openat / raw openat notify once, only after success.
    libc.fclose.argtypes=[C.c_void_p]
    for method in ('fopen','openat','raw_openat'):
        wd=add(fd,filename,0x80000020)
        if method=='fopen':stream=fopen(filename,b'r');assert stream;libc.fclose(stream)
        else:
            directory=os.open(temp,os.O_RDONLY)
            leaf=C.create_string_buffer(b'watched')
            filefd=openat(directory,b'watched',0,0) if method=='openat' else syscall(56,directory,C.addressof(leaf),0,0)
            assert filefd>=0;close(filefd);os.close(directory)
        assert events(fd)[0][0]==wd
    wd=add(fd,dirname,0x80000020);directory=opendir(dirname);assert directory;closedir(directory)
    assert events(fd)[0][1]==0x40000020
    # Failed opens and host bookkeeping must not generate guest events.
    wd=add(fd,filename,0x20)
    assert opened(filename+b'-missing',0,0)==-1
    assert read(fd,data,32)==-1 and C.get_errno()==11
    # All descriptor duplication faces share watches, including fcntl variants.
    aliases=[dup(fd),fcntl(fd,0,C.c_void_p(0)),fcntl(fd,1030,C.c_void_p(0))]
    target=init(0x800);assert dup2(fd,target)==target;aliases.append(target)
    target=init(0x800);assert dup3(fd,target,0x80000)==target;aliases.append(target)
    assert all(alias>=0 for alias in aliases)
    close(fd)
    for alias in aliases:
        filefd=opened(filename,0,0);close(filefd);assert events(alias)[0][0]==wd
    assert syscall(28,aliases[0],wd)==0
    assert events(aliases[0])[0][1]==0x8000
    for alias in aliases:assert syscall(57,alias)==0
    close(ep)
    assert read(-1,data,32)==-1 and C.get_errno()==9
    # Removing an invalid watch and raw invalid flags use the same errno face.
    assert syscall(26,1)==-22
print('PASS: real native open/openat/fopen/opendir hooks, checked/readv/raw reads, Linux errno, poll/epoll and all dup/close routes')
