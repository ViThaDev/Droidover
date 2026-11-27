import AppKit
import Foundation
import Security
import Darwin

/// The launcher is the only account manager. Guest processes receive sessions
/// for their kernel PID and verified APK identity, never manager capabilities.
enum AccountService {
    struct Failure: LocalizedError {
        let message: String
        var errorDescription: String? { message }
    }
    private static let maxFrame = 1_048_576
    private static let setupLock = NSLock()
    private static var setupOpened = false
    private static var helper: URL {
        URL(fileURLWithPath: "/Library/Application Support/Mac.apk/ProtectedAccounts/Resources/macapk-accounts")
    }
    private static var socketPath: String {
        let home = String(cString: getpwuid(getuid()).pointee.pw_dir)
        return home + "/Library/Application Support/Mac.apk/accounts-v2/service.sock"
    }

    private static func trusted(pid: pid_t, executable: URL) -> Bool {
        var live: SecCode?
        var file: SecStaticCode?
        let attributes = [kSecGuestAttributePid as String: NSNumber(value: pid)] as CFDictionary
        guard SecCodeCopyGuestWithAttributes(nil, attributes, [], &live) == errSecSuccess,
              let live,
              SecStaticCodeCreateWithPath(executable as CFURL, [], &file) == errSecSuccess,
              let file,
              SecCodeCheckValidity(live, SecCSFlags(rawValue: kSecCSStrictValidate), nil) == errSecSuccess,
              SecStaticCodeCheckValidity(file, SecCSFlags(rawValue: kSecCSStrictValidate), nil) == errSecSuccess else { return false }
        var actual: CFDictionary?
        var expected: CFDictionary?
        var liveStatic: SecStaticCode?
        guard SecCodeCopyStaticCode(live, [], &liveStatic) == errSecSuccess, let liveStatic,
              SecCodeCopySigningInformation(liveStatic, SecCSFlags(rawValue: kSecCSSigningInformation), &actual) == errSecSuccess,
              SecCodeCopySigningInformation(file, SecCSFlags(rawValue: kSecCSSigningInformation), &expected) == errSecSuccess,
              let actual = actual as? [String: Any], let expected = expected as? [String: Any],
              let a = actual[kSecCodeInfoUnique as String] as? Data,
              let b = expected[kSecCodeInfoUnique as String] as? Data else { return false }
        return a == b
    }

    private static func connectSocket() throws -> Int32 {
        var metadata = stat()
        guard lstat(socketPath, &metadata) == 0,
              metadata.st_uid == getuid(), metadata.st_mode & 0o077 == 0,
              metadata.st_mode & S_IFMT == S_IFSOCK else {
            throw Failure(message: "Protected account service is not running.")
        }
        let fd = Darwin.socket(AF_UNIX, SOCK_STREAM, 0)
        guard fd >= 0 else { throw Failure(message: "Cannot connect to the account service.") }
        var noSignal: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &noSignal, socklen_t(MemoryLayout.size(ofValue: noSignal)))
        var timeout = timeval(tv_sec: 660, tv_usec: 0)
        setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &timeout, socklen_t(MemoryLayout.size(ofValue: timeout)))
        var address = sockaddr_un()
        address.sun_family = sa_family_t(AF_UNIX)
        let bytes = Array(socketPath.utf8CString)
        guard bytes.count <= MemoryLayout.size(ofValue: address.sun_path) else {
            close(fd); throw Failure(message: "Account service path is too long.")
        }
        withUnsafeMutablePointer(to: &address.sun_path) { dst in
            bytes.withUnsafeBytes { src in _ = memcpy(dst, src.baseAddress!, bytes.count) }
        }
        let result = withUnsafePointer(to: &address) { pointer in
            pointer.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                Darwin.connect(fd, $0, socklen_t(MemoryLayout<sockaddr_un>.size))
            }
        }
        var peer: pid_t = 0
        var size = socklen_t(MemoryLayout.size(ofValue: peer))
        guard result == 0, getsockopt(fd, SOL_LOCAL, LOCAL_PEERPID, &peer, &size) == 0,
              trusted(pid: peer, executable: helper) else {
            close(fd); throw Failure(message: "The protected account service identity could not be verified.")
        }
        return fd
    }

    static func ensureRunning() throws {
        let normalApp = ["/Applications/Droidover.app", "/Applications/Mac.apk.app"]
            .map { URL(fileURLWithPath: $0) }
            .first { FileManager.default.fileExists(atPath: $0.path) }
            ?? URL(fileURLWithPath: "/Applications/Droidover.app")
        guard Bundle.main.bundleURL.standardizedFileURL == normalApp else {
            throw Failure(message: "Drag Droidover to Applications, then open it there to use Google accounts.")
        }
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
        let installedVersion = (try? String(contentsOfFile: "/Library/Application Support/Mac.apk/ProtectedAccounts/manager-version", encoding: .utf8))?.trimmingCharacters(in: .whitespacesAndNewlines)
        let owner = (try? FileManager.default.attributesOfItem(atPath: normalApp.path)[.ownerAccountID]) as? NSNumber
        if owner?.intValue != 0 || installedVersion != version || !FileManager.default.isExecutableFile(atPath: helper.path) {
            guard let installer = Bundle.main.url(forResource: "Droidover Account Support", withExtension: "pkg", subdirectory: "Setup")
                ?? Bundle.main.url(forResource: "Mac.apk Account Support", withExtension: "pkg", subdirectory: "Setup") else {
                throw Failure(message: "Google account support needs setup. Copy the latest Droidover from its DMG to Applications, then try again.")
            }
            setupLock.lock(); let shouldOpen = !setupOpened; setupOpened = true; setupLock.unlock()
            if shouldOpen { DispatchQueue.main.async { NSWorkspace.shared.open(installer) } }
            throw Failure(message: "Google account setup is opening in macOS Installer. Complete it, then reopen Droidover. Your Android apps are installed separately.")
        }
        try startBroker()
    }

    private static func startBroker() throws {
        if let fd = try? connectSocket() { close(fd); return }
        guard FileManager.default.isExecutableFile(atPath: helper.path) else {
            throw Failure(message: "Protected account support needs its administrator-installed service. Install the matching protected account package before signing in.")
        }
        let process = Process()
        process.executableURL = helper; process.arguments = ["--serve"]
        process.environment = ["PATH": "/usr/bin:/bin:/usr/sbin:/sbin"]
        process.standardInput = FileHandle.nullDevice
        process.standardOutput = FileHandle.nullDevice
        process.standardError = FileHandle.nullDevice
        try process.run()
        let deadline = Date().addingTimeInterval(5)
        while Date() < deadline {
            if let fd = try? connectSocket() { close(fd); return }
            Thread.sleep(forTimeInterval: 0.05)
        }
        throw Failure(message: "The protected account service could not start.")
    }

    private static func writeAll(_ fd: Int32, _ data: Data) throws {
        try data.withUnsafeBytes { buffer in
            var offset = 0
            while offset < buffer.count {
                let n = Darwin.write(fd, buffer.baseAddress!.advanced(by: offset), buffer.count - offset)
                if n < 0 && errno == EINTR { continue }
                guard n > 0 else { throw Failure(message: "Account service connection ended.") }
                offset += n
            }
        }
    }
    private static func readAll(_ fd: Int32, _ count: Int) throws -> Data {
        var data = Data(count: count)
        try data.withUnsafeMutableBytes { buffer in
            var offset = 0
            while offset < count {
                let n = Darwin.read(fd, buffer.baseAddress!.advanced(by: offset), count - offset)
                if n < 0 && errno == EINTR { continue }
                guard n > 0 else { throw Failure(message: "Account service connection ended.") }
                offset += n
            }
        }
        return data
    }

    static func call(_ request: [String: Any]) throws -> [String: Any] {
        try ensureRunning()
        return try sendRequest(request)
    }

    private static func sendRequest(_ request: [String: Any]) throws -> [String: Any] {
        let fd = try connectSocket(); defer { close(fd) }
        let body = try JSONSerialization.data(withJSONObject: request)
        guard body.count <= maxFrame else { throw Failure(message: "Account request is too large.") }
        var size = UInt32(body.count).bigEndian
        try withUnsafeBytes(of: &size) { try writeAll(fd, Data($0)) }
        try writeAll(fd, body)
        let header = try readAll(fd, 4)
        let count = header.reduce(UInt32(0)) { ($0 << 8) | UInt32($1) }
        guard count > 0 && count <= maxFrame else { throw Failure(message: "Invalid account response.") }
        let response = try JSONSerialization.jsonObject(with: readAll(fd, Int(count))) as? [String: Any]
        guard let response, response["ok"] as? Bool == true else {
            throw Failure(message: response?["error"] as? String ?? "Account service denied access.")
        }
        return response
    }

    static func printProtectedDiagnostics() -> Never {
        do {
            let response = try call(["op": "diagnostics"])
            let data = try JSONSerialization.data(withJSONObject: response, options: [.sortedKeys])
            FileHandle.standardOutput.write(data); print(""); Darwin.exit(0)
        } catch { print("Account diagnostics unavailable: " + error.localizedDescription); Darwin.exit(1) }
    }

    static func runIsolationCheck(apk: String) -> Never {
        do {
            let launch = try call(["op": "launch-isolated", "apk": apk, "probe": true])
            guard let pid = launch["pid"] as? NSNumber else { throw Failure(message: "No isolated process was created.") }
            let deadline = Date().addingTimeInterval(60)
            while Date() < deadline {
                let response = try call(["op": "guest-status", "pid": pid])
                let status = response["status"] as? [String: Any] ?? [:]
                if status["running"] as? Bool == false {
                    let passed = status["exitStatus"] as? Int == 0 && status["ownWrite"] as? Bool == true
                        && status["foreignDenied"] as? Bool == true && status["codeDenied"] as? Bool == true
                    let bytes = try JSONSerialization.data(withJSONObject: ["ok": passed, "status": status], options: [.sortedKeys])
                    FileHandle.standardOutput.write(bytes); print("")
                    Darwin.exit(passed ? 0 : 1)
                }
                Thread.sleep(forTimeInterval: 0.1)
            }
            throw Failure(message: "The isolation self-test timed out.")
        } catch {
            print("Isolation self-test failed: " + error.localizedDescription)
            Darwin.exit(1)
        }
    }

    static func runUiDiagnostic(apk: String, mode: String) -> Never {
        do {
            guard ["baseline", "no-shadow", "draw-only"].contains(mode) else { throw Failure(message: "Unsupported diagnostic mode.") }
            let response = try call(["op": "launch-isolated", "apk": apk, "uiDiagnostics": mode])
            guard response["uiDiagnostics"] as? String == mode else { throw Failure(message: "The protected service did not confirm the requested diagnostic mode.") }
            print("UI diagnostic started: " + mode); Darwin.exit(0)
        } catch { print("UI diagnostic failed: " + error.localizedDescription); Darwin.exit(1) }
    }

    static func launchIsolated(apk: String, uiDiagnostics: String? = nil, completion: @escaping (Result<pid_t, Error>) -> Void) {
        DispatchQueue.global(qos: .userInitiated).async {
            do {
                var request: [String: Any] = ["op": "launch-isolated", "apk": apk]
                if let uiDiagnostics { request["uiDiagnostics"] = uiDiagnostics }
                let response = try call(request)
                guard let pid = response["pid"] as? NSNumber else { throw Failure(message: "The isolated app did not report its process.") }
                DispatchQueue.main.async { completion(.success(pid.int32Value)) }
            } catch { DispatchQueue.main.async { completion(.failure(error)) } }
        }
    }

    static func launchProtected(apk: String, completion: @escaping (Result<pid_t, Error>) -> Void) {
        DispatchQueue.global(qos: .userInitiated).async {
            do {
                let response = try call(["op": "launch-isolated", "apk": apk, "reuseExisting": true])
                guard let pid = response["pid"] as? NSNumber else { throw Failure(message: "The app did not report its process.") }
                DispatchQueue.main.async {
                    NSRunningApplication(processIdentifier: pid.int32Value)?.activate(options: [.activateAllWindows])
                    completion(.success(pid.int32Value))
                }
            } catch { DispatchQueue.main.async { completion(.failure(error)) } }
        }
    }

    /// Finder/Dock stubs enter the same authenticated launch path as Launch.
    static func runProtectedLaunch(apk: String, authenticatorLauncher: Bool = false) -> Never {
        do {
            let response: [String: Any]
            if authenticatorLauncher {
                try startBroker()
                response = try sendRequest(["op": "launch-authenticator", "apk": apk])
            } else {
                response = try call(["op": "launch-isolated", "apk": apk, "reuseExisting": true])
            }
            guard let pid = response["pid"] as? NSNumber else { throw Failure(message: "The app did not report its process.") }
            NSRunningApplication(processIdentifier: pid.int32Value)?.activate(options: [.activateAllWindows])
            print("Protected app started: \(pid.int32Value)"); Darwin.exit(0)
        } catch {
            let alert = NSAlert()
            alert.messageText = "The app could not open"
            alert.informativeText = error.localizedDescription
            alert.runModal(); Darwin.exit(1)
        }
    }

    static func register(pid: pid_t, apk: String) {
        DispatchQueue.global(qos: .userInitiated).async {
            // Installed stubs briefly run before exec'ing the runtime.
            let deadline = Date().addingTimeInterval(6)
            repeat {
                do { _ = try call(["op": "register", "pid": pid, "apk": apk]); return }
                catch { Thread.sleep(forTimeInterval: 0.1) }
            } while Date() < deadline
            // The app's account API reports registration failure when it requests access.
        }
    }

    static func manageAccess() {
        DispatchQueue.global(qos: .userInitiated).async {
            do {
                let response = try call(["op": "grants"])
                let grants = response["grants"] as? [[String: String]] ?? []
                DispatchQueue.main.async {
                    let alert = NSAlert()
                    alert.messageText = "Google account access"
                    alert.informativeText = grants.isEmpty ? "No apps have account access." : "Select an app permission to revoke."
                    let list = NSPopUpButton(frame: NSRect(x: 0, y: 0, width: 420, height: 28))
                    list.addItems(withTitles: grants.map { "\($0["package"] ?? "") — \($0["account"] ?? "") — \($0["scope"] ?? "")" })
                    alert.accessoryView = list
                    if !grants.isEmpty { alert.addButton(withTitle: "Revoke selected") }
                    alert.addButton(withTitle: "Done")
                    if alert.runModal() == .alertFirstButtonReturn && !grants.isEmpty {
                        let id = grants[list.indexOfSelectedItem]["id"] ?? ""
                        DispatchQueue.global(qos: .userInitiated).async {
                            do { _ = try call(["op": "revoke", "id": id]) }
                            catch { showError(error.localizedDescription) }
                        }
                    }
                }
            } catch { showError(error.localizedDescription) }
        }
    }
    static func migrate() {
        DispatchQueue.global(qos: .userInitiated).async {
            do { _ = try call(["op": "migrate"]); showError("Existing account credentials were migrated to Keychain and the legacy copy was removed.") }
            catch { showError(error.localizedDescription) }
        }
    }
    private static func showError(_ message: String) {
        DispatchQueue.main.async {
            let alert = NSAlert(); alert.messageText = "Mac.apk Accounts"; alert.informativeText = message; alert.runModal()
        }
    }
}
