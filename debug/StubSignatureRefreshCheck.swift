import Foundation
import MachO

@main
struct StubSignatureRefreshCheck {
    static func main() throws {
        let template = URL(fileURLWithPath: CommandLine.arguments[1])
        let signedStub = URL(fileURLWithPath: CommandLine.arguments[2])
        var modified = try Data(contentsOf: signedStub)
        guard try Data(contentsOf: template) != modified else {
            fatalError("Use a standalone template and a separately signed copy of the same stub")
        }
        guard StubRefresh.isStale(executable: signedStub, template: template) == false else {
            fatalError("Signing a wrapper must not make its stub stale")
        }

        let changedStub = FileManager.default.temporaryDirectory
            .appendingPathComponent("macapk-stub-check-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: changedStub) }
        modified[MemoryLayout<mach_header_64>.offset(of: \.flags)!] ^= 1
        try modified.write(to: changedStub)
        guard StubRefresh.isStale(executable: changedStub, template: template) == true else {
            fatalError("A change outside the signature must still mark the stub stale")
        }
        print("PASS: re-signing preserves stub freshness and changes to the executable are detected")
    }
}
