#!/usr/bin/env python3
"""Materialize internal JRE license links before signing the test launcher.

The protected install rejects symlinks. Doing this before signing preserves
exactly the same executable/resource signature when the app is copied there.
"""
from pathlib import Path
import plistlib
import sys

bundle = Path(sys.argv[1]).resolve()
info = plistlib.loads((bundle / 'Contents/Info.plist').read_bytes())
if info.get('CFBundleIdentifier') not in ('org.macapk.protected.manager', 'org.macapk.launcher'):
    raise SystemExit('Only the Mac.apk manager may be prepared')
for path in bundle.rglob('*'):
    if not path.is_symlink():
        continue
    target = path.resolve(strict=True)
    if not target.is_relative_to(bundle) or not target.is_file():
        raise SystemExit('Candidate contains an unsupported external or directory link')
    data, mode = target.read_bytes(), target.stat().st_mode & 0o777
    path.unlink()
    path.write_bytes(data)
    path.chmod(mode)
