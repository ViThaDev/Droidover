# LG ThinQ native file watches — 29 October 2026

## Result

The native `inotify` placeholders have been replaced with a shared registry and
Linux-format event queue. LG ThinQ **5.0.12120 / 50001006**, using the complete
Desktop APK and a separate fresh data root, reached its interactive sign-in page.
The user completed the account steps. After closing the test process and
reopening with the final build, the user supplied a screenshot of LG's home screen
with a populated appliance card. This establishes startup and close/reopen for
this APK; appliance commands and general compatibility remain unverified.

The account flow initially encountered a missing
`WifiManager.isStaConcurrencyForLocalOnlyConnectionsSupported()` method during
LG's Cordova network-plugin initialization. The runtime now exposes that API and
truthfully reports `false`: no Android secondary local-only Wi-Fi interface is
provided. An offline check invokes LG's actual converted call site successfully.
The account spinner's precise cause was not independently isolated from this
initialization error. It is no longer present in the supplied home-screen image.

## Native implementation

`runtime/translator/src/inotify_compat.{h,cpp}` is shared by the Bionic imports
and raw syscall routes. Each instance has an inode-based watch registry, queued
complete event records and a pipe carrying readiness. Blocking reads retain the
instance without holding a mutex across waits. Nonblocking reads return Linux
`EAGAIN`; undersized buffers retain queued records and return `EINVAL`. Invalid
buffers return `EFAULT` through kernel-assisted copies rather than host crashes.

Actual successful guest native `open`, `openat`, `fopen`, `freopen` and `opendir`
operations emit `IN_OPEN`. Failed opens, `O_PATH`, watch pinning and internal host
bookkeeping do not emit guest notifications. Inode identity handles aliases;
directory watches include direct-child names and `IN_ISDIR`. Synthetic `/proc`
objects retain their guest identity across host snapshot regeneration, including
relative opens of their backing paths.

`IN_ONESHOT` removes the watch after notification and queues `IN_IGNORED`.
Explicit removal also queues `IN_IGNORED`. Reads/readv, checked reads, native
poll/select, kqueue-backed epoll, `FIONREAD`, descriptor duplication, replacement,
close, stale-descriptor reuse and queue overflow use the same instance state.
The Bionic boundary translates host errors to Linux numbers exactly once.

The supported event is `IN_OPEN`; supported watch modifiers are `IN_ONESHOT`,
`IN_ONLYDIR`, `IN_DONT_FOLLOW`, `IN_MASK_ADD` and `IN_MASK_CREATE`. Other event
requests are explicitly rejected. This observes guest I/O at the native runtime
boundary, not unrelated host-process opens or a complete Linux filesystem event
stream. Java `FileObserver` is unchanged. LG's native security checks and exit
behavior are unchanged; no successful watches or notifications are fabricated.

## Verification and installation

- `debug/inotify_compat_check.cpp` exercises real opens, unrelated files,
  aliases, directory children, failed opens, one-shot/ignored ordering, repeated
  registration, error cases, complete records/readv, poll/select/kqueue readiness,
  blocking and concurrent readers, duplicate descriptors, replacement, cleanup,
  descriptor reuse, synthetic proc snapshots, inaccessible buffers and overflow.
- `debug/inotify_shim_check.py` exercises the production dylib's actual Bionic
  imports and raw syscalls: native opens, checked/readv reads, Linux errno,
  poll/epoll, `FIONREAD`, duplication and cleanup. It passes against both the
  built and installed shared dylibs.
- `debug/LgWifiCapabilityCheck.java` invokes the actual LG method that failed
  during network setup and verifies the unsupported capability response.
- The full Java/native runtime build, launcher build and self-containment audit
  pass. Existing mmap, package-completeness, launcher-failure and installed-run
  regression checks pass. Installed completeness checks pass too.

Installed launcher: **261029.1824-ce1499e+dirty**. Shared runtime identities:
`NATIVE_ID=893c1e2561d7ec5d`, `JARS_ID=b9aa1b9aa7b16796`.
The recoverable previous control-panel bundle is under
`test-runs/lg-inotify/before-install/Mac.apk.app`. Promotion and shared staging
used the normal installation scripts after tests passed.

The installed LG **5.2.14330** APK remains byte-identical to its pre-update
snapshot. Its saved data was neither migrated into the older test nor replaced.
The older version uses `test-runs/lg-inotify/fresh/android` only. That root began
fresh and now contains user-entered account state; it must not be copied into
fixtures, committed or exposed. Screen dumps and WebView console/trace logging
were disabled on the final reopen; only host lifecycle and missing-API evidence
were retained by the test wrapper. Private logs and test artifacts remain ignored.

## Separate UI issues

The subsequent [screen repair](lg-thinq-screen-repair-2026-10-29.md) isolates and
fixes LG's initialization-listener failure and the landscape/phone-layout
mismatch. The user confirmed the device options and corrected phone layout.
The observations below record the state before that follow-up.

The home-screen image shows untranslated keys such as `@CP_UX50_TAB_HOME`, and
the user reports missing options inside the application. The downloaded CP
language pack contains the correct Home/Report/Menu translations. An offline
invocation of LG's actual `LanguagePackUtils.getLangPackString` resolves them
correctly with the production JSON implementation. This narrows the label issue
to applying/refreshing the language data in the live screen; the exact cause is
not yet established. Missing appliance controls need their own screen and
initialization evidence. A populated home card does not verify those controls.

The same test later recorded `ConcurrentModificationException` in
`ThinQWebviewFragment$3.handleMessage`, and a null-context failure in Google
Maps initialization (`MapsInitializer` / `maps.internal.zzcb`). An Up Center
request also had an invalid base URL (`/`). These are separate observed failures;
none has yet been isolated as the cause of missing appliance controls. The
optional `action_white_list.json` is absent from the APK itself, so its missing
asset warning is not evidence that this runtime dropped a bundled file.
The user subsequently closed the test window; the test process exited cleanly
with status 0. No appliance command was sent by the agent.

The [earlier package investigation](lg-thinq-package-validation-2026-10-29.md)
still applies to the incomplete installed 5.2 APK. No additional APK was downloaded
for this work.
