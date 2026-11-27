# LG ThinQ package validation — 29 October 2026

## Confirmed causes

The installed LG ThinQ 5.2.14330 (versionCode 52001312) contains only its base
APK. Its manifest requires `base__abi` and `base__density`, and declares
`com.android.vending.splits.required=true`. It ships no native libraries.
The first causal startup error is `UnsatisfiedLinkError: no securitychecker-lib`;
AndroidX Startup consequently cannot initialize Koin, and MainActivity fails with
`TCKFeatureLoadException` / `Koin not initialized`. The empty window is the
remaining host window after those failures.

The original source and installed base were previously verified byte-identical.
The installed APK SHA-256 is still
`185bf4c36acb2e36823d1f57b5d536b5e9c20a032cf689509ab71d185a6e1832`.

## Implemented

- Binary manifest parsing now reads split identity, required/provided split
  types, uses-split dependencies, configForSplit, and split-required flags. It
  rejects truncated chunks, invalid string-pool bounds and mismatched XML tags.
- `ValidateApk` checks the same selected bundle members as the installer. A
  base.apk launch checks its installed split siblings even when compiled caches
  already exist. No library-count heuristic is used.
- Read-only CLI: `macapk-runtime --validate-apk <path>` returns JSON fields
  `valid`, `code`, `message`, `missingSplitTypes`, `missingSplits`; exit 0 means
  valid, exit 1 means invalid/incomplete/unreadable. This is completeness
  validation, not APK cryptographic verification or a compatibility guarantee.
- Both GUI and shared helper installers validate before generating/replacing
  bundles or changing registration/data. Reset also validates before wiping data.
  A failed/unavailable validation is reported without proceeding.
- Launches validate before a JVM or placeholder window. Source-missing legacy
  cache recovery validates the recovered installed APK instead. The launcher
  recognizes `INSTALL_FAILED_MISSING_SPLIT` and `INSTALL_FAILED_INVALID_APK`.

## Verification

The full Java/native build, launcher packaging and self-containment audit passed.
Focused checks pass:

- `python3 debug/apk_completeness_check.py [runtime path]`: legitimate no-native
  standalone APKs, UTF-8/UTF-16 manifests, complete APKM/XAPK/APKS sets, bundletool
  selection, required processor/density types and feature names, mismatched
  package/version, duplicate splits, malformed manifests, installed sibling
  discovery, and extract rejection before any target-root writes.
- `python3 debug/install_validation_check.py [runtime path]`: real Swift
  PackageCompleteness and InstallPipeline; GUI/Finder/Android sources reject
  incomplete input before hooks, preserving preexisting registry and data bytes.
- `python3 debug/launcher_failure_check.py` and
  `python3 debug/installed_run_check.py`: missing-package failures and existing
  startup/run-state behavior.
- Installed shared runtime passes the completeness suite. Installed Tata Power
  and Xiaomi APK sets pass validation; the incomplete LG set is rejected with
  the two correct missing types. The original LG APK hash remains unchanged.

The candidate launcher/runtime have been promoted to `/Applications/Mac.apk.app`
and the shared runtime staged. The prior control-panel bundle is retained under
`test-runs/lg-repair/before-install/`. Existing running processes keep their
loaded build; restart the control panel to use new GUI validation.

## User-provided alternative APK

The user moved this file from Downloads to Desktop so macOS permits inspection:
`com-lgeha-nuts-50001006-66633989-449fbd2055b89d27e91f362c8b393bdd.apk`.
It is LG ThinQ **5.0.12120 / 50001006**, a complete standalone APK with 48 native
libraries across arm64-v8a and armeabi-v7a, including libsecuritychecker-lib.so.
It passes the installed completeness validator.

Android SDK 37 apksigner verifies its v2 and v3 signatures and Google source
stamp. Its signing certificate SHA-256 is
`339786286f3c54a5c4a429fffc9a0fc567d2a6b714db59af3ebd3e063d6fef4a`.
The installed 5.2 APK verifies v3 and its source stamp; its signer SHA-256 is
`10ab0a12cc0100bcb893fdbc6776d441d1731d441d9a65f2b552f886793d3a9c`.
Signer continuity between these distinct certificates was not established. Do
not replace the current installation or migrate its data into the older app
based solely on this inspection.

A copied-data network test was rejected by automatic approval review. The user
then explicitly chose a **fresh-data test with normal internet access** instead.
Only that test was run. Its Android root is isolated under
`test-runs/lg-repair/older-fresh/android`; no installed LG sessions were copied.
It loads the missing security library and logs `SecureModule check in Dashboard:
SUCCESS`, but a native worker then calls unsupported `inotify_init1` and exits
with status 1. The current inotify shims deliberately return -1 / Linux ENOSYS.
The host-formatted perror text says "Socket operation on non-socket" because
Darwin interprets Linux errno 38 differently; this is not evidence of a server
connection failure.

At this stage the older app had not reached a usable screen and was not installed
over LG 5.2. The subsequent [native file-watch repair](lg-thinq-inotify-2026-10-29.md)
implements actual guest-open events and records a successful sign-in screen and
reopen to the populated home screen. Appliance control remains unverified.

## Download limitation and remaining work

APKMirror lists an exact 5.2.14330 / 52001312 ARM64-containing complete bundle.
Command-line download was refused with HTTP 403; browser download approval was
declined, including after the user said they would allow downloading. No
complete 5.2 bundle was obtained. Browser-policy denials were not bypassed.
Obtaining that complete bundle, verifying all member signatures and continuity,
and testing it in isolation are still required before replacing LG 5.2.

Evidence logs, signatures, test output and backups are under the git-ignored
`test-runs/lg-repair/` directory. APKs, app data and logs must remain uncommitted.
