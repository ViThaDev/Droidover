#!/usr/bin/env python3
"""Check the guest file allocation exports used by Realm."""
import ctypes
import os
from pathlib import Path
import sys
import tempfile


shim = ctypes.CDLL(str(Path(sys.argv[1]).resolve()), use_errno=True)
allocate = shim.__macapk_arm64_posix_fallocate
allocate.argtypes = [ctypes.c_int, ctypes.c_int64, ctypes.c_int64]
allocate.restype = ctypes.c_int
allocate64 = shim.__macapk_arm64_posix_fallocate64
allocate64.argtypes = allocate.argtypes
allocate64.restype = ctypes.c_int

with tempfile.TemporaryDirectory(prefix="macapk-fallocate-") as directory:
    path = Path(directory) / "realm-fixture"
    path.write_bytes(b"fixture")
    with path.open("r+b") as handle:
        fd = handle.fileno()
        ctypes.set_errno(4)
        assert allocate(fd, 0, 8192) == 0
        assert ctypes.get_errno() == 4
        assert allocate64(fd, 4096, 8192) == 0
        assert os.fstat(fd).st_size == 12288
        assert handle.read() == b"fixture" + bytes(12281)
        assert allocate(fd, (1 << 63) - 1, 2) == 22  # Linux EINVAL
        assert allocate(fd, 0, 0) == 22
        assert ctypes.get_errno() == 4

    with path.open("rb") as handle:
        assert allocate(handle.fileno(), 0, 4096) == 9  # Linux EBADF
    assert allocate(-1, 0, 4096) == 9

print("PASS: Realm allocation exports extend files, preserve data and report Linux errors")
