import AppKit
import Foundation

@main
enum AuthenticatorLaunchMain {
    static func main() {
        let root = URL(fileURLWithPath: "/Applications/Authenticator.app/Contents/app")
        let paths = FileManager.default.enumerator(at: root, includingPropertiesForKeys: nil,
                                                    options: [.skipsHiddenFiles])
        let packages = (paths?.allObjects as? [URL] ?? []).filter { url in
            url.lastPathComponent == "base.apk"
                && url.deletingLastPathComponent().lastPathComponent.hasPrefix("com.google.android.apps.authenticator2-")
        }
        if packages.count == 1 {
            AccountService.runProtectedLaunch(apk: packages[0].path, authenticatorLauncher: true)
        }
        let alert = NSAlert()
        alert.messageText = "Google Authenticator could not open"
        alert.informativeText = "The installed Authenticator APK could not be found."
        alert.runModal()
    }
}
