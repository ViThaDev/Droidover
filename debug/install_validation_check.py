#!/usr/bin/env python3
"""Run the real Swift install pipeline against the real runtime preflight."""
from pathlib import Path
import subprocess
import sys
import tempfile
from apk_completeness_check import apk, manifest

root = Path(__file__).resolve().parents[1]
runtime = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else root/'runtime/build/bin/macapk-runtime'
harness = r'''
import Foundation
@main struct Check {
    static func main() throws {
        let args = CommandLine.arguments
        let temp = URL(fileURLWithPath: args[2])
        let valid = PackageCompleteness.check(temp.appendingPathComponent("complete.apk"), runtimePath: args[1])
        precondition(valid.valid && valid.code == "OK")
        let bad = temp.appendingPathComponent("incomplete.apk")
        let rejected = PackageCompleteness.check(bad, runtimePath: args[1])
        precondition(!rejected.valid && rejected.code == "INSTALL_FAILED_MISSING_SPLIT")
        precondition(rejected.missingComponents == ["base__abi", "base__density"])
        var hooks = InstallPipeline.Hooks()
        hooks.generateBundle = { _,_,_,_,_,_,_ in fatalError("must not generate or replace a bundle") }
        hooks.confirm = { _ in fatalError("invalid input must be rejected before confirmation") }
        let store = RegistryStore(url: temp.appendingPathComponent("registry.json"),
                                  lockURL: temp.appendingPathComponent("registry.lock"))
        let pipeline = InstallPipeline(runtimePath: args[1], androidRoot: temp.appendingPathComponent("android"), store: store, hooks: hooks)
        for source: InstallSource in [.gui, .finder, .android(requestorLabel:"fixture")] {
            let outcome = pipeline.run(InstallRequest(sourceFile:bad, source:source, interactive:true))
            if case .failed(let stage, _) = outcome.status { precondition(stage == "package-validation") }
            else { fatalError("incomplete package was not rejected") }
        }
        precondition(!FileManager.default.fileExists(atPath:temp.appendingPathComponent("android").path))
        precondition(!FileManager.default.fileExists(atPath:temp.appendingPathComponent("registry.lock").path))
        print("PASS: shared Swift preflight, GUI/Finder/Android helper rejection, and existing data/registry preservation")
    }
}
'''
with tempfile.TemporaryDirectory(prefix='install-validation-') as directory:
    temp = Path(directory)
    (temp/'main.swift').write_text(harness)
    (temp/'complete.apk').write_bytes(apk(manifest()))
    (temp/'incomplete.apk').write_bytes(apk(manifest(required='base__abi,base__density')))
    (temp/'registry.json').write_bytes(b'PREEXISTING REGISTRY MUST REMAIN UNTOUCHED')
    data = temp/'Existing.app/Contents/data'; data.mkdir(parents=True)
    (data/'user-data').write_bytes(b'PRESERVE USER DATA')
    before = {str(p.relative_to(temp)):p.read_bytes() for p in temp.rglob('*') if p.is_file()}
    subprocess.run(['swiftc','-parse-as-library','-module-cache-path',str(root/'test-runs/module-cache'),
                    str(root/'launcher/InstallCore.swift'),str(temp/'main.swift'),'-o',str(temp/'check')],check=True)
    subprocess.run([str(temp/'check'),str(runtime),str(temp)],check=True)
    for path, content in before.items(): assert (temp/path).read_bytes() == content, path
