# Droidover

**Run Android apps natively on Apple Silicon Macs — no emulator, no virtual machine, no Linux kernel underneath.**

[![License: AGPL-3.0](https://img.shields.io/badge/license-AGPL--3.0-blue)](LICENSE)
![Platform: Apple Silicon · macOS 26.4+](https://img.shields.io/badge/platform-Apple%20Silicon%20%7C%20macOS%2026.4%2B-1e293b)

---

## Upstream & Credits

**Droidover** is an independent open-source fork based on **[Mac.apk](https://github.com/kksimp/Mac.apk)** by **Kaleb Simpson / Voltare** (licensed under [GNU AGPL v3.0](LICENSE)). It is not affiliated with, sponsored by, or endorsed by the official Mac.apk project.

- **Original foundation (`kksimp/Mac.apk`)**: Native Apple Silicon Android execution environment — HotSpot JDK 21 Android framework reimplementation, arm64 Bionic ELF loader, ARM32-to-arm64 translator, ANGLE/MoltenVK GPU rendering, Skia/AGSL Metal shaders, and the macOS app bundler & launcher.

## What Droidover Adds

- **Google Play Store & Play Services Compatibility Bridge**: Protected-account worker & `AccountManager` provider (`AccountService.swift`, `ProtectedAccounts`, `GoogleAccountsProvider`), Play Store hardware/GLES/fingerprint capability profile, and live package/signature resolution across split APK bundles. *(Proprietary Google APKs are **not** bundled — bring your own APKs or use an open-source store client.)*
- **HTTP/2 Bidirectional Streaming for Cronet / gRPC**: Native HTTP/2 duplex stream transport enabling cloud account sync and gRPC-backed apps (such as Google Authenticator).
- **macOS Touch ID + `AndroidKeyStore` Biometric Policy**: `BiometricPrompt` / `FingerprintManager` + `AndroidKeyStore` biometric key support (`setUserAuthenticationRequired(true)`), `LAContext` Touch ID prompts, and clean cancel/switch UI state handling.
- **Guest Environment & Real-World App Compatibility**:
  - Guest filesystem metadata isolation (`GuestFileMetadata`) so macOS host binaries don't trigger false Android root checks
  - Expanded `CoreBluetooth`, `PdfRenderer`, `RotateDrawable`, `WebView`, and `DisplayConfig` compatibility
  - Startup decryption & asset caching for faster launches on heavy smart-home and utility apps
  - True `9:20` portrait phone window sizing, smooth trackpad scrolling, and `.noindex` isolation for internal helper/cache folders so macOS Spotlight stays clean

---

## What it is

Droidover runs Android apps directly as native Apple Silicon macOS processes. Apps draw through your Mac's GPU, run Java on HotSpot JDK 21 and native arm64/recompiled ARM32 code on the CPU, appear in your Dock and Applications folder, and automatically follow your Mac's Light/Dark appearance.

## System requirements

| | |
|---|---|
| **macOS 26.4 (Tahoe) or newer** | Required for Apple's arm64 `custom-x18-abi-toggle` entitlement |
| **Apple Silicon** | Any Apple Silicon Mac (Intel Macs are not supported) |
| **Disk** | ~300 MB for Droidover, plus ~1.5–3x APK size per installed app |

## Quick start (from source or release DMG)

1. Build from source (see [BUILDING.md](BUILDING.md)) or download a release `.dmg` and drag **Droidover** into **Applications**.
   - *Note on Gatekeeper*: If a community release build is ad-hoc signed rather than Apple-notarized, run `xattr -cr /Applications/Droidover.app` once after copying it to Applications.
2. Open **Droidover** and click **Install** next to **Runtime:** in the top left.
3. Open **Settings**, find **File types**, and click **Make Default** for `.apk` / `.apkm` / `.xapk` / `.apks` / `.apkx`.
4. Double-click any APK/bundle (or drag it onto the Droidover window) to turn it into a standalone Mac `.app`.

> [!NOTE]
> Installed app data lives under `~/Library/Application Support/MacApk/<package>` (kept compatible with the underlying runtime layout). Moving an app to the Trash leaves its save data behind; **Uninstall** in Droidover cleans it up cleanly.

## Google Play Store note (copyright & distribution)

This repository and its release downloads **do not include** proprietary Google binaries (`Phonesky.apk`, `GmsCore.apk`, or `GoogleServicesFramework.apk`). Droidover ships the open-source framework hooks and protected-account bridge needed so you can install your own Play Store / GMS APKs locally, or use an open-source client such as **Aurora Store**.

## Source code & building

See [BUILDING.md](BUILDING.md) for prerequisites (`cmake`, `openjdk@21`, `capstone`, `apktool`) and build commands, and [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request.

## License & Trademarks

- **Code License**: Droidover is free and open-source software licensed under the **[GNU Affero General Public License v3.0](LICENSE)**. All original Mac.apk copyright notices and [THIRD_PARTY_NOTICES.txt](THIRD_PARTY_NOTICES.txt) are preserved.
- **Trademarks**: See [TRADEMARKS.md](TRADEMARKS.md). **Mac.apk** is a trademark of Kaleb Simpson / Voltare; **Droidover** identifies this independent fork.
- **LGPL Components**: Droidover bundles `GLib` and GNU gettext `libintl` (LGPL). Whenever binary releases are published, the corresponding LGPL source archive collected via `scripts/collect_lgpl_sources.sh` is attached alongside the release download.

## Safety disclaimer

Droidover is provided "as is", without warranty of any kind. **Only install APKs you trust.** Android apps running under Droidover run as native macOS processes with your user account's permissions — there is no phone-style OS sandbox isolating them from your files.
