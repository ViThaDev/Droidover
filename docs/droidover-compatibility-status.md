# Droidover compatibility work

> Current update: [29 October compatibility fixes](compatibility-fixes-2026-10-29.md). The sections below record earlier investigation; installation and startup status have changed.

## Implemented

- `RotateDrawable` now owns an Android-shaped `RotateState`. Public setters,
  reflective fields, level interpolation and drawing use that state. Constant
  state creates a new wrapper and child; mutation separates the shared state.
- The real, unchanged Tata Power 2.31 `ih.a` library initializer now succeeds.
  A copied-data test launch constructs SCMButton without the previous
  RotateState error, placeholder substitution, or onCreate ClassCastException.
- mmap diagnostics now include the host error number and text and preserve
  errno across logging, including a failed logging write.
- Launcher logs recognize native aborts and startup-activity failures. The
  status bar displays these failures and the log path even if the process is
  still alive. Installed-app exit handling reads bounded final log evidence,
  including an exit before its observer was registered. It no longer calls
  every installed-app termination successful.

## Verification performed

- Java framework and native runtime builds passed.
- Test launcher packaging and self-containment audit passed.
- RotateDrawable test: interpolation, relative/absolute pivots, child drawing,
  reflected current angle, distinct clones and mutation isolation passed.
- Production mmap-wrapper test: Linux flag conversion, actual writable mapping,
  actual bad-file-descriptor failure, injected EACCES/ENOMEM/EINVAL failures and
  errno preservation passed.
- Production launcher classifier test: fatal Java/native/onCreate messages are
  recognized; ordinary class-loading and Firebase warning messages are excluded.
- Rebuilt runtime running the unchanged XSuite 0.5.6 reproduces the abort:
  its anonymous RWX allocation fails with EACCES; the fd-based fallback fails
  with EINVAL. The runtime then aborts at Mono mini-runtime.c:416.
- A JNI probe in a real JDK 21 process reproduces the RWX refusal. Explicit RW
  to RX and MAP_JIT with thread write protection both execute generated ARM64
  code returning 42.
- The installed XSuite runtime already has allow-jit,
  allow-unsigned-executable-memory and custom-x18-abi-toggle entitlements.
  Missing signing permissions alone do not explain this failure.

## Approved network test and filesystem findings

The user explicitly approved normal-network testing with copied Tata Power data.
The first approved test successfully reached Google's messaging registration
endpoint (HTTP 200), so the restricted-run DNS failure was not the decisive
startup blocker. The rendered view tree contains the app's own message:
"This device is Rooted, So you can't proceed ."

RootBeer's log identified the host's `/usr/bin/su`. App Java File metadata
checks were inspecting macOS system paths directly. `GuestFileMetadata` now
translates guest Unix system namespaces into the app's Android root; the
class loader routes the app's metadata calls to it without modifying the APK.
Framework host integrations retain their direct Java File calls. Tests prove
that a real guest file at the same path is still reported present, and verify
rewritten boolean and long-returning calls with JVM verification enabled.
This adapter is metadata namespace compatibility, not a sandbox or a complete
virtual filesystem.

The repeat network test no longer logs the direct host-binary detection. Extending
`GuestFileMetadata` and `ClassFileRewriter` to route guest `Runtime.exec`,
`ProcessBuilder.start`, and `System.getenv` calls through the guest Android
namespace — and aligning native path remapping in `bionic_shim.cpp` for
`/usr`, `/bin`, `/sbin`, `/system`, `/system_ext`, `/vendor`, `/odm`, `/apex`,
`/product`, `/su`, `/cache`, and `/data/local` — resolves guest subprocess
lookup (`getprop`, `mount`, `which su`) and native `libtoolChecker.so` checks
against the guest root rather than macOS host tool directories.

With these namespace adapters active (`test-runs/tata-command-namespace.log`),
the unchanged Tata Power 2.31 APK completes `SplashActivity` without triggering
the rooted-device warning and transitions into `UtilityTypeSelectionActivity`
(`"Select your Account Type"` / `"Welcome to My Tata Power"` with `Power`,
`Rooftop`, `EZ Charge`, `Smart Home`, and region selection options).

## Remaining blockers; not acceptance claims

XSuite has not yet been demonstrated working end to end. Tata Power 2.31 now
passes `SplashActivity` and renders `UtilityTypeSelectionActivity` in copied-data
network test runs. Restricted test runs cannot resolve the Firebase/Google hosts.
The database-open warning also appears; the base APK does not contain the
requested sew_tp.db. This warning alone is not evidence of an asset-loader
defect or a fatal startup failure.

The initial normal-network test was rejected by approval review; explicit user
approval was subsequently received and the two tests above were performed.
UI capture failed, so closing/reopening, resize, interaction and persistence
acceptance checks have not been completed. No installed app runtime was replaced.

## XSuite memory integration boundary

Do not paper over the failure by dropping PROT_EXEC or returning fake success.
Mono's Android runtime requests persistent RWX memory; the successful probe uses
explicit write/execute transitions that the unchanged Android binary does not
automatically perform. Adding MAP_JIT only changes allocation: it does not
safely coordinate Mono writes with execution or HotSpot's own JIT protection.

The next production change needs an executable-memory broker with a clearly
owned code arena and write/execute transitions for Mono's code-generation
entry points, synchronization across compiler/runner threads, and coordination
with HotSpot. Identify those entry points from this exact libmonosgen build
and prove allocation, emission, invocation, later patching and release in the
hosted process before enabling a production path. Until then XSuite remains
unsupported in this test build. The passing allocation probe is not a fix.

## Reproducible checks

Run from the development checkout, using the installed JDK 21:

```sh
MACAPK_JAVA_NOLOCK=1 debug/build_java_only.sh
mkdir -p test-runs/checks
/opt/homebrew/opt/openjdk@21/bin/javac -cp runtime/build/lib/android-framework.jar -d test-runs/checks debug/RotateDrawableCompatibilityCheck.java
/opt/homebrew/opt/openjdk@21/bin/java -cp test-runs/checks:runtime/build/lib/android-framework.jar RotateDrawableCompatibilityCheck
python3 debug/droidover_mmap_check.py
python3 debug/launcher_failure_check.py
```

The optional unchanged-app initializer test adds that app's converted
classes.jar to the classpath and passes `tata` as an argument. APKs, copied data,
logs, probe binaries and module caches stay under ignored `test-runs/`.

Compile `debug/jit_memory_probe.cpp` as a dylib with the JDK's include and
include/darwin headers, compile `debug/JitMemoryProbe.java`, and run it with
the dylib's absolute path to reproduce the JVM memory-policy comparison.
