# Shared Google account lookup — 16 November 2026

Status: shared account API changes are implemented and tested; the administrator
installer 2.36 is installed. The live sanitized report confirms Messages receives one approved account and its service features. It still reports “Failed to load accounts” later in the SDK pipeline. Real-account sign-in and phone pairing remain unverified. Do not describe this as end-to-end working before testing the
installed protected Messages process.

## Cause

The ordinary Messages launcher still selected the old shared runtime. The patched
standalone test displayed its welcome page, but then failed account lookup in
`eivi.i(Context)`, Google's bundled GoogleAuthUtil implementation. The registered
account provider and SDK compatibility adapter were enabled only for Authenticator.
A standalone test process also has no verified protected-account session.

## Changes

- Register the standard accounts provider for every GMS-enabled app. Its calls
  still use the native broker, which authenticates the executing app and enforces
  account/scope grants. Missing service access remains an error, never a fabricated
  empty account list.
- Identify standard GoogleAuthUtil methods by the provider authority, SDK marker,
  operation marker and public static method descriptors. Route account enumeration,
  feature filtering, Google account ID lookup and token requests to the existing
  shared implementation. Keep unrelated GMS availability/signature checks intact.
- Keep Authenticator-specific profile, consent, menu and task rewrites restricted
  to Authenticator. They are not enabled merely because another app has the provider.
- Allow any verified app session to use the saved-account chooser. Each app still
  requires its own account approval; token scopes still require their own grants.
- Route normal Finder/Dock launchers to a protected guest when a matching package
  is installed. This is only a routing hint: the broker rechecks the selected APK,
  its signer/digest, installed code and process identity before creating a session.
- Permit all protected guests to reenter the manager when opened without a session
  descriptor, instead of restricting this entry path to Authenticator.
- Update installer preparation to include the normal Messages and Authenticator
  launchers and their immutable protected guests. User app databases, Keychain
  contents and existing per-app permissions are not included in the package.

## Checks

Passed:
- Messages' unchanged `eivi` bytecode with JVM verification: enumeration, account
  ID, feature filtering and invalid token scope rejection, using invented accounts.
- Shared provider lookup for another package; mismatch rejection; unavailable
  protected service fails closed; unrelated GMS checks are not rewritten.
- Existing Authenticator account compatibility regression suite.
- Native memory-vault broker suite, including Messages requiring its own account
  approval, process identity, session enrollment, scope checks, revocation, PID
  reuse, sign-out and redaction. No real account vault was opened.
- Production Swift launcher stub compilation and generic/nested protected guest
  routing checks.
- Java/native builds, package dependency audit, payload membership and strict code
  signature verification for both normal launchers and protected guest bundles.

## Deliverable and installation boundary

`build/Mac.apk-Installer.pkg` (package version 2.36) contains the runtime/account
service update plus both normal application launchers. The canonical launcher GUI
binary is retained because the current session cannot start the SwiftUI compiler
macro subprocess sandbox; its existing `--protected-launch` entry point supports
both packages. Updated GUI routing source is included for future full builds.

The installer must be run by the user: `/Applications` and the administrator-owned
protected-account installation are outside the session's writable paths. Quit
Messages and Mac.apk, run the installer, then open the normal Messages icon and
approve its own account request. A real account sign-in test must follow this
installation before claiming the remaining account error is resolved on-device.

Known limit: nonempty GoogleAuthUtil token options are still rejected until their
semantics are implemented; the change does not promise every Google SDK API or
arbitrary Android app is compatible.

## Follow-up 2.37: Dock handoff and missing error evidence

The ordinary launcher and the protected guest both registered visible processes.
Messages also lacked the protected presentation treatment already used by Authenticator.
Messages now uses a physically named Messages.app, localized name and its original
icons; the ordinary handoff wrappers use LSUIElement so only the real app owns a
Dock tile. Package/signer IDs and sandbox container IDs stay unchanged.

The installed 2.36 broker report showed successful Messages accounts, services and
feature-filter calls, so repeating the provider change cannot resolve the later
error. Version 2.37 captures the existing RC03 arie failure callback through a
same-stack-effect call rewrite, preserving original logging and failure handling.
Only bounded exception type names, bytecode stack sites and existing numeric/fixed
API labels reach the broker diagnostic event buffer. No Throwable message, account
name, credentials or tokens are recorded. A live run of 2.37 is required before
identifying or claiming to fix the remaining account-model failure.

Validated: Java/native builds; original arie callback JVM verification; logging
forwarding/error propagation and private-message redaction; shared account lookup;
native memory-vault authorization suite; protected routing; staged named bundles,
icons, hidden wrappers and strict signatures.

## Follow-up 2.38: requestGoogleAccountsAccess

Owner's current screenshot identifies the recoverable GMS-query branch, not the
nonrecoverable account-load snackbar. RC03's fjee.call() inlines
GoogleAuthUtil.requestGoogleAccountsAccess(Context): it calls eivi.g(Context,int)
for Android Play services availability, then binds IAuthManagerService and calls
requestGoogleAccountsAccess(packageName). That process does not exist in Mac.apk.
Enumeration/feature routing did not cover this separate access request.

Route only that pinned Callable to a shared requestGoogleAccountsAccess operation.
The operation validates the context against the shared provider, requests the
actual approved account list from the authenticated broker and succeeds if access
is already granted. Otherwise it uses the existing native saved-account chooser,
which requires explicit per-app approval; cancellation returns false. An absent
broker or mismatched caller still throws. Global GMS availability, signatures and
other APIs are unchanged.

Also capture arie's recoverable-error logging call, preserving original logging,
so the same redacted report covers either error branch. The prior diagnostic
hook covered only its nonrecoverable branch.

Tests exercise the original fjee.call() bytecode with an invented approved account,
JVM verification, missing-broker denial, caller mismatch, unchanged unrelated GMS
checks, original arie callback verification and error propagation/privacy. Existing
Authenticator compatibility regression suite is run separately. Real installed
Messages account selection and phone pairing still need the owner's test.

## Follow-up 2.39: Messages GoogleOwner profile loader

Receipt 2.38 is installed but the owner still sees the recoverable Play services
query error. The fresh report continues to show approved accounts/features and no
account-ID queries. Source comparison identifies fjgx.e(), Messages' People owner
repository: it calls fjed.a()/b() for device/service accounts but independently
requires ejpw.l(Context,10000000) and a People API owners query. Its i(status)
produces ejqq plus a recovery Intent, matching arie's “Fix it” branch. That branch
has no log call, so the earlier diagnostic logger hooks do not run there.

Use the same approved-account/email/Google-returned-ID metadata strategy as the
working Authenticator GoogleOwner adapter. Messages retains its own fjek/fjea
model, fykd immutable list and ListenableFuture. Only pinned fjgx.e() is routed;
global Play services/signature/availability checks stay intact. No paid membership,
age or optional Google profile data is invented. Wrong caller/provider and broker
denials stay failed futures. The broker, scope approvals and sandbox identity
checks are unchanged.

Capture arie's recovery Intent getter to report bounded typed errors even when
there is no log statement, then call its original getter and preserve its result.
Both recoverable SDK exception classes are covered.

Checks passed: original fjgx.e() with null Android clients, two invented accounts,
real stored ID vs missing-ID metadata, no inferred G1 membership, failed future
for caller mismatch, original recovery Intent semantics and original arie class
verification. Shared account/access tests and Authenticator compatibility suite
pass. Live account selection and pairing remain unverified until the owner runs
this installed build.

## Follow-up 2.42: selected-account ID resolution

Owner reports the splash follows selecting their account. Installed 2.41 diagnostic
markers confirmed WebKit page start/finish, handshake resource, port creation,
transfer and a received port message. They do not prove application-level message
responses, token issuance or end-to-end sign-in.

The bundled Messages TikTok account data synchronizer fuhh holds eixt, the
AccountDataService.API client whose a(String) calls
IAccountDataService.getAccountNameFromAccountId. Authenticator already routes
that same operation through approved stored Google IDs. Messages previously left
this API pointed at the unavailable Android GMS process. The RC03 client is now
routed to the same visible-account matching helper; it retains the bundled emfu
Task and SDK exception/status for unknown IDs. Duplicate IDs, mismatched caller
and unavailable broker fail closed. Global GMS signatures and sandbox checks are
unchanged. This is a verified missing operation, but its role in this particular
splash remains unproven until the owner tests real selection.

Redacted fixed markers additionally indicate local-to-page replies and whether
the Messages account picker had a result recipient. The in-memory broker log does
not store account names, page URLs, content, tokens or result IDs.

Checks: actual eixt bytecode with JVM verification and fixture account, missing,
duplicate, wrong-caller and absent-broker failures; Authenticator reverse-ID
regression; Messages owner models; WebView message channel; broker identity,
permissions and diagnostic whitelist. No real account or phone-pairing test was
run in this environment.
