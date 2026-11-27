# Messages web-view restoration candidate — 17 November 2026

Messages still fails after account selection on the installed 2.45 runtime.
The protected diagnostic report records a successful token operation, completed
account switch, activity-result delivery and post-selection message-port traffic.
These markers do not establish a completed web sign-in or phone pairing.

Safari Web Inspector identifies the top-level document as `/web/satelliteLoader`.
An immediate expression returns `window === top` as true. A delayed sample,
with Messages brought to the foreground by the user, reports document visibility
as hidden. Widening the window did not recover it; the app displayed its loading
failure dialog. This establishes the observed hidden state, not its cause.

## Change

When an activity installs/restores its content, the runtime creates a replacement
native canvas host. An existing Android WebView may have unchanged bounds and
remain attached throughout a stop/resume. Its usual placement code is gated by
the cached bounds and visibility; it otherwise depends on a later draw and a
native host-lost event to rearm that cache.

The content-install path now explicitly refreshes existing WebViews in the
installed tree after the native content swap is queued. This immediately sends
their real geometry and visibility to the new host. It does not refresh pages in
other activity trees, create a new page, navigate, change cookies, or override
app-requested visibility. Reattachment also invalidates the frame cache.

The protected report accepts fixed placement markers (`host_restored`,
`view_detached`, `view_unlaid`, `view_visible`, `view_hidden`) and their selected-
account variants. No addresses, page contents, account names or tokens are
included. Markers are deduplicated and sent on the existing diagnostic executor.

## Validation and limits

Java/framework and native runtime/account-service builds pass. The native broker
regression verifies the new stage allowlist and diagnostic redaction.
`WebViewHostRestoreCheck` uses a disposable JNI placement recorder: it reproduces
the unchanged-bounds cache retaining a prior simulated host, then verifies that
the explicit restoration sends placement to the replacement host without a
draw. It also verifies isolation of another tree and preservation of hidden,
detached, destroyed and not-yet-created page state. This checks placement calls;
it is not an end-to-end WebKit rendering test.

Activity content parenting, message-port lifecycle/handler delivery, real
Messages switch callback verification, and Authenticator account compatibility
regressions also pass with JVM bytecode verification enabled.

The candidate installer is version 2.46. Messages sign-in, pairing and messaging
remain **unverified on this candidate** until the user installs and tests it.
If the splash persists, the new fixed placement markers distinguish Java
visibility from a missing content-host refresh in a fresh protected report.

## Live 2.46 result

The installed receipt verifies version 2.46. The user still sees the splash.
A fresh report collected at 16:11:59 UTC contains `view_visible`,
`host_restored`, successful token issuance, `picker_ok`, all four successful
selected-switch markers, `activity_result`, and selected port receive/reply.
It has no `view_hidden`, `view_unlaid` or `view_detached` marker. The restore
marker precedes `picker_ok` because Activity.finish restores the underlying
activity before recording the picker marker. This verifies that the new hook
ran; it does not establish WebKit's native window/visibility state. The change
was insufficient to make Messages usable. Do not present 2.46 as a verified
Messages fix. The next investigation needs the web page's actual failure
location or native attachment state rather than another inferred account fix.

## Web script evidence

The user supplied the public gstatic `messagesweb.mw.en_US.4ckPRLNSxfk.O`
`m=mw_b` script address. Its immutable resource was downloaded without cookies
to the disposable test directory for analysis. The observed Trusted Types
exception is reported through the outer `_DumpException` at minified line 765,
then the file-level catch at line 2346. That reporting location alone does not
identify the original failing API call.

The source's `goog#html` factory explicitly supplies all three identity callbacks,
including `createScriptURL`. Do not remove Trusted Types or install a permissive
replacement policy on the basis of the error text. WebKit's public source uses
the same missing-member error for a callback that cannot execute, as well as a
missing callback. Native attachment/active-document state remains relevant.

A synthetic WKWebView check was compiled at
`test-runs/shared-accounts/trusted-types-check`. It uses a nonpersistent local
page and tests that all three supplied callbacks work and an absent callback
still throws. The execution sandbox prevented its local page from finishing
loading, so no native API failure or pass is claimed from that run.
`debug/check_trusted_types.command` lets the user run this same harmless local
fixture in Terminal and save its output for inspection. No real account data or
network requests are involved in that fixture.

## Basic native API result and offline comparison

The user-run native report at 16:53:31 UTC passed every supplied handler in
visible, hidden, detached and restored fixture phases. A missing handler still
threw TypeError in every phase. The document reported hidden even in the
nominally visible sample phase, so document.visibilityState alone is not a
reliable diagnosis of this application's missing startup completion.

A second compiled check (`debug/messages_public_web_check.mm`, launched by
`debug/check_messages_offline.command`) replays the anonymously fetched public
loader and the exact user-supplied gstatic script in a nonpersistent store.
External resources are blocked by CSP; connection hints are removed; only the
in-memory initial document navigation is allowed. The downloaded script runs at
document end after the public loader's inline configuration. No private app
container, saved account or installed browser store is read.

It compares a baseline with a callback-retention candidate used only in this
fixture. The candidate forwards native policy creation and its actual options
through a Proxy, retaining functions read during native dictionary conversion
in a WeakMap keyed by the returned native policy. It supplies no replacement
handler, changes no callback result and keeps missing handlers invalid.
Both modes check that native rejection remains enabled. The comparison is not
yet run outside the execution sandbox; no production retention shim or new
installer has been delivered. Output uses fixed error categories and types,
not messages or page data.

### User-run offline result

The report saved at 17:03:50 UTC contains identical baseline and retention
results. Both reach `ready: complete`, both preserve rejection of a missing
handler, and both report one TypeError and one Error in the generic category.
Neither mode records the specific `policy_callback` or `null_object` category.
The offline replay did not reproduce the observed installed-app failure and
does not establish that callback retention fixes it. Do not ship that candidate
as a Messages fix based on this result. The exact cause of the live splash
failure remains undetermined; installed 2.46 is not verified usable.
