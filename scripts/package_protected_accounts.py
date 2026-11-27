#!/usr/bin/env python3
"""Stage a self-contained account-service package; never install or read accounts."""
import os
import hashlib
import json
import plistlib
import re
import pathlib
import shutil
import subprocess
import sys
import shlex
import zipfile

repo = pathlib.Path(__file__).resolve().parent.parent
production = '--production' in sys.argv[1:]
arguments = [arg for arg in sys.argv[1:] if arg != '--production']
app = pathlib.Path(arguments[0]).resolve() if arguments else repo / 'build/Droidover.app'
contents = app / 'Contents'
expected = 'org.droidover.launcher' if production else 'org.macapk.protected.manager'
if plistlib.loads((contents / 'Info.plist').read_bytes()).get('CFBundleIdentifier') != expected:
    raise SystemExit('Launcher identity does not match package mode')
subprocess.run(['/usr/bin/codesign','--verify','--strict','--deep',str(app)],check=True)
stage = repo / 'build/protected-account-package'
if stage.exists():
    shutil.rmtree(stage)
root = stage / 'root/Library/Application Support/Mac.apk/ProtectedAccounts'
root.mkdir(parents=True)

def copy(source, destination):
    if source.is_dir():
        shutil.copytree(source, destination, symlinks=False)
    else:
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, destination)

copy(contents / 'Resources', root / 'Resources')
copy(contents / 'bin', root / 'bin')
copy(contents / 'lib', root / 'lib')
(root / 'manager-version').write_text(plistlib.loads((contents / 'Info.plist').read_bytes())['CFBundleShortVersionString'] + '\n')
if production:
    destination = stage / 'root/Applications/Droidover.app'
    destination.parent.mkdir(parents=True)
    copy(app, destination)
else:
    copy(app, root / 'manager/Mac.apk Protected Test.app')
# Optional APK paths build immutable per-app App Sandbox bundles. The shared
# account vault is never read while preparing this package.
installed = '/Library/Application Support/Mac.apk/ProtectedAccounts'

def package_arm64_libraries(parts, guest, runtime_contents, work):
    # Verify the APK set before calling this. Seal the translated code into the
    # installed guest so its sandbox never has to create a Mach-O to load.
    output = guest / 'Contents/Frameworks/MacApkGuestLibraries'
    output.mkdir(parents=True)
    translation_input = work / 'native-input'
    translation_input.mkdir()
    shim_dir = runtime_contents / 'bin'
    for part in parts:
        with zipfile.ZipFile(part) as archive:
            for entry in archive.infolist():
                if not re.fullmatch(r'lib/arm64-v8a/lib[A-Za-z0-9_.+-]+\.so', entry.filename):
                    continue
                source = translation_input / pathlib.PurePosixPath(entry.filename).name
                library = output / (source.stem + '.dylib')
                if source.exists():
                    raise SystemExit(f'Duplicate arm64 library: {source.name}')
                with archive.open(entry) as stream, source.open('xb') as target:
                    shutil.copyfileobj(stream, target)
                subprocess.run([str(shim_dir / 'macapk-translator'), '--in', str(source),
                                '--out', str(library), '--shim-dir', installed + '/bin'],
                               env={'PATH': '/usr/bin:/bin', 'MACAPK_ARM64_EMBED_BLOB': '1'},
                               timeout=120, check=True)
                subprocess.run(['/usr/bin/codesign', '--verify', '--strict', str(library)], check=True)
    if not any(output.iterdir()):
        raise SystemExit('The Play Store has no arm64 libraries to package')

retired_guest_bundles = []
wrapped_launchers = []
for argument in arguments[1:]:
    source = pathlib.Path(argument).resolve()
    scratch = stage / 'verified-apk-input'
    if scratch.exists():
        shutil.rmtree(scratch)
    scratch.mkdir()
    members = [source]
    if source.name == 'base.apk':
        members += sorted(source.parent.glob('split_*.apk'))
    for part in members:
        shutil.copy2(part, scratch / part.name)
    def describe(apk):
        task = subprocess.run([str(contents / 'Resources/macapk-runtime'), '--gms', 'protected-worker'],
                              input=json.dumps({'op':'describe-apk', 'apk':str(apk)}), text=True,
                              stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                              env={'PATH':'/usr/bin:/bin', 'MACAPK_LOG_LEVEL':'7'}, timeout=60, check=True)
        rows = [json.loads(line) for line in task.stdout.splitlines() if line.startswith('{')]
        if not rows or rows[-1].get('ok') is not True:
            raise SystemExit('APK contents or signer could not be verified')
        return rows[-1]
    identity = describe(scratch / source.name)
    key = hashlib.sha256(json.dumps([identity['package'],identity['signer']], separators=(',',':')).encode()).hexdigest()
    package_digest = identity['apkDigest']
    if not re.fullmatch('[0-9a-f]{64}', package_digest):
        raise SystemExit('Invalid verified APK digest')
    display_name = {'com.google.android.apps.authenticator2': 'Authenticator',
                    'com.google.android.apps.messaging': 'Messages'}.get(identity['package'])
    if display_name:
        app = root / 'Guests' / key / package_digest / (display_name + '.app')
        retired_guest_bundles.append((installed + '/Guests/' + key + '/' + package_digest + '.app',
                                     installed + '/Guests/' + key + '/' + package_digest + '/' + display_name + '.app'))
    else:
        app = root / 'Guests' / key / (package_digest + '.app')
    copy(scratch, app / 'Contents/app')
    if identity['package'] == 'com.android.vending':
        package_arm64_libraries([scratch / part.name for part in members], app, contents, scratch)
    executable = app / 'Contents/MacOS/macapk-runtime'
    copy(root / 'Resources/macapk-runtime', executable)
    identifier = 'org.macapk.guest.' + key
    metadata = {'CFBundleExecutable':'macapk-runtime', 'CFBundleIdentifier':identifier,
                'CFBundlePackageType':'APPL', 'CFBundleName':identity['package'],
                'LSUIElement':True,
                'NSHighResolutionCapable':True, 'MacApkProtectedGuest':True,
                'NSCameraUsageDescription':'This isolated Android app uses the camera when you ask it to scan a code.',
                'NSMicrophoneUsageDescription':'This isolated Android app uses the microphone when you request recording.',
                'MacApkBaseApk':source.name, 'MacApkPackage':identity['package'],
                'MacApkSigner':identity['signer'], 'MacApkApkDigest':package_digest}
    if display_name:
        # Match BundleDisplayName's regular-app convention: the unlocalized
        # display name matches the physical file, then LaunchServices resolves
        # the user-facing name through InfoPlist.strings. Otherwise the Dock
        # falls back to the fingerprint-based filename.
        metadata.update({'CFBundleName':display_name, 'CFBundleDisplayName':app.stem,
                         'LSHasLocalizedDisplayName':True, 'CFBundleDevelopmentRegion':'en',
                         'LSUIElement':False})
        for language in ('Base', 'en'):
            strings = app / 'Contents/Resources' / (language + '.lproj') / 'InfoPlist.strings'
            strings.parent.mkdir(parents=True, exist_ok=True)
            strings.write_text(f'"CFBundleDisplayName" = "{display_name}";\n"CFBundleName" = "{display_name}";\n')
        # Presentation assets only; APK/signer verification above remains the
        # authority for account access. Preserve the existing app's icon.
        presentation = pathlib.Path('/Applications') / (display_name + '.app') / 'Contents'
        if not presentation.joinpath('Info.plist').exists() and source.parent.name == 'app' and source.parent.parent.name == 'Contents':
            presentation = source.parent.parent
        presentation_info = plistlib.loads(presentation.joinpath('Info.plist').read_bytes()) if presentation.joinpath('Info.plist').exists() else {}
        if (presentation_info.get('MacapkPackage') or presentation_info.get('MacApkPackage')) == identity['package']:
            for filename in ['AppIcon.icns', 'AppIcon.png']:
                icon = presentation / 'Resources' / filename
                if icon.is_file() and not icon.is_symlink() and icon.stat().st_size <= 4*1024*1024:
                    copy(icon, app / 'Contents/Resources' / filename)
            if app.joinpath('Contents/Resources/AppIcon.icns').exists(): metadata['CFBundleIconFile']='AppIcon'
    usage = plistlib.loads((repo / 'runtime/macapk-runtime-info.plist').read_bytes())
    for name, value in usage.items():
        if name.endswith('UsageDescription'):
            metadata.setdefault(name, value)
    (app / 'Contents/Info.plist').write_bytes(plistlib.dumps(metadata))
    entitlements = plistlib.loads((repo / 'runtime/scripts/jit-entitlements.plist').read_bytes())
    entitlements.update({'com.apple.security.app-sandbox':True,
                         'com.apple.security.network.client':True,
                         'com.apple.security.network.server':True,
                         'com.apple.security.files.user-selected.read-write':True,
                         'com.apple.security.device.microphone':True,
                         'com.apple.security.temporary-exception.files.absolute-path.read-only':[installed + '/']})
    entitlement_path = stage / ('guest-' + key + '.entitlements')
    entitlement_path.write_bytes(plistlib.dumps(entitlements))
    # Per-app code is immutable. All dynamic libraries are administrator-owned
    # shared resources; writable container libraries cannot replace dependencies.
    load_commands = subprocess.check_output(['/usr/bin/otool','-l',str(executable)], text=True)
    paths = re.findall(r'cmd LC_RPATH\n.*?path (.*?) \(offset', load_commands, re.S)
    subprocess.run(['/usr/bin/codesign','--remove-signature',str(executable)], check=True)
    for path in paths:
        subprocess.run(['/usr/bin/install_name_tool','-delete_rpath',path,str(executable)], check=True)
    for path in [installed+'/Resources', installed+'/Resources/jre/lib', installed+'/Resources/jre/lib/server']:
        subprocess.run(['/usr/bin/install_name_tool','-add_rpath',path,str(executable)], check=True)
    subprocess.run(['/usr/bin/codesign','--force','--sign','-','--options','runtime','--identifier',identifier,
                    '--entitlements',str(entitlement_path),str(app)], check=True)
    # Refresh an existing ordinary launcher with the protected-session-capable
    # stub. Package only APKs/presentation files, never the user's app databases.
    presentation = next((parent for parent in source.parents
                         if parent.suffix == '.app' and parent.parent == pathlib.Path('/Applications')), None)
    if production and presentation is not None:
        original = plistlib.loads((presentation / 'Contents/Info.plist').read_bytes())
        if original.get('MacapkPackage') != identity['package']:
            raise SystemExit('Existing launcher does not match the verified APK')
        executable_name = original.get('CFBundleExecutable', '')
        if not executable_name or pathlib.Path(executable_name).name != executable_name or executable_name in ('.', '..'):
            raise SystemExit('Invalid existing launcher executable')
        launcher = stage / 'root/Applications' / presentation.name
        launcher_contents = launcher / 'Contents'
        launcher_contents.mkdir(parents=True)
        # This stub only hands off to the isolated app; it has no window.
        original['LSUIElement'] = True
        (launcher_contents / 'Info.plist').write_bytes(plistlib.dumps(original))
        copy(contents / 'Resources/appstub/MacApkAppStub', launcher_contents / 'MacOS' / executable_name)
        inputs = launcher_contents / 'app/~~protected' / (identity['package'] + '-protected')
        copy(scratch, inputs)
        for filename in ('AppIcon.icns', 'AppIcon.png'):
            icon = presentation / 'Contents/Resources' / filename
            if icon.is_file() and not icon.is_symlink() and icon.stat().st_size <= 4*1024*1024:
                copy(icon, launcher_contents / 'Resources' / filename)
        subprocess.run(['/usr/bin/codesign', '--force', '--sign', '-', '--identifier',
                        original['CFBundleIdentifier'], str(launcher)], check=True)
        wrapped_launchers.append('/Applications/' + presentation.name)
    print('Prepared isolated app: ' + identity['package'])

# No writable ACLs, external links, or machine-local dynamic-library paths.
payload = stage / 'root'
subprocess.run(['/bin/chmod', '-RN', str(payload)], check=True)
for path in [payload, *payload.rglob('*')]:
    if path.is_symlink():
        raise SystemExit('Package must contain no symlinks')
    path.chmod(0o755 if path.is_dir() or os.access(path, os.X_OK) else 0o644)
if production and (stage / 'root/Applications/Droidover.app').exists():
    # Dereferencing JRE legal symlinks invalidates the copied bundle's seal; re-seal before verification.
    subprocess.run(['/usr/bin/codesign', '--force', '--options', 'runtime', '--sign', '-',
                    '--entitlements', str(repo / 'runtime/scripts/jit-entitlements.plist'),
                    '--identifier', 'org.droidover.launcher',
                    str(stage / 'root/Applications/Droidover.app')], check=True)
for path in [payload, *payload.rglob('*')]:
    if path.is_file():
        description = subprocess.check_output(['/usr/bin/file', '-b', str(path)], text=True)
        if 'Mach-O' in description:
            deps = subprocess.check_output(['/usr/bin/otool', '-L', str(path)], text=True)
            for row in deps.splitlines():
                if not row.startswith('\t'):
                    continue  # Universal Mach-O has a header for every slice.
                dep = row.strip().split(' (', 1)[0]
                if not dep.startswith(('/System/', '/usr/lib/', '@rpath/', '@executable_path/', '@loader_path/')):
                    raise SystemExit(f'External dependency in {path.relative_to(payload)}: {dep}')
            subprocess.run(['/usr/bin/codesign', '--verify', '--strict', str(path)], check=True)
# Installer sets all payload ownership to root. A failed postflight never starts
# the broker, never accesses Keychain, and is shown by macOS Installer.
scripts = stage / 'scripts'
scripts.mkdir()
copy(root / 'Resources/macapk-accounts', scripts / 'account-update')
pre = scripts / 'preinstall'
pre.write_text('''#!/bin/sh
set -eu
here="$(/usr/bin/dirname "$0")"
exec "$here/account-update" --stop-installed
''')
pre.chmod(0o755)
post = scripts / 'postinstall'
post.write_text('''#!/bin/sh
set -eu
root="/Library/Application Support/Mac.apk/ProtectedAccounts"
"$root/Resources/macapk-accounts" --check-installation
''' + ('''
# Retire only the administrator-installed test launcher, after the normal
# installation has passed validation. Keep guest containers and Keychain data.
old="$root/manager/Mac.apk Protected Test.app"
if [ -d "$old" ] && [ ! -L "$old" ]; then
    id=$(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "$old/Contents/Info.plist")
    if [ "$id" = "org.macapk.protected.manager" ]; then /bin/rm -rf "$old"; fi
fi
/bin/rmdir "$root/manager" 2>/dev/null || true
''' if production else '') + (('''
console_user=$(/usr/bin/stat -f '%Su' /dev/console 2>/dev/null || true)
case "$console_user" in
    ''|root|loginwindow|_mbsetupuser) console_user='' ;;
esac
''' + ''.join(
    '# Keep per-app handoff wrappers user-owned so Mac.apk can update or uninstall them.\n'
    'app=' + shlex.quote(app) + '\n'
    'if [ -n "$console_user" ] && [ -d "$app" ] && [ ! -L "$app" ]; then\n'
    '    /usr/sbin/chown -RP "$(/usr/bin/id -u "$console_user"):$(/usr/bin/id -g "$console_user")" "$app"\n'
    'fi\n'
    for app in wrapped_launchers)) if wrapped_launchers else '') + ''.join(
    '\n# Retire only the previous immutable guest wrapper, never its container.\n'
    'old=' + shlex.quote(old) + '\nnew=' + shlex.quote(new) + '\n'
    'if [ -d "$old" ] && [ ! -L "$old" ] && [ -d "$new" ]; then\n'
    '    /usr/bin/codesign --verify --strict "$new"\n'
    '    /bin/rm -rf "$old"\nfi\n'
    for old, new in retired_guest_bundles))
post.chmod(0o755)
components = stage / 'components.plist'
subprocess.run(['/usr/bin/pkgbuild', '--analyze', '--root', str(stage / 'root'), str(components)], check=True)
configuration = plistlib.loads(components.read_bytes())
for component in configuration:
    component['BundleIsRelocatable'] = False
    component['BundleHasStrictIdentifier'] = True
    component['BundleOverwriteAction'] = 'upgrade'
components.write_bytes(plistlib.dumps(configuration))
package = repo / ('build/Droidover-Account-Support.pkg' if production else 'build/Mac.apk-ProtectedAccounts.pkg')
subprocess.run(['/usr/bin/pkgbuild', '--root', str(stage / 'root'), '--scripts', str(scripts),
                '--component-plist', str(components), '--ownership', 'recommended', '--identifier', 'org.macapk.protected-accounts',
                '--version', '2.48', str(package)], check=True)
print(f'Prepared (not installed): {package}')
