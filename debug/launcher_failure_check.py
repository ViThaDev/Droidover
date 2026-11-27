#!/usr/bin/env python3
"""Compile the production launch-failure classifier without launching any UI."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
source = (root / "launcher/MacApkLauncherApp.swift").read_text()
start = source.index("enum LaunchFailure {")
end = source.index("\n}\n\nfinal class LaunchModel", start) + 2
checks = r'''
precondition(LaunchFailure.summary(for: "[macapk] INSTALL_FAILED_MISSING_SPLIT: missing processor files")?.contains("incomplete") == true)
precondition(LaunchFailure.summary(for: "[macapk] INSTALL_FAILED_INVALID_APK: malformed manifest") != nil)
precondition(LaunchFailure.summary(for: "[macapk] guest abort(6)") != nil)
precondition(LaunchFailure.summary(for: "SIGABRT caught") != nil)
precondition(LaunchFailure.summary(for: "A fatal error has been detected by the Java Runtime") != nil)
precondition(LaunchFailure.summary(for: "[W] Mac.apk.ActivityHost: onCreate threw java.lang.ClassCastException") != nil)
precondition(LaunchFailure.summary(for: "[W] Mac.apk.Boot: Application.onCreate threw java.lang.NoSuchFieldError") != nil)
precondition(LaunchFailure.summary(for: "[E] Mac.apk.Boot: FATAL EXCEPTION: main") != nil)
precondition(LaunchFailure.summary(for: "[I] loadClass(java.lang.RuntimeException)") == nil)
precondition(LaunchFailure.summary(for: "FirebaseMessaging: token retrieval failed") == nil)
precondition(LaunchFailure.summary(for: "[I] angle: AngleBeginFrame call #1") == nil)
precondition(LaunchFailure.summary(in: "normal output\n[macapk] guest abort(6)\nbacktrace") != nil)
precondition(LaunchFailure.summary(in: "normal close") == nil)
print("PASS: native and Java startup failures; benign warnings excluded")
'''
with tempfile.TemporaryDirectory(prefix="droidover-launch-failure-") as directory:
    test = Path(directory) / "main.swift"
    exe = Path(directory) / "check"
    test.write_text("import Foundation\n" + source[start:end] + "\n" + checks)
    subprocess.run(["swiftc", "-module-cache-path", str(root / "test-runs/module-cache"),
                    str(test), "-o", str(exe)], check=True)
    subprocess.run([str(exe)], check=True)
