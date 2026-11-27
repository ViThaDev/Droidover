# LG ThinQ mouse input, themes and menu labels — 29 October 2026

## Observed result and remaining appearance limit

The user confirmed that LG's energy chart now accepts mouse clicks, that the
bottom labels read Home, Report and Menu, and that all three labels are readable
after the palette repair. The user explicitly deferred testing real chart
dragging. The separate LG test retains its existing data and corrected phone
layout. No appliance command was used for verification.

Automatic dark/light switching remains limited by this particular LG
5.0.12120 APK. Its actual `STQApplication.setAppTheme()` selects AppCompat
`MODE_NIGHT_NO` in the normal, non-debug branch. Only its debug branch reads the
Light_Mode/Dark_Mode/System_Mode preference. The live run confirmed AppCompat
default mode 1 with the Mac/system configuration in night mode. The user selected
System, but after reopening LG again requested Light. We do not change its server
mode, rewrite its theme decision, invert colours or alter its stylesheets.

## Root causes and implementation

LG's CEM chart registers touchstart/touchmove/touchend handlers and obtains its
selection coordinate from changedTouches. The shared WebView document-start
adapter translates real primary mouse pointer gestures for widgets with touch
handlers into a single-touch sequence. It preserves the original target and CSS
coordinates, retains the target during capture/outside movement, and handles
release, lost capture, blur and page retirement. Cancelled or consumed gestures
suppress their matching compatibility click. Ordinary non-touch widgets,
keyboard activation, modified clicks and secondary clicks retain their routes.
Synthesized touch events remain untrusted; browser trust is not forged.

The WebView Java/native bridge now sends the effective Context theme's
isLightTheme result before content loads and when it changes. WKWebView receives
an explicit Aqua/DarkAqua appearance, allowing its real prefers-color-scheme to
select authored web colours. Missing isLightTheme defaults to light, following
[Android's WebView theme rules](https://developer.android.com/develop/ui/views/layout/webapps/dark-theme).
The real-WebKit fixture verifies both appearances and live media-query changes
without changing an explicitly coloured text fixture. This is not
algorithmic darkening of pages without authored dark styles.

A second, confirmed runtime discrepancy caused the washed-out native menu.
AppCompat changed the application's Resources configuration from night to day,
but ResourceIndex still served its boot-time night values. LG consequently
combined a light page with white selected text and pale inactive text. Updating
the application's night configuration now synchronously rebuilds the immutable
index when that qualifier changes, preserves the active theme anchor, and clears
drawable/layout caches. Temporary and system Resources cannot replace the
application's table. Host appearance updates already provide a matching table
and therefore do not cause an extra rebuild. This follows the requirement in
[Android ResourcesImpl](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/content/res/ResourcesImpl.java)
to pass the merged configuration into resource selection before serving resources.

LG's actual bottom-menu path calls StringKT.translate with names such as
`@CP_UX50_TAB_HOME`. Resources.getIdentifier rejected that leading reference
marker even though the APK and language pack contain the translations. The
generic resource-name parser now accepts the marker, including names with an
explicit type/package. Missing resources still fail; no menu words or arbitrary
translations are injected by the renderer.

## Verification

- LgMenuTranslationCheck invokes LG's actual translator with real APK resources,
  checks reference-name forms and missing-name behaviour. The previous framework
  reproduces the reference-name failure; the production framework passes.
- ApplicationNightResourceCheck uses LG's actual bottom selector, checking both
  checked/inactive colours across repeated night/day changes, an existing
  DayNight theme, theme-anchor preservation, self-update and temporary/system
  resource isolation. The previous installed framework reproduces the palette
  failure; the repaired framework passes.
- WebViewAppearanceCheck covers real platform and LG DayNight styles, explicit
  light/dark overrides, mutable themes and the missing-attribute default.
- webview_input_appearance_check.mm runs the production adapter core in actual
  WebKit with local HTML and nonpersistent storage. It exercises target and
  coordinate preservation, taps, movement/release outside, cancellation, single
  activation, untrusted-input rejection, keyboard/secondary-click routes,
  authored dark/light colours and recreation. The fixture invokes the gesture
  state machine directly; it does not establish automated native OS mouse input.
  Native event injection did not reach WebKit in this environment. The user's
  real chart click is the live input confirmation. Real dragging is deferred.
- Existing guest iterator and actual LG web-initialization checks pass, as do
  APK-completeness, launcher-failure and independent-run checks.
- Full runtime and launcher builds and the bundle self-containment audit pass
  before promotion. No account data is used in fixtures. Live screen dumps,
  WebView console and account-payload logging remain disabled. Temporary
  theme-only diagnostic instrumentation was removed from production source.

## Rollout

Installed launcher **261029.1958-ce1499e+dirty** and staged its shared runtime.
Runtime/launcher builds and the self-containment audit passed. The menu,
appearance and palette checks also pass against the installed framework, whose
SHA-256 matches the tested candidate. Build identities:
`JAVA_ID=139426c0e1c6bf7e`, `JARS_ID=c9fac1c6079bf2cc`,
`NATIVE_ID=893c1e2561d7ec5d`.

The previous launcher/runtime bundle and the installed LG APK/data hash snapshot
are retained under ignored `test-runs/lg-input/before-install/`. Before/after
hashes confirm that the installed LG APK and **3,044 saved-data files** are
unchanged. The installed APK is 5.0.12120, as already recorded before this rollout;
this is a runtime update, not an APK downgrade or replacement.
The separate LG test's account state is retained in place without copying it
into fixtures or another installation. Private test evidence stays in ignored
`test-runs/lg-input/` and `test-runs/lg-inotify/`.

Google Maps/home-address support, appliance commands and login/control
compatibility remain separate. The preceding
[screen and layout report](lg-thinq-screen-repair-2026-10-29.md) describes the
already verified phone layout and initialization repairs.
