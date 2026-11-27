#!/usr/bin/env python3
"""Compile the production launch routing against disposable installed-bundle metadata."""
from pathlib import Path
import subprocess
import tempfile

repo = Path(__file__).resolve().parents[1]
source = (repo / 'launcher/InstallCore.swift').read_text()
start = source.index('enum ProtectedAccountLaunch {')
end = start + len('enum ProtectedAccountLaunch {')
depth = 1
while depth:
    depth += (source[end] == '{') - (source[end] == '}')
    end += 1
harness = '''
let root = URL(fileURLWithPath: CommandLine.arguments[1])
let fm = FileManager.default
func guest(_ path: String, _ package: String, _ protected: Bool) throws {
    let dir = root.appendingPathComponent(path + "/Contents")
    try fm.createDirectory(at: dir, withIntermediateDirectories: true)
    let info: [String: Any] = ["MacApkPackage": package, "MacApkProtectedGuest": protected]
    try PropertyListSerialization.data(fromPropertyList: info, format: .xml, options: 0)
        .write(to: dir.appendingPathComponent("Info.plist"))
}
precondition(!ProtectedAccountLaunch.hasInstalledGuest(package: "messages", root: root))
try guest("signer/version.app", "messages", true)
try guest("other/version/Authenticator.app", "authenticator", true)
try guest("third/unprotected.app", "ordinary", false)
precondition(ProtectedAccountLaunch.hasInstalledGuest(package: "messages", root: root))
precondition(ProtectedAccountLaunch.hasInstalledGuest(package: "authenticator", root: root))
precondition(!ProtectedAccountLaunch.hasInstalledGuest(package: "ordinary", root: root))
precondition(!ProtectedAccountLaunch.hasInstalledGuest(package: "different", root: root))
print("PASS: protected routing for generic and nested bundles; unrelated apps unchanged")
'''
with tempfile.TemporaryDirectory(prefix='guest-routing-') as directory:
    work = Path(directory)
    swift = work / 'main.swift'
    swift.write_text('import Foundation\n' + source[start:end] + '\n' + harness)
    subprocess.run(['swiftc', '-module-cache-path', str(repo / 'test-runs/module-cache'),
                    str(swift), '-o', str(work / 'check')], check=True)
    subprocess.run([str(work / 'check'), str(work / 'Guests')], check=True)
