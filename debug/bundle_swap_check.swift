// Verifies BundleGenerator.generate() refuses non-writable (e.g. root-owned)
// existing bundles BEFORE parking them as .previous, and adoptAndroidDir()
// does not carry stale Contents/app when Contents/android is absent.

import Foundation

@main
struct BundleSwapCheck {
    static let fm = FileManager.default

    static func fail(_ msg: String) -> Never {
        fputs("FAIL: \(msg)\n", stderr)
        exit(1)
    }

    static func check(_ cond: @autoclosure () -> Bool, _ msg: String) {
        if !cond() { fail(msg) }
    }

    static func plist(_ package: String, name: String) -> Data {
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
        <plist version="1.0"><dict>
            <key>CFBundleIdentifier</key><string>org.macapk.test.\(package)</string>
            <key>CFBundleName</key><string>\(name)</string>
            <key>CFBundleExecutable</key><string>App</string>
            <key>MacapkPackage</key><string>\(package)</string>
        </dict></plist>
        """.data(using: .utf8)!
    }

    static func makeExistingBundle(at url: URL, package: String, name: String,
                                   withAppMarker: Bool, withAndroidMarker: Bool) throws {
        let contents = url.appendingPathComponent("Contents", isDirectory: true)
        try fm.createDirectory(at: contents, withIntermediateDirectories: true)
        try plist(package, name: name).write(to: contents.appendingPathComponent("Info.plist"))
        if withAppMarker {
            let appDir = contents.appendingPathComponent("app/~~protected", isDirectory: true)
            try fm.createDirectory(at: appDir, withIntermediateDirectories: true)
            try Data("old-app".utf8).write(to: appDir.appendingPathComponent("item.txt"))
        }
        if withAndroidMarker {
            let dataDir = contents.appendingPathComponent("android/data", isDirectory: true)
            try fm.createDirectory(at: dataDir, withIntermediateDirectories: true)
            try Data("saved".utf8).write(to: dataDir.appendingPathComponent("state.txt"))
        }
    }

    static func main() throws {
        let root = fm.temporaryDirectory.appendingPathComponent("bundle-swap-check-\(UUID().uuidString)")
        let sysApps = root.appendingPathComponent("SysApps", isDirectory: true)
        let userApps = root.appendingPathComponent("UserApps", isDirectory: true)
        let appData = root.appendingPathComponent("AppData", isDirectory: true)
        let homeDir = root.appendingPathComponent("Home", isDirectory: true)
        let lockedContents = sysApps.appendingPathComponent("Locked.app/Contents")
        defer {
            _ = try? fm.setAttributes([.posixPermissions: 0o755], ofItemAtPath: lockedContents.path)
            _ = try? fm.removeItem(at: root)
        }

        for dir in [sysApps, userApps, appData, homeDir] {
            try fm.createDirectory(at: dir, withIntermediateDirectories: true)
        }
        setenv("HOME", homeDir.path, 1)
        setenv("MACAPK_SYSTEM_APPS_DIR", sysApps.path, 1)
        setenv("MACAPK_USER_APPS_DIR", userApps.path, 1)
        setenv("MACAPK_APPDATA_ROOT", appData.path, 1)

        let apk = root.appendingPathComponent("dummy.apk")
        try Data("apk".utf8).write(to: apk)

        // 1) Writable bundle with Contents/app but NO Contents/android must NOT carry Contents/app forward.
        let demoURL = sysApps.appendingPathComponent("Demo.app", isDirectory: true)
        try makeExistingBundle(at: demoURL, package: "com.example.demo", name: "Demo",
                               withAppMarker: true, withAndroidMarker: false)
        let demoOut = try BundleGenerator.generate(BundleSpec(
            package: "com.example.demo", label: "Demo",
            versionName: "1.0", versionCode: 1, iconPNG: nil, apkToRetain: apk))
        check(demoOut.standardizedFileURL == demoURL.standardizedFileURL, "expected update in place at \(demoURL.path)")
        check(!fm.fileExists(atPath: demoOut.appendingPathComponent("Contents/app/~~protected/item.txt").path),
              "stale Contents/app must not be carried over when Contents/android is absent")
        check(!fm.fileExists(atPath: sysApps.appendingPathComponent(".Demo.app.previous").path),
              ".Demo.app.previous should be removed")

        // 2) Writable bundle WITH both Contents/app and Contents/android MUST preserve both.
        let saveURL = sysApps.appendingPathComponent("SaveData.app", isDirectory: true)
        try makeExistingBundle(at: saveURL, package: "com.example.save", name: "SaveData",
                               withAppMarker: true, withAndroidMarker: true)
        let saveOut = try BundleGenerator.generate(BundleSpec(
            package: "com.example.save", label: "SaveData",
            versionName: "1.0", versionCode: 1, iconPNG: nil, apkToRetain: apk))
        check(fm.fileExists(atPath: saveOut.appendingPathComponent("Contents/app/~~protected/item.txt").path),
              "Contents/app must be preserved when Contents/android exists")
        check(fm.fileExists(atPath: saveOut.appendingPathComponent("Contents/android/data/state.txt").path),
              "Contents/android must be preserved when Contents/android exists")

        // 3) Read-only Contents/ in a writable Applications dir must fail BEFORE moving finalURL to .previous.
        let lockedURL = sysApps.appendingPathComponent("Locked.app", isDirectory: true)
        try makeExistingBundle(at: lockedURL, package: "com.example.locked", name: "Locked",
                               withAppMarker: true, withAndroidMarker: false)
        try fm.setAttributes([.posixPermissions: 0o555], ofItemAtPath: lockedContents.path)
        var threwLocked = false
        do {
            _ = try BundleGenerator.generate(BundleSpec(
                package: "com.example.locked", label: "Locked",
                versionName: "1.0", versionCode: 1, iconPNG: nil, apkToRetain: apk))
        } catch BundleGeneratorError.swapFailed(let msg) {
            threwLocked = msg.contains("not writable")
        }
        check(threwLocked, "expected swapFailed('...not writable...') for read-only Contents/")
        check(fm.fileExists(atPath: lockedURL.path), "original Locked.app must stay in place")
        check(!fm.fileExists(atPath: sysApps.appendingPathComponent(".Locked.app.previous").path),
              ".Locked.app.previous must NOT be created when Contents is non-writable")
        check(!fm.fileExists(atPath: sysApps.appendingPathComponent(".Locked.app.staging").path),
              "staging bundle must be cleaned up on refusal")

        print("PASS: bundle_swap_check")
    }
}
