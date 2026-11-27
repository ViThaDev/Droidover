#!/usr/bin/env python3
"""Exercise the built looper exports with a Realm-shaped callback registration."""
import ctypes as C
import os
from pathlib import Path
import sys
import threading
import time

root = Path(__file__).resolve().parents[1]
library = Path(sys.argv[1]) if len(sys.argv) > 1 else root / 'runtime/build/bin/libmacapk-bionic-shim.dylib'
shim = C.CDLL(str(library.resolve()))
def native(name, result, *args):
    f = getattr(shim, name)
    f.restype, f.argtypes = result, list(args)
    return f
prepare = native('__macapk_arm64_ALooper_prepare', C.c_void_p, C.c_int)
add = native('__macapk_arm64_ALooper_addFd', C.c_int, C.c_void_p, C.c_int,
             C.c_int, C.c_int, C.c_void_p, C.c_void_p)
remove = native('__macapk_arm64_ALooper_removeFd', C.c_int, C.c_void_p, C.c_int)
poll = native('__macapk_looper_native_poll', None, C.c_void_p, C.c_int)
busy = native('__macapk_looper_poll_plain_fds', None, C.c_void_p)
CB = C.CFUNCTYPE(C.c_int, C.c_int, C.c_int, C.c_void_p)
owner = threading.get_ident()
seen = []
@CB
def callback(fd, events, data):
    seen.append((threading.get_ident(), events, data))
    os.read(fd, 1)
    return 0

looper = prepare(0)
readfd, writefd = os.pipe()
try:
    assert add(looper, readfd, -2, 1, callback, C.c_void_p(123)) == 1
    os.write(writefd, b'x')
    # A foreign poll, including before the owner's first poll, cannot adopt a
    # database callback. Give the former detached feeder ample time to race.
    foreign = threading.Thread(target=lambda: poll(looper, 0))
    foreign.start(); foreign.join()
    time.sleep(.08)
    assert seen == [], seen
    busy(looper)
    assert seen == [(owner, 1, 123)], seen
    os.write(writefd, b'x')
    poll(looper, 0)
    assert len(seen) == 1, 'callback returning zero must be removed'
    # Replacement and explicit removal before delivery.
    assert add(looper, readfd, -2, 1, callback, C.c_void_p(456)) == 1
    assert add(looper, readfd, -2, 1, callback, C.c_void_p(789)) == 1
    poll(looper, 0)
    assert seen[-1] == (owner, 1, 789), seen
    assert add(looper, readfd, -2, 1, callback, C.c_void_p(1)) == 1
    remove(looper, readfd)
    os.write(writefd, b'x')
    poll(looper, 0)
    assert len(seen) == 2
finally:
    remove(looper, readfd)
    os.close(readfd); os.close(writefd)
print('PASS: startup affinity, foreign polling, busy delivery, replacement and removal')
