#!/usr/bin/env python3
"""Check installed-payload presentation without launching or touching user data."""
from pathlib import Path
import plistlib
import subprocess
root = Path(__file__).resolve().parents[1] / 'build/protected-account-package/root'
guests = root / 'Library/Application Support/Mac.apk/ProtectedAccounts/Guests'
for name, package in [('Messages', 'com.google.android.apps.messaging'),
                      ('Authenticator', 'com.google.android.apps.authenticator2')]:
    matches = list(guests.glob('*/*/' + name + '.app'))
    assert len(matches) == 1, matches
    app = matches[0]
    info = plistlib.loads((app / 'Contents/Info.plist').read_bytes())
    assert info['MacApkPackage'] == package and info['MacApkProtectedGuest'] is True
    assert info['CFBundleName'] == name and info['LSUIElement'] is False
    assert info['CFBundleIconFile'] == 'AppIcon'
    assert (app / 'Contents/Resources/AppIcon.png').stat().st_size > 0
    for language in ('Base', 'en'):
        assert f'"{name}"' in (app / f'Contents/Resources/{language}.lproj/InfoPlist.strings').read_text()
    wrapper = root / f'Applications/{name}.app'
    launch = plistlib.loads((wrapper / 'Contents/Info.plist').read_bytes())
    assert launch['LSUIElement'] is True, 'The handoff launcher must not get a Dock tile'
    assert launch['MacapkPackage'] == package
    for bundle in (app, wrapper):
        subprocess.run(['codesign', '--verify', '--strict', str(bundle)], check=True)
    assert not (app.parent.parent / (app.parent.name + '.app')).exists()
print('PASS: one visible guest per app, named bundles, preserved icons and identifiers, signed hidden launchers')
