#!/usr/bin/env python3
"""Compile the production installed-run state and check independent lifecycles."""
from pathlib import Path
import subprocess,tempfile
root=Path(__file__).resolve().parents[1]
source=(root/'launcher/MacApkLauncherApp.swift').read_text()
def block(start):
    begin=source.index(start); brace=source.index('{',begin);depth=1;end=brace+1
    while depth:
        if source[end]=='{':depth+=1
        elif source[end]=='}':depth-=1
        end+=1
    return source[begin:end]
phase=block('enum LaunchPhase:')
run=block('final class InstalledRun {')
failure=block('enum LaunchFailure {')
harness='''
import Foundation
import AppKit
let kUnsupportedAbiMarker = "APK ships NO usable ABI"
enum MacApkLogDir { static func url() -> URL { URL(fileURLWithPath: NSTemporaryDirectory()) } }
'''+failure+'\nfinal class LaunchModel {\n'+phase+'\n'+run+'''
static func abiList(fromWarning line:String)->String { line }
}
let x=LaunchModel.InstalledRun(key:"x",label:"XSuite",dirName:"x")
let t=LaunchModel.InstalledRun(key:"t",label:"Tata",dirName:"t")
x.accept(["[I] angle: AngleBeginFrame call #1"])
t.accept(["[E] Mac.apk.Boot: FATAL EXCEPTION: main"])
precondition(x.phase == .rendering && x.failure == nil)
precondition(t.failure != nil && t.phase == .preparing)
x.opening=false
precondition(!x.isRunning && t.isRunning)
precondition(x.logURL != t.logURL)
let oldHeader="[MacApkAppStub] stub pid: 123\\n[E] Mac.apk.Boot: FATAL EXCEPTION: main\\n"
precondition(!LaunchModel.InstalledRun.logHeader(oldHeader, belongsTo:456))
precondition(LaunchModel.InstalledRun.logHeader(oldHeader, belongsTo:123))
precondition(!LaunchModel.InstalledRun.logHeader("normal log", belongsTo:123))
t.accept(Array(repeating:"normal log",count:700))
precondition(t.lines.count == 500 && t.failure != nil && x.lines.count == 1)
print("PASS: independent app lifecycle, log identity, fatal status and bounded retention")
'''
with tempfile.TemporaryDirectory(prefix='droidover-runs-') as temp:
    p=Path(temp); (p/'main.swift').write_text(harness)
    subprocess.run(['swiftc','-module-cache-path',str(root/'test-runs/module-cache'),str(p/'main.swift'),'-o',str(p/'check')],check=True)
    subprocess.run([str(p/'check')],check=True)
