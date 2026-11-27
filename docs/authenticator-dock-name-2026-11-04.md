# Authenticator Dock name correction — 1.0.2306 / support 2.35

The protected guest's physical bundle filename was its 64-character APK fingerprint. Although its Info.plist declared Authenticator, macOS's FileManager/URL name resolution returned the fingerprint, matching the owner's Dock tooltip. A localization-only change still returned that filename in the reproduction and was not treated as a fix.

The protected wrapper now lives at Guests/<package-signer-key>/<APK-fingerprint>/Authenticator.app. The broker selects that same verified path. The app retains its bundle identifier, sandbox container identity, APK digest/signer and account grant keys. The immutable previous fingerprint-named wrapper is retired only after the replacement signature verifies. No app container, account data or Keychain state is removed.

The staged and installed bundle signatures verify, and macOS resolves the installed display name as Authenticator. Support receipt 2.35 is installed. LaunchServices registration was refreshed for the new canonical wrapper. The owner independently confirmed “Authenticator name is correct; codes present.” Synthetic account/session/security regression checks and runtime/launcher self-containment builds pass.

The corrected drag-and-drop artifact is build/dist/Mac.apk-1.0.2306.dmg. Its two visible entries, Applications link, Finder positions, version, strict deep signature and embedded support package were checked on a read-only mount. Evidence is under test-runs/dock-name-2306, including verification.json. This update preserves the owner's current installation and data; it performs no clean reset.
