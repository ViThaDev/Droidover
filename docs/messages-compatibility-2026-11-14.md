# Google Messages compatibility investigation — 14 November 2026

Follow-up: [shared account lookup update](shared-google-accounts-2026-11-16.md).
The welcome page was verified visually on 16 November; account lookup then failed.
The newer protected-account installer supersedes the earlier ZIP/reinstall steps.

Status: **startup fixed in the development runtime: Google Messages for web loads its sign-in page, the native/web message channels connect, and the app cancels its loading-timeout timer. Phone pairing and authenticated messaging have not been verified.**
The installed shared runtime and `/Applications/Messages.app` were not modified.
Existing working-tree changes were preserved.

## Fixes

- `runtime/java/android/database/sqlite/SQLiteDatabase.java`: implement
  `execPerConnectionSQL` separately from `execSQL`. Null bind arguments are valid
  for connection configuration; SELECT and PRAGMA statements can produce a row.
  Preserve the stricter public `execSQL` behavior, native errors, statement cleanup,
  closed-database checks, and single-connection synchronization.
- `runtime/java/android/view/LayoutInflater.java`: use the Activity's virtual
  `onCreateView` as the private factory before the existing fragment fallback.
  Preserve private factories inherited by themed clones. This allows the app's
  own obfuscated AndroidX fragment manager to inflate its fragment without
  guessing renamed internal classes.

## Validation

The Java framework and loader rebuild with `debug/build_java_only.sh`.
`debug/SQLiteConnectionConfigurationCheck.java` passes against the real
`runtime/src/native_sqlite.cpp` compiled as a test dylib. It checks null/empty and
bound arguments, applied PRAGMA values, result-producing configuration statements,
error propagation, closed databases, and unchanged ordinary SQL behavior.
`debug/ActivityInflaterDispatchCheck.java` passes with JVM verification enabled;
it checks Activity-provided views, themed inflater cloning, and fallback behavior.

The unchanged installed Messages APK was tested with copied application data
under `test-runs/messages-check/android`. Original user data was not modified.
The first patched run successfully initialized its databases without the original
`Empty bindArgs` fatal exception. The second fix caused `DittoWebFragment` and
`DittoWebView` to be instantiated; the original null-fragment-view error disappeared.
An actual test-app window was inspected and remained blank. The test was closed.

## Remaining startup failures fixed in the follow-up

- `Activity.java`: Activity-installed content now sits inside the existing window
  content frame. The unchanged Messages fragment had been stuck at state 2 with
  a null parent. It now progresses through its own resume callback and starts
  navigation. AppCompat's own decor installation and native-surface paths retain
  their existing handling.
- `WebView.java`, `MacApkWebViewBridge.java`, and `webview_bridge.mm`: implement
  `postWebMessage` and transferred string-message ports using real JavaScript
  MessageChannels. Messages' connection previously waited on a no-op API.
  Java callbacks retain handler dispatch, buffering before registration,
  ownership checks and closed/started/transferred-port validation.
- The native adapter now forwards actual Resource Timing notifications to
  `WebViewClient.onLoadResource`. Messages uses a loaded image to signal that its
  page is ready to accept the message ports. Resource observers are reinstalled
  whenever the adapter rebuilds its document scripts.
- Native port callbacks accept only the main frame of the registered origin;
  registrations are cleared on document navigation. Origin matching rejects
  different schemes, hosts and ports, subframes and opaque origins. The pure
  origin helper is shared with the native regression check.

## Final validation and delivery

All five targeted checks pass: database configuration, Activity inflater dispatch,
Activity content parenting, Java message channel lifecycle and callback delivery,
and native message-port origin validation. Java and native runtime builds pass.

In the unchanged Messages app, the final run reports both interceptor signals,
`Ditto ready, establishing channel`, `Received channel message`, connection state
`CONNECTING to CONNECTED`, and `Stopping FailToLoadTimer in response to
ReportSettledRequest`. No loading-timeout dialog appeared in that run. The native
page-state diagnostic reports `/web/welcome`, complete document load, `Sign In`
buttons, and no page JavaScript errors. This verifies startup and the handshake;
it does not prove phone pairing, account sign-in or authenticated messaging.

ScreenCaptureKit failed to capture the later test window, so no final screenshot
verification is claimed. The completed test was closed. Original installed app
and account data were preserved. Google Play services compatibility warnings and
tracing-order warnings remain, but did not block the observed page/bridge startup.

A candidate is available at `build/Mac.apk.app`. Because only runtime code changed,
it contains the existing installed launcher's binaries with the newly compiled
runtime, framework/loader jars and JDK patches, followed by a fresh ad-hoc bundle
signature. `codesign --verify --strict --deep` passes. A fresh Swift launcher
compile was attempted but the compiler's macro subprocess sandbox could not be
started in this environment; no Swift source was changed to work around that.

The candidate's runtime and framework hashes match the tested build. Installation
into `/Applications` and replacement of the shared runtime are outside this
session's writable paths and were not performed. To install, quit Mac.apk, replace
`/Applications/Mac.apk.app` with the candidate, open it and use Runtime Reinstall.
Launching the existing Messages icon before updating the shared runtime still
uses the old failing runtime.

Reference contracts:
- https://developer.android.com/reference/android/database/sqlite/SQLiteDatabase#execPerConnectionSQL(java.lang.String,%20java.lang.Object[])
- https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/database/sqlite/SQLiteConnection.java

Test logs, the copied APK/data, and the temporary test launcher are git-ignored
under `test-runs/messages-check/`. They are local diagnostic evidence.
