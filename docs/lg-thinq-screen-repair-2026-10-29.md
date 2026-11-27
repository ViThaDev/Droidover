# LG ThinQ internal screens and phone layout — 29 October 2026

## Verified result

LG ThinQ 5.0.12120 now opens its Air Conditioner device page in the separate
test installation. The user confirmed that its controls appeared, then supplied
an image showing an incorrect two-column layout. After the orientation repair
and another reopen, the user confirmed that the layout was correct.

No power, temperature, schedule, cleaning or other appliance command was sent by
the agent. Opening the page and showing its options does not establish command
delivery or every feature's compatibility. Google Maps and the Up Center URL
failures recorded in the earlier investigation are separate, unresolved issues.

## Screen initialization failure

LG's actual `ThinQWebviewFragment$3.handleMessage` iterates an `ArrayList` of
initialization listeners for message 1012 (`GCM_INIT`). Its actual
`WebViewManager$prepareReactWebView$1$1` listener removes itself during that call.
Android's iterator keeps an initial size limit; OpenJDK instead tests its cursor
against the changing size. After the final listener removes itself, OpenJDK
attempts another `next()` and throws `ConcurrentModificationException`, interrupting
the remainder of screen setup. Android finishes that iteration.

The source contract is [Android libcore ArrayList.Itr](https://android.googlesource.com/platform/libcore/+/master/ojluni/src/main/java/java/util/ArrayList.java).
The guest adapter `GuestArrayListIterators` implements the stable limit and
delegates element access, mutation, ordering and fail-fast checks to the original
iterator. Structural changes before an unconsumed element still fail. It does
not catch or suppress modification exceptions. Custom collections and ArrayList
subclasses pass through unchanged; host/runtime-owned collections are unchanged.

`ClassFileRewriter` routes guest virtual/interface iterator and list-iterator
factory calls through this adapter. Stack effects, instruction positions and
stack-map frames are preserved, including interface-call padding and walking
past table/lookup switches with method-relative alignment. The existing
rewriter pre-scan includes the new pattern. The comparison/rollback gate is
`MACAPK_ANDROID_ARRAYLIST_ITERATORS=0`.

## Incorrect device-page layout

LG's bundled React orientation module (`wrm/TCM/TCM.bundle.js`,
`src/libs/util/orientation.js`) prefers `screen.orientation.type` over its
viewport media-query fallback. WKWebView exposes the Mac monitor's orientation,
which can be landscape while the Android guest canvas is portrait. LG therefore
selected its landscape device page, matching the supplied screenshot.

The WebView bridge now installs orientation getters at document start using the
committed full guest canvas dimensions already supplied by Java. This matches
the runtime's existing Android `Display.getRotation()` contract: primary portrait
at 0 degrees and primary landscape at 90 degrees. It retains the native
`ScreenOrientation` object, event target and supported APIs. A real guest
orientation change updates the live page and dispatches modern `change` and
legacy `orientationchange` events. The detach/hide 1x1 sentinel does not reset the
display or emit an orientation change. Registered JavaScript interfaces and the
existing scroll/console/XHR scripts survive script-set refreshes.

This does not implement four-way physical rotation or otherwise broaden the
existing Android Display model. Initial orientation is injected into subframes
too; live updates currently target the main document. It does not change LG's
APK, CSS, menu data, security checks or appliance behavior.

## Validation

- `GuestArrayListIteratorCheck` and `GuestIteratorFixture` run with full JVM
  verification. They cover concrete/interface factories, stable exhaustion,
  genuine fail-fast behavior, indexed and bidirectional iteration, iterator
  mutation, bulk iteration, error cases, custom collections and callbacks after
  both switch formats.
- `LgWebInitializationCheck` uses the production AppClassLoader and LG's actual
  handler plus actual self-removing listener, with only their callback
  dependencies initialized. The disabled-gate baseline reproduces the original
  exception. The repaired production and installed frameworks complete it.
  This offline check uses no account data, network, UI or appliance commands.
- `webview_orientation_check.mm` runs the production script in real WebKit with
  a nonpersistent store and local HTML. It checks document-start orientation,
  native object/API preservation, rotation events, return to portrait and
  unchanged-orientation/hide-sentinel behavior.
- The full Java/native runtime build, final launcher build and self-containment
  audit pass. Guest file-namespace, APK completeness, launcher-failure and
  installed-run regression checks pass. The user confirmed both visible results
  after reopening the LG test.

## Deployment and preservation

Installed launcher **261029.1852-ce1499e+dirty**, with the shared runtime staged
by the normal promotion scripts. `JAVA_ID=16fd2e0b0f49a3c5`,
`JARS_ID=4eb054db4a193dca`, `NATIVE_ID=893c1e2561d7ec5d`.
The previous complete runtime/control-panel bundle is retained at
`test-runs/lg-screen/before-install/Mac.apk.app`.

At the final pre-install audit, the installed LG wrapper already contained
5.0.12120, rather than the 5.2 APK recorded during the earlier investigation.
This deployment changes the runtime only. Its installed APK and **1,843 saved-data
files** were hashed before and after promotion and are unchanged. The visible
test continues to use `test-runs/lg-inotify/fresh/android`; its user-entered
account state was retained without copying it into fixtures or another installation.
The Desktop source APK was no longer present, so testing reused the complete APK
already held in the isolated installation. No additional download was needed.

Private artifacts and filtered evidence remain in ignored `test-runs/lg-screen/`
and `test-runs/lg-inotify/`. Screen, account-payload and WebView console logging
remain disabled for the live test. The initial file-watch repair is documented
in [the preceding report](lg-thinq-inotify-2026-10-29.md).
