# Compatibility fixes — 29 October 2026

Source: `droidover` repository.
Canonical launcher: `/Applications/Droidover.app`. Installed wrappers continue to
use their existing APKs and per-app data. No outage report or payment was submitted.

## Implemented

- Sound Connect's [WH-1000XM4 runtime and Bluetooth repair](sound-connect-wh1000xm4-2026-10-29.md)
  fixes the Realm startup abort, adds host Bluetooth/RFCOMM and CoreBluetooth
  support, repairs nested-fragment ownership and text/icon tint serving. The real
  headset is detected and exchanges control traffic; full feature acceptance is
  tracked individually in that report.


- LG ThinQ's [mouse, menu and palette repair](lg-thinq-input-theme-labels-2026-10-29.md)
  restores chart clicks, resolves the bottom labels through LG's own translator,
  and refreshes resource colours when the app changes its night configuration.
  The user confirmed readable labels and working chart clicks. Real chart
  dragging was deferred. This older APK explicitly forces Light on normal
  startup, so automatic dark appearance remains an app-version limitation.

- LG ThinQ's [internal-screen and phone-layout repair](lg-thinq-screen-repair-2026-10-29.md)
  restores Android ArrayList iterator behavior at guest call sites and makes
  WebView orientation follow the Android canvas. The user confirmed the device
  options open and the phone layout is correct after reopening.

- Launcher runs are keyed by installed bundle path. Each app owns its process,
  log reader, phase, error and termination observer. Repeated opens activate an
  existing instance. Stop applies to the selected run. Startup Java/native
  failures are displayed even if the process survives. Log headers must match
  the current process ID, preventing an older crash from contaminating a run
  started outside the launcher.
- JSONTokener now implements Android character, substring, delimiter, skipping
  and hexadecimal operations, plus the XML parser's `end()` extension. The
  unchanged Tata Power XML parser runs against the framework implementation.
- PdfRenderer now passes the affine matrix, destination clip and render mode
  through JNI. Quartz handles crop-box origins and page rotation. Pixels outside
  the clip remain bit-for-bit unchanged. Synthetic tests cover all four rotations,
  scaling, translation, clipping and descriptor-position preservation.
- Xiaomi has the Android memory-protection constants and reliable Application /
  configuration-context resource access. Creating an Application wrapper no
  longer overwrites the initialized process Application.
- Optimized resource paths (including Xiaomi's `r/` paths) are ingested. Compiled
  XML preserves attribute IDs when resource-table names are obfuscated. Custom
  enum values stay numeric. TypedArray resolves by attribute ID first, allowing
  the bundled ConstraintLayout to recover the actual consent-screen constraints.
- Synthetic CardView painting/clipping now requires actual AndroidX/support
  CardView ancestry. Xiaomi's custom SketchCardView keeps its own grey/green
  backgrounds: Cancel is visible and Agree loses the erroneous white edge.
- Xiaomi's native identifier library requires BaseDexClassLoader.pathList,
  DexPathList.Element[] and makeInMemoryDexElements(ByteBuffer[], List).
  These are supplied with actual converted-code elements. A URL-classpath miss
  also searches installed dex elements, and code is defined through the receiving
  loader. Invalid DEX produces a recorded IOException, not fake success.
- The LocalActivityManager type is available for Xiaomi lifecycle reflection.
  Empty-manager queries follow the no-child case. Embedded child-activity window
  launching is explicitly unsupported; it throws rather than claiming success.
- Dialog content replacement invokes Window.Callback.onContentChanged. Floating
  windows dispatch their own global-layout/pre-draw/draw notifications. Reparented
  children no longer steal and kill their previous root's ViewTreeObserver.
- Real AppBarLayout widgets no longer receive placeholder-only minimum heights.
  This removes the synthetic blank blue strip in XSuite.

## Verified observations and limits

- Full Java/native builds, launcher packaging and self-containment audit passed.
- Independent-run state, bounded log retention and failure classification checks
  passed. Desktop capture is unavailable (ScreenCaptureKit error -3811), so actual
  launcher double-click/selected-Stop acceptance still requires user confirmation.
- Tata Power's real Report Outage form loaded its account/contact fields. The
  toolbar Back and host Back returned to the Outages screen. No report was sent.
  A later captured frame shows all three Outages button labels. The user's frame
  with missing labels remains a presentation symptom to recheck if it recurs.
- The production PDF renderer rendered all four cached bill pages. Synthetic
  matrix/rotation/clip checks passed. In-app bill zoom/pagination acceptance is
  still pending; renderer tests alone do not prove that interaction.
- Xiaomi's missing native-loader surfaces were traced by checked JNI: missing
  pathList, the wrong dexElements descriptor, then missing makeInMemoryDexElements.
  With these fixed, its real native library converted an 87-class in-memory DEX.
  The installed app reached sign-in and remained running through repeated frames
  without the earlier native startup crash. This does not establish successful
  login or device-control compatibility.
- Xiaomi's main activity still logged a lifecycle reflection failure on the
  missing LocalActivityManager type in that run. After adding the type, the real
  SmartHomeMainActivityLifecycle class and inherited signatures pass reflection
  checks. A fresh normal launch and user-driven login must validate the correction.
- The diagnostic Xiaomi process was deliberately terminated when ending capture.
  The launcher's canonical log at that time was an older process's log. A reported
  closure during login therefore cannot be attributed to a new login crash from
  that old log. The launcher process-ID guard addresses the misleading evidence.
- XSuite's initial option modal can show the app's activation form. Closing / Back
  can return to its main page; repeated option opens have also produced an empty
  modal. This remains unresolved. User explicitly deferred XSuite investigation.
  No license was entered or bypassed.
- Initial direct-runtime tests created generic Dock icons. Those instances were
  stopped; subsequent tests used the installed wrappers and their AppIcon assets.

## Checks and evidence

Run Java checks with JDK 21, `-Djava.awt.headless=true -Xverify:all`, and classpath
`test-runs/checks:runtime/build/lib/android-framework.jar:runtime/build/lib/macapk-loader.jar`.
Compile the matching `debug/*.java` files into `test-runs/checks` first.

- `AppCompatibilityCheck [Tata classes.jar]`: JSON, the actual XML parser,
  Application resources, protection constants and Android loader field descriptors.
- `WindowCompatibilityCheck [Xiaomi base.apk] [Xiaomi classes.jar]`: window content
  callbacks, overlay traversals, observer reparenting, optimized XML attributes and
  the actual bundled constraint solver. Set `MACAPK_FW_RES_APK` to the bundled
  framework-res APK.
- `CardChromeCompatibilityCheck`: custom card pixels and transparent corners.
- `InMemoryDexCompatibilityCheck <Tata classes2.dex>`: real DEX conversion,
  reflection-installed elements, definition in the receiving loader, XML execution,
  preserved buffer bounds and malformed-input reporting.
- `XiaomiLifecycleCompatibilityCheck <Xiaomi classes.jar> <Xiaomi base.apk>`:
  actual lifecycle-observer method-signature resolution.
- `python3 debug/pdf_render_check.py`: extracted production Quartz render path.
- `python3 debug/installed_run_check.py`: extracted production per-run Swift state.
- `python3 debug/launcher_failure_check.py`: extracted production failure classifier.
- `python3 debug/droidover_mmap_check.py`: production mapping boundary. Its injected
  mmap replacement covers both initial and RWX-retry calls; broker hooks are stubbed
  only in this isolated flags/errno test.

Evidence is under ignored `test-runs/compatibility/`, including isolated copies,
installed-wrapper run logs, per-app frames and four bill renderings. Pre-install
launcher/runtime backups are under `test-runs/compatibility/before-install/`.

## Contract references

- [Android JSONTokener](https://developer.android.com/reference/org/json/JSONTokener)
- [Android PdfRenderer.Page](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer.Page)
- [Android BaseDexClassLoader source](https://android.googlesource.com/platform/libcore/+/master/dalvik/src/main/java/dalvik/system/BaseDexClassLoader.java)
- [Android DexPathList source](https://android.googlesource.com/platform/libcore/+/master/dalvik/src/main/java/dalvik/system/DexPathList.java)
- [Android LocalActivityManager](https://developer.android.com/reference/android/app/LocalActivityManager)

## Latest Xiaomi login retry

Launcher build `261029.1614-ce1499e+dirty` is installed. Shared runtime identity:
`FRAMEWORK_ID=818cf68b1a19e650`, `JAVA_ID=7f85bf1e9fcae1d4`,
`JARS_ID=ec2bf4146d4e6549`, `NATIVE_ID=4eb4d34bca7b3d73`.

The fresh normal launch no longer logged the missing LocalActivityManager
onCreate failure. During a login-screen interaction, the app explicitly called
System.exit(0). That is still an unresolved user-visible closure; a zero exit
status does not establish a successful login. Exit handling now logs up to twelve
caller frames (method names only, no input values) before retaining the original
exit semantics. The user requested another retry; Xiaomi was reopened normally
without bitmap/tree/input recording and left open. Further validation requires
the user's interaction. Do not terminate this instance during the retry.

The attempted XSuite-only diagnostic install was rejected by automatic approval
review after the user deferred XSuite. That diagnostic code was removed. Later
installs contain the separately authorized Xiaomi/lifecycle/launcher changes.

## Xiaomi delayed-exit cause and correction

The bounded exit trace identified `SmartHomeMainActivity.o00OOooO`, scheduled by
`_m_j.meq` after the app's certificate comparison. The original APK contains a v3
signer with a cryptographically linked two-certificate proof of rotation. Its
legacy certificate MD5 is `d52e033c39b6f47a0248b2505a2d6a91`; its current
certificate MD5 is `8af5024f79efbd8529591ba319639fb6`. Both are real certificates
from the same unchanged APK. The previous implementation returned the newest
certificate through PackageInfo.signatures, causing Xiaomi's pre-rotation check
to schedule System.exit(0) after three seconds. That closure can coincide with
opening the login screen and does not depend on submitting credentials.

MacApkPackageManager now authenticates every proof-of-rotation link, validates the
terminal certificate against the current APK signer, returns the oldest signer
through GET_SIGNATURES, and exposes current signer plus history through
SigningInfo. Archive reads follow the same contract and cannot contaminate the
running package's cached identity. No expected fingerprint was substituted and
the application's check/exit calls remain intact.

`ApkSigningRotationCompatibilityCheck` passed: the actual Xiaomi signature-check
method, distinct legacy/current identities, archive reads, cross-package cache
isolation, altered signatures, terminal mismatch and truncated proofs. The full
build/self-containment audit passed; installed JARS_ID is now `5d3bce3898cf7226`
with the same `JAVA_ID=7f85bf1e9fcae1d4`. Xiaomi was reopened normally for the
user's retry; leave this instance running. Successful authentication remains
user-driven and is not yet an acceptance claim.

Contract: Android PackageParser's GET_SIGNATURES path explicitly returns the
oldest past signer for compatibility:
https://android.googlesource.com/platform/prebuilts/fullsdk/sources/android-31/+/refs/heads/main/android/content/pm/PackageParser.java
Rotation verification format:
https://android.googlesource.com/platform/frameworks/base/+/master/core/java/android/util/apk/ApkSigningBlockUtils.java

## Xiaomi post-login loading, icons and device package verification

The original post-login “Updating data…” failure was an Android/OpenJDK cookie
matching difference: Xiaomi creates default-version (v1) HttpCookies for
`.io.mi.com`, then requests nested `i2.api.io.mi.com` / `i2.core.api.io.mi.com`
hosts. Android allows those domain cookies; the JDK rejected the multi-label
prefix. Added the JDK 21 HttpCookie source with only Android's dotted-FQDN
matching rule changed. Framework-first class loading is unchanged. The fixture
uses the actual APK cookie builder with invented credentials and tests nested
hosts, apex, case, unrelated/suffix-lookalike domains, expiry, path and secure
restrictions. Successful own/shared device responses and the visible device list
were verified in the installed wrapper after the user signed in.

A packaging defect initially omitted newly compiled patch-module directories
from the fast build-to-bundle payload sync. `sync_payload_into` now stages and
replaces both module trees, removing stale classes. Full directory comparisons
and installed fixture runs confirm the shipped patch matches the build.

The selected Home tab used a LottieDrawable with a 156px intrinsic composition
inside a 52px ImageView. Changing drawable bounds alone clipped its artwork to a
small triangle. ImageView now retains intrinsic drawable coordinates and scales
the canvas, as Android configureBounds does. The complete Home icon was visually
verified in the installed app. `XiaomiIconCompatibilityCheck` tests an intrinsic-
space drawable and six frames from three unchanged Xiaomi animations.

Fixed-size floating panels were measured at their original dimensions and only
clamped during layout. They now receive the constrained measure specs first,
so right/bottom anchored children reflow when a window shrinks. The window
fixture verifies 896x1832 -> 582x1188 -> 896x1832, including anchored content.
Live resize acceptance remains pending: desktop capture began failing with
ScreenCaptureKit -3812 even after the user brought the window forward and the
control session was reset. A home screenshot before the latest restart showed
correct content at the smaller size, but this is not evidence for every modal.

The user's subsequent purifier-page retry revealed a separate device plug-in
verification failure: `javax.security.cert.CertificateException: Could not find
class ... com/sun/security/cert/internal/x509/X509V1CertImpl`. Xiaomi reports
“Couldn't complete action”, finishes LoadingRNActivity, and restores Home. Added
the missing legacy provider as an adapter to the JDK CertificateFactory and
X509Certificate implementations. Parsing, dates, signatures and provider errors
retain their real validation; no certificates, APKs or trust decisions are
replaced. The fixture uses the APK's MijiaRootCert.der, both getInstance overloads,
zero-based legacy version, validity limits, invalid input, altered signatures,
wrong keys and missing providers. The actual unchanged Xiaomi verification
method accepts the valid signature and rejects the altered one.

Installed matching identities after these corrections:
`FRAMEWORK_ID=594cc0a83e8709c9`, `JAVA_ID=053502987900f300`,
`JARS_ID=51d180bcd5f6a5f5`, `NATIVE_ID=4eb4d34bca7b3d73`.
Full build/self-containment audit passed; installed patch-module directory is
byte-identical to the build. Device controls becoming usable is still pending
live verification, rather than inferred from the certificate fixture alone.

Contracts:
- Android HttpCookie domain matching:
  https://android.googlesource.com/platform/prebuilts/fullsdk/sources/+/refs/heads/androidx-constraintlayout-release/android-35/java/net/HttpCookie.java
- Android legacy JSSE certificate API:
  https://developer.android.com/reference/javax/security/cert/X509Certificate
- Android window frame fitting:
  https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/view/WindowLayout.java

Live acceptance update: after installing the legacy certificate adapter and
restarting the normal `/Applications/Xiaomi-Home.app` wrapper, opening the purifier
card launched `PluginRNActivityPlugin1` instead of returning to Home. The rendered
page showed Connected, air quality, temperature/humidity, particulate readings,
and the Turn off / Level / Auto / Sleep / Manual controls. No device command was
sent. The app retains the user's login and device data. Follow-up Back/reopen
and live resize actions were again blocked by desktop-control stale-window
rejections followed by ScreenCaptureKit -3812; do not describe those checks as
passed. The runtime fixes and actual device-page rendering are confirmed.


## LG ThinQ package diagnosis and validation

See [LG package-validation update](lg-thinq-package-validation-2026-10-29.md) for
the installed missing-split guard, unchanged APK evidence, and the fresh-data
older-LG trial. Package completeness and cryptographic verification passed for
the older download; its separate inotify startup failure remains unresolved.
