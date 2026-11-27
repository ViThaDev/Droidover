# LG ThinQ 5.2.14330: sign-in with Mac Chrome

## Implemented

- Only `WelcomeActivity` call sites for AppAuth's `VersionedBrowserMatcher.matches`
  are adapted. The original matcher runs first. A rejected descriptor may use
  the host bridge only for the canonical `CHROME_BROWSER` matcher and the
  non-Custom-Tab `com.macapk.host` descriptor. No Android Chrome package,
  certificate, or Custom Tabs service is fabricated. Android candidates retain
  the original package/version/certificate checks.
- Mac Chrome is located by its bundle identifier and checked with Security's
  `SecStaticCodeCheckValidity`: Apple trust anchor, `com.google.Chrome`, Google
  team `EQHXZ8M8AV`, strict validation, and all architectures. Discovery is
  cached briefly; launch revalidates the exact application path.
- After the normal external-URL and recent-user-input gates, LG HTTPS requests
  returning to `com.lge.lgthinq` use the explicit Chrome application URL. They
  do not use the default browser or the embedded sign-in window.
- The callback must resolve to an exported activity in this LG package. The
  wrapper must already claim the scheme, and a native macOS app owning the
  scheme prevents takeover. Current wrapper metadata is read directly from
  its plist, rather than NSBundle's cached metadata.
- Registration waits for the macOS completion handler and verifies the resulting
  default handler before opening Chrome. Native failures produce a visible LG
  sign-in error; they never imply successful authentication.
- A host activity cover pauses/stops AppAuth's management activity. Return links
  use the existing Apple Event/stub inbox path. A callback abandons the host
  cover's restoration responsibility: the receiver's singleTask activity
  transition delivers onNewIntent before resuming the original management
  activity. AppAuth retains the request, PKCE, response parsing, and state
  validation. Returning to LG without a callback cancels through the ordinary
  AppAuth resume path. In-flight callbacks are deduplicated by bounded hashes;
  raw callback values are not retained in that deduplication set.
- Changed host handoff log messages redact URL queries/fragments and avoid
  exception messages that could include full URLs.

## Verification

- Full Java/native build passed. The earlier repeated-raise regression passed:
  sent SIGTRAP delivery on separate threads, Linux SI_TKILL, and the genuine
  repeated-fault guard.
- `debug/LgChromeCompatibilityCheck.java` passed with JDK 21 and `-Xverify:all`.
  It loads the actual converted LG browser-selection method and actual AppAuth
  classes. Cases cover verified/unavailable host Chrome, Custom Tabs exclusion,
  accepted/rejected Android certificate fixtures, matching and mismatched OAuth
  state, authorization-code preservation, AppAuth cancellation, callback path
  matching, duplicate completion, ordering, and query/fragment redaction. All
  OAuth values are invented.
- `debug/host_chrome_check.mm` passed with normal macOS access: genuine Google
  Chrome accepted; missing and other-signer applications rejected; invalid
  launch path rejected; actual LG callback metadata accepted and unrelated
  app/scheme metadata rejected. Restricted execution can falsely fail Chrome
  signature verification, so a restricted failure alone is not an installation
  integrity diagnosis.
- Package signature/deep verification and dependency audit passed. The first
  live handoff failed its wrapper-metadata check; reading the current plist
  fixed that failure. The corrected normal installed launch opened LG's
  `Enter ID | Login` page in Google Chrome. Runtime logs record the verified
  Chrome handoff and contained no authorization URL query values in the check
  performed before credential entry.

## Installed state and acceptance boundary

Launcher build `261030.1642-ce1499e+dirty` is installed. Runtime identities:
`JAVA_ID=3bb577e19a0129aa`, `JARS_ID=77b59a02c754b8bb`,
`NATIVE_ID=466464f1e61a334d`. The final runtime executable includes the corrected
metadata check; the launcher's displayed build identifier is unchanged by that
native-only correction.

Recoverable pre-install copies of Mac.apk and LG ThinQ are under ignored
`test-runs/lg-chrome/before-install/`. Existing LG data was not reset or migrated.
Build logs and offline evidence are under `test-runs/lg-chrome/`.

The first real returns reached LG but an independent host uncover resumed
AppAuth before its return intent. AppAuth canceled, and the subsequently
created management activity logged `No stored state`. The final correction
transfers restoration to the activity stack instead of posting that early
uncover. Its regression checks verify that callback completion abandons the
cover without resuming AppAuth; cancellation still uncovers normally.

Live update after the return-order correction: the user completed Chrome's
login, the normal installed process received `com.lge.lgthinq:/oauth2redirect`,
and `onNewIntent` reached the original AuthorizationManagementActivity. LG then
started `DashboardActivity50`; the prior `No stored state` error was absent.
This confirms the real Chrome handoff and return with the app's own response
handling. The user confirmed: "Returned to LG and signed in." Appliance control
has not been tested. Leave this process running.

A separate post-login error was recorded on `GmsTaskDispatcher`:
`NullPointerException: invalid null looper`, from the location request reached
by DashboardActivity50's task-success callback. The callback stack originates
at the framework TaskImpl success listener. The runtime continued logging
afterward. This is a subsequent location/task-dispatch issue, not a repeat of
the browser-selection, callback-state, or startup-signal failures. It remains
unresolved and is not a claim that every dashboard function works.

The final runtime log check found zero authorization URLs with exposed state,
code, or token query parameters. No credentials were entered by the agent.
