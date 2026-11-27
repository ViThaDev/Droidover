#!/usr/bin/env python3
"""Refresh only Authenticator's standalone launcher; never touch app data.

Run after installing the matching protected package. Dry-run unless --apply.
The original executable is retained in the workspace for rollback.
"""
import argparse
import hashlib
import os
from pathlib import Path
import plistlib
import stat
import subprocess
import tempfile

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--apply', action='store_true')
args = parser.parse_args()
repo = Path(__file__).resolve().parent.parent
bundle = Path('/Applications/Authenticator.app')
source = Path('/Library/Application Support/Mac.apk/ProtectedAccounts/Resources/appstub/MacApkAppStub')
info = plistlib.loads((bundle / 'Contents/Info.plist').read_bytes())
assert info.get('MacapkPackage') == 'com.google.android.apps.authenticator2', 'Unexpected app package'
assert info.get('CFBundleExecutable') == 'Authenticator', 'Unexpected launcher name'
destination = bundle / 'Contents/MacOS/Authenticator'
for node in (destination, *destination.parents):
    assert not node.is_symlink(), 'Refusing a symlink launch target'
for node in (source, *source.parents):
    metadata = node.stat()
    assert metadata.st_uid == 0 and not metadata.st_mode & 0o022, 'Protected source must be administrator-owned'
subprocess.run(['/usr/bin/codesign', '--verify', '--strict', str(source)], check=True)
old = destination.read_bytes()
new = source.read_bytes()
print('Verified Authenticator and protected launcher template.')
if old == new:
    print('Authenticator launcher is already current.')
elif args.apply:
    recovery = repo / 'test-runs/protected-accounts/launcher-copy-archives.noindex'
    recovery.mkdir(parents=True, exist_ok=True)
    backup = recovery / ('Authenticator-' + hashlib.sha256(old).hexdigest() + '.stub')
    if not backup.exists():
        backup.write_bytes(old)
        backup.chmod(0o755)
    assert backup.read_bytes() == old, 'Launcher backup verification failed'
    descriptor, temporary = tempfile.mkstemp(prefix='.protected-launch-', dir=destination.parent)
    try:
        with os.fdopen(descriptor, 'wb') as output:
            output.write(new)
            output.flush()
            os.fsync(output.fileno())
            os.fchmod(output.fileno(), stat.S_IMODE(destination.stat().st_mode))
        subprocess.run(['/usr/bin/codesign', '--verify', '--strict', temporary], check=True)
        os.replace(temporary, destination)
        assert destination.read_bytes() == new
    finally:
        if os.path.exists(temporary):
            os.unlink(temporary)
    print('Updated only Authenticator launcher; original executable retained for rollback.')
else:
    print('Dry-run: ready to update only Contents/MacOS/Authenticator after installation.')
