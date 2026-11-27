#!/usr/bin/env python3
"""Exercise production APK validation and rejection before any install writes."""
import io
import json
import os
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
RUNTIME = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else ROOT / 'runtime/build/bin/macapk-runtime'
ANDROID = 'http://schemas.android.com/apk/res/android'


def manifest(split='', required='', provided='', dependency='', config='', split_required=False,
             package='test.complete', version=1, utf8=True, metadata_required=False):
    pool = []
    def index(value):
        if value not in pool:
            pool.append(value)
        return pool.index(value)
    def attr(name, value):
        ns = 0xffffffff if name in ('package', 'split', 'configForSplit') else index(ANDROID)
        name_id = index(name)
        if isinstance(value, bool):
            raw, kind, typed = 0xffffffff, 0x12, 0xffffffff if value else 0
        elif isinstance(value, int):
            raw, kind, typed = 0xffffffff, 0x10, value
        else:
            raw, kind, typed = 0xffffffff, 3, index(value)  # exercise typed strings without raw values
        return struct.pack('<IIIHBBI', ns, name_id, raw, 8, 0, kind, typed)
    def start(tag, attrs=()):
        tag_id = index(tag)
        attrs = b''.join(attr(n, v) for n, v in attrs)
        return struct.pack('<HHIII', 0x102, 16, 36 + len(attrs), 1, 0xffffffff) + struct.pack(
            '<IIHHHHHH', 0xffffffff, tag_id, 20, 20, len(attrs)//20, 0, 0, 0) + attrs
    def end(tag):
        return struct.pack('<HHIIIII', 0x103, 16, 24, 1, 0xffffffff, 0xffffffff, index(tag))
    attrs = [('package', package), ('versionCode', version)]
    if split: attrs += [('split', split)]
    if required: attrs += [('requiredSplitTypes', required)]
    if provided: attrs += [('splitTypes', provided)]
    if config: attrs += [('configForSplit', config)]
    if split_required: attrs += [('isSplitRequired', True)]
    body = start('manifest', attrs)
    if dependency:
        body += start('uses-split', [('name', dependency)]) + end('uses-split')
    body += start('application')
    if metadata_required:
        body += start('meta-data', [('name', 'com.android.vending.splits.required'), ('value', True)]) + end('meta-data')
    body += end('application') + end('manifest')
    strings, offsets = b'', []
    for value in pool:
        offsets.append(len(strings))
        if utf8:
            encoded = value.encode()
            strings += bytes((len(value), len(encoded))) + encoded + b'\0'
        else:
            strings += struct.pack('<H', len(value)) + value.encode('utf-16le') + b'\0\0'
    strings += bytes((-len(strings)) % 4)
    sp = struct.pack('<HHIIIIII', 1, 28, 28+len(offsets)*4+len(strings), len(offsets), 0,
                     256 if utf8 else 0, 28+len(offsets)*4, 0)
    sp += b''.join(struct.pack('<I', o) for o in offsets) + strings
    return struct.pack('<HHI', 3, 8, 8+len(sp)+len(body)) + sp + body


def apk(xml):
    out = io.BytesIO()
    with zipfile.ZipFile(out, 'w') as z:
        z.writestr('AndroidManifest.xml', xml)
    return out.getvalue()


def run(path, valid, missing_types=(), missing_names=()):
    result = subprocess.run([str(RUNTIME), '--validate-apk', str(path)], capture_output=True, text=True, timeout=30)
    data = json.loads(result.stdout)
    assert data['valid'] == valid and result.returncode == (0 if valid else 1), (path.name, result, data)
    assert data['missingSplitTypes'] == list(missing_types), data
    assert data['missingSplits'] == list(missing_names), data
    return data


def main():
    with tempfile.TemporaryDirectory(prefix='apk-completeness-') as temp:
        root = Path(temp)
        def save(name, **kwargs):
            path = root/name
            path.write_bytes(apk(manifest(**kwargs)))
            return path
        standalone = save('standalone.apk')
        run(standalone, True)  # no native libraries is legitimate
        run(save('utf16.apk', utf8=False), True)
        run(save('base-only.apk', required='base__abi,base__density'), False,
            ('base__abi', 'base__density'))
        run(save('flag.apk', split_required=True), False, missing_names=('required configuration split',))
        run(save('metadata.apk', metadata_required=True), False, missing_names=('required configuration split',))
        run(save('dependency.apk', dependency='feature'), False, missing_names=('feature',))
        split = save('split-only.apk', split='config.arm64_v8a', provided='base__abi')
        assert run(split, False)['code'] == 'INSTALL_FAILED_INVALID_APK'
        base = apk(manifest(required='base__abi,base__density', split_required=True))
        abi = apk(manifest(split='config.arm64_v8a', provided='base__abi'))
        density = apk(manifest(split='config.xhdpi', provided='base__density'))
        def bundle(name, members):
            p = root/name
            with zipfile.ZipFile(p, 'w') as z:
                for key, value in members.items(): z.writestr(key, value)
            return p
        for ext in ('apkm', 'xapk', 'apks'):
            run(bundle('complete.'+ext, {'base.apk':base, 'split_config.arm64_v8a.apk':abi,
                                       'split_config.xhdpi.apk':density}), True)
        run(bundle('abi-only.apkm', {'base.apk':base,'split_config.arm64_v8a.apk':abi}), False, ('base__density',))
        run(bundle('density-only.apkm', {'base.apk':base,'split_config.xhdpi.apk':density}), False, ('base__abi',))
        run(bundle('universal.apks', {'universal.apk':apk(manifest()), 'standalones/other.apk':base}), True)
        run(bundle('bundletool.apks', {'splits/base-master.apk':base,
            'splits/base-arm64_v8a.apk':abi, 'splits/base-xhdpi.apk':density}), True)
        run(bundle('feature.apkm', {'base.apk':apk(manifest(dependency='feature')),
            'split_feature.apk':apk(manifest(split='feature'))}), True)
        run(bundle('missing-feature.apkm', {'base.apk':apk(manifest()),
            'split_config.apk':apk(manifest(split='config.feature', config='feature'))}), False, missing_names=('feature',))
        for name, xml in [('package',manifest(package='other.app',split='config.xhdpi')),
                          ('version',manifest(version=2,split='config.xhdpi')),
                          ('duplicate',manifest(split='config.arm64_v8a'))]:
            run(bundle(name+'.apkm', {'base.apk':base,'split_a.apk':abi,'split_b.apk':apk(xml)}), False)
        malformed = root/'malformed.apk'
        for value in (b'', b'not xml', manifest()[:-8], manifest().replace(b'manifest',b'bad-name',1)):
            malformed.write_bytes(apk(value))
            assert run(malformed, False)['code'] == 'INSTALL_FAILED_INVALID_APK'
        corrupted = bytearray(manifest())
        struct.pack_into('<I', corrupted, 16, 0xffffffff)  # string count
        malformed.write_bytes(apk(corrupted)); run(malformed, False)
        installed = root/'installed'; installed.mkdir()
        (installed/'base.apk').write_bytes(base)
        run(installed/'base.apk', False, ('base__abi','base__density'))
        (installed/'split_config.arm64_v8a.apk').write_bytes(abi)
        (installed/'split_config.xhdpi.apk').write_bytes(density)
        run(installed/'base.apk', True)
        (installed/'split_config.xhdpi.apk').unlink()
        run(installed/'base.apk', False, ('base__density',))
        # A rejected --extract-only must not create even the target Android root.
        target = root/'untouched'
        result = subprocess.run([str(RUNTIME), '--apk', str(root/'base-only.apk'),
            '--android-root', str(target), '--extract-only'], capture_output=True, text=True)
        assert result.returncode == 1 and 'INSTALL_FAILED_MISSING_SPLIT' in result.stderr
        assert not target.exists()
        print('PASS: standalone, complete bundles, required types/names, installed siblings, malformed manifests, and rejection before writes')

if __name__ == '__main__': main()
