# Protected shared Google login: implementation and verification

Status: **development candidate, incomplete; do not recommend for a main account.**

No Google Cloud project, OAuth client setup, API key, Chrome cookie extraction,
or Chrome-session reuse is part of this implementation. The existing one-time
Google EmbeddedSetup window remains an unofficial device sign-in mechanism.
Google can reject it; working storage is not proof that Google sign-in or
Authenticator sync works.

## Implemented

- `macapk-accounts`, a separate hardened native process, owns the sign-in window,
  native Security.framework Keychain access, account state, and permission state.
- A private worker receives an in-memory account snapshot over anonymous pipes
  for Google exchange/refresh. Its environment is allowlisted and its classpath
  contains trusted framework code and apksig, never guest APK classes. Errors
  and Google navigation logs do not include response bodies, URLs or secrets.
  Worker JVM attach, dynamic agents, performance data and heap-on-OOM output are disabled; JVM fatal output is directed to /dev/null.
- The old command-line Keychain implementation and plaintext fallback are gone.
  Android app processes cannot retrieve the master credential through GmsStore,
  JNI sign-in, or an account-service operation.
- The broker checks kernel socket peer PID, UID, process birth time and native
  code identity. Its account protocol has account/scope consent and revocation;
  these paths are exercised with a synthetic worker in native tests.
- APK contents and all installed splits are cryptographically verified by AOSP
  apksig. Package, signer and aggregate package digest are recorded separately
  from untrusted request fields.
- Authenticator's account provider and account-profile bridge use shared account
  APIs. Unsupported operations return errors rather than fabricated success.
- The launcher Accounts panel manages the native service, migration, sign-out,
  permissions and cancellation; only the isolated test launch can receive an app session.
- Migration reads legacy properties and old opt-in Keychain items, writes the
  new vault, verifies readback, then cleans the old credentials. A denied or
  failed Keychain operation preserves the plaintext source. Public device
  metadata remains; unused platform signing private keys stop being generated
  and are migrated before removal. Authenticator application data is untouched.

## Two security boundaries

### Protected service installation

Ad-hoc signing by itself is insufficient: copying a signed helper beside an
attacker's worker or jars must not let the copy read credentials. Consequently
production startup requires the exact administrator-owned directory:

`/Library/Application Support/Mac.apk/ProtectedAccounts`

Every ancestor and payload file must be root-owned, without group/other write
permission, symlinks or extended ACLs. The helper, runtime, Java image, libraries,
jars, and a signed native manager snapshot are included. The helper refuses a
relocated/user-owned installation before accessing Keychain. Administrator
installation is required, but the service runs as the signed-in user, not root.

`scripts/package_protected_accounts.py` prepares the local Installer package;
it does not install it. It checks signatures and rejects external native-library
dependencies. Build the launcher first. A matching package must be rebuilt for
updates that change the launcher/runtime signatures. Keychain approval after
an ad-hoc signing change can still be necessary, with no plaintext fallback.

### App execution identity — App Sandbox redesign

The user approved the broader isolation redesign after the writable-cache issue
was identified. The candidate now has a separate `Run isolated test` action:

- The installer includes an immutable App Sandbox bundle for each verified APK
  version. The bundle, executable, original APK set and runtime dependencies are
  administrator-owned. The existing converted-code cache is not reused.
- Each package/signer gets a separate macOS container. Android code caches and
  data are generated inside that container. The normal installed app and its
  data remain separate during testing.
- Only the native account service can create an account session. It verifies the
  selected and installed APK sets, starts the signed isolated executable itself,
  records its kernel PID/birth/code identity, and supplies a private socketpair.
- Sandboxed runtimes require that authenticated bootstrap channel before parsing
  any command-line options or loading guest classes. Execution arguments are
  constructed from the immutable bundle and the app's own container; arbitrary
  launch settings, Java agents and JVM overrides are excluded.
- Account requests use the inherited session channel. It is not discoverable
  through a shared socket filename and is close-on-exec for descendant helpers.
  The broker closes unrelated descriptors when starting an app.
- The old manager operation for registering arbitrary running PIDs remains
  disabled. Legacy app processes cannot obtain protected account sessions.

Apple documents separate sandbox containers, user-selected file access, and
code-signature-based checks for accessing another app's container in
[Accessing files from the macOS App Sandbox](https://developer.apple.com/documentation/security/accessing-files-from-the-macos-app-sandbox).
The design uses App Sandbox entitlements rather than a custom sandbox-exec
profile. Development signature changes may cause container-access approval
prompts; they must be handled visibly. No shared app group or Keychain access
group is granted to guest apps.

This is still a candidate. Native two-app probes have passed own-container writes
and rejected foreign-container/outside writes. The real JVM/session bootstrap has passed for Authenticator and LG ThinQ; native helper-process inheritance has also passed. Actual account reuse, updates, and service requests still need end-to-end testing. App Sandbox protects against
unapproved access; it cannot retract a token an approved app already received,
or protect against the user explicitly granting additional macOS access.

## Checks performed

Automated tests use invented credentials and disposable directories, except for reading public APK/code artifacts. Separately, the user completed Google sign-in privately in the installed test service. The saved-account marker and account-access prompt show that account storage completed, but Authenticator still returns to account addition after restart. Account reuse and sync have failed verification; do not ask the user to repeat the password entry to work around this.

- Full runtime C++/Objective-C++ and Java build: passed.
- Launcher build and self-containment audit: passed; final candidate rebuilt
  after account UI changes.
- Native process identity/enrollment, zero/one/multiple accounts, permission
  denial, injected migration/readback failure, simulated locked vault, scoped
  cache invalidation, APK replacement, revocation, PID reuse, sign-out: passed.
- Relocated service and user-owned executable installation: rejected.
- Native App Sandbox A/B probes: each wrote its own private test data and was
  denied writes to outside files and the other test container (EPERM). A shell
  subprocess inherited the restriction and was denied the same write.
- Native Keychain synthetic item: write/readback passed, read after process
  restart passed, test item deleted. Separate test service name; production
  account vault was not accessed. Normal Keychain access was needed for this
  check; the restricted tool environment denied it as expected.
- Java worker migration and cleanup, signed real Authenticator APK set,
  modified APK rejection, guest master-credential denial, disabled credential
  command line: passed.
- Real Authenticator 7.2 bytecode with synthetic zero/one/multiple accounts and
  local profiles: passed. This is an offline compatibility test, not a real UI
  chooser/sign-in/sync result.
- LG ThinQ original AppAuth state/certificate checks, routing and log-redaction
  regression test: passed. Real LG sign-in was not repeated.

Logs are under `test-runs/protected-accounts/`. The existing installed runtime,
Authenticator data, real account store and recovery data have not been replaced
or migrated by these checks. The first installation attempt was cancelled after a final signing check failed. The corrected package passed complete signature checks and was installed through macOS Installer with the user’s authorization. It uses a separate test-manager identity and preserves the current apps and data. The installed Authenticator runtime self-test passed the private broker bootstrap, own-container write, foreign-container denial and immutable-code denial, and exited successfully. LG ThinQ’s corresponding isolated-runtime check also passed.

## Account-reuse repair candidate (2.1)

- Prepare the Authenticator-only account provider before guest classes load, so early class definitions receive the existing account bridge.
- Notify account listeners and send the accounts-changed broadcast after a successful shared sign-in.
- Add bounded in-memory diagnostics limited to operation names, package identifiers, counts, public attribute presence and fixed error categories. No addresses, tokens, passwords, Google response bodies or verification codes are recorded.
- The installer stops only processes under the fixed protected-test installation before replacing its code. Saved Keychain state and app containers remain intact.
- Synthetic chooser/provider routing and account-change notification checks passed. These changes remain unverified in the installed real account flow until the update is installed and account lookup is reproduced without entering credentials again.

## Still required

### Account feature matching repair (candidate 2.3)

Follow-up: 2.3 is installed and its installation/signature checks passed.
The user reproduced a signed-out home screen whose profile-menu Sign in and
crossed-cloud controls have no visible effect. Redacted IPC events confirm one
saved account and available service metadata; neither control reached
`choose-account`, `signin`, or the feature-filter lookup. The exact UI failure
is not established. ScreenCaptureKit error -3811 blocks computer control.
Candidate 2.4 adds bounded Authenticator-only click entry/return/error,
activity-start and overlay-error events. Exception messages and arguments are
excluded; an identifier-only code location may be recorded for an error.
Runtime/launcher builds, actual Authenticator synthetic-bytecode checks, native
broker tests and staged signature checks passed. Installer was opened for 2.4;
installation and reproduction are pending. No sign-in or sync success claimed.

2.4 was installed and reproduced. Its trace proves click dispatch occurs, then
ActivityHost.macapkAnf throws ActivityNotFoundException, caught at overlay touch
dispatch. Authenticator's actual `dsd` callbacks request ADD_ACCOUNT_SETTINGS
(Google-only account_types) and SYNC_SETTINGS; neither had a runtime handler.
Candidate 2.5 routes these actions only for Authenticator and only for the
Google account type. Add account opens the protected saved-account chooser and
notifies account listeners on selection; Sync settings displays the current
unverified compatibility status instead of an unresolved activity. This does
not mark the app signed in or invent a sync result. Offline tests invoke the
actual `dsd` callbacks and verify routing, preserved original intents and other
apps/types/actions remaining unchanged. Passed along with the full runtime
build, Authenticator account-bytecode checks and LG regression. Profile lookup
now also reports a count of accounts whose stored metadata supports googleone;
no account names or metadata values are reported.

2.5 real test: the chooser displays the saved account and `choose-account`
returns ok. Profile lookup returns one account and googleone eligibility count
is one. The Google menu still offers Sign in. Actual `cap` bytecode inspects
GoogleOwner.e (obfuscatedGaiaId) and starts fvw.a's separate lookup when null.
The existing adapter always left that field null even when Google's captured
accountId was available, while incorrectly setting isMetadataAvailable=true.
Candidate 2.6 preserves a nonempty saved accountId in efz.d (mapped to ega.e),
and sets metadata availability only when that ID exists. It never derives or
invents an ID. Actual repository/model tests pass for a saved synthetic ID and
an absent ID. The real store's accountId presence and real UI completion still
need the installed test; diagnostics report presence only, never the ID.

The user subsequently deleted the protected installation and build app copies
because of app-list clutter. The 2.6 receipt remained and the isolated
Authenticator container still existed; a fresh account-ID trace was therefore
unavailable. User authorized a fresh installation with fewer visible apps.
Package 2.7 marks internal guests LSUIElement (runtime explicitly activates its
window normally), removes build/staging manager registration, and restores the
same protected manager and guest identities. Installed 2.7 receipt, immutable
installation check and manager signature passed. Actual Authenticator runtime
isolation self-test passed: own writes allowed, foreign and code writes denied,
private service bootstrap succeeded, exit status zero. Real sign-in and sync
remain unverified. Fresh install preserved remaining container/Keychain data;
no account vault contents were read during packaging or installation checks.

2.7 real reproduction: `accountId` is available, profiles count=1,
googleone-eligible count=1, and choose-account succeeds repeatedly. The UI
continues to offer Sign in. No token request or sync request is observed.
Expanded the synthetic harness to use the actual AppClassLoader (the old
parent-first URLClassLoader cannot model bundled GMS class identity). Added
actual ddi Task-to-hvi future conversion, fvt account/eligibility enumeration,
and fvq GoogleOwner-to-account-record conversion; all pass with synthetic
accounts and a saved synthetic ID. A parent-first trial failed on Status's
obfuscated constructor, but that is a harness artifact, not evidence of the
installed failure. Remaining app account activation/UI state is unresolved.
Do not claim the ID fix solved the observed issue, request another Google
login, or ship another speculative fix based only on the chooser result.

Candidate 2.8 adds diagnostic observation of bundled hsw-family failed-future
completion. Only Authenticator's existing compatibility scope is rewritten;
the original setter runs reflectively and its boolean/exception results are
preserved. Bounded diagnostics record the root cause category and a code
identifier, with no exception messages/arguments. Actual hvw failed-future
bytecode is verified as rewritten and retains the exact original cause. The
expanded account enumeration/model conversion test passes under the same
MACAPK_GMS_HONEST_IDENTITY=1 setting as installed guests. LG checks pass.
This is a diagnostic update, not a claim of repaired Google login.

Authenticator 7.2 requests `service_googleone`. Google's saved `services`
metadata contains bare codes such as `googleone`. The account authenticator
now removes `service_` from a requested service feature before matching that
code. Other feature names are matched exactly. Empty feature requests succeed;
missing metadata, an absent service, and account-store failures do not create
a match. The synthetic fixture now uses Google's bare-code format.

The rebuilt runtime and launcher passed. The offline Authenticator 7.2
bytecode check passed with zero, one and two synthetic accounts, empty and
multiple feature requests, missing service metadata, and a missing service.
The separate native account-service check covers account-store denial and a
locked vault. LG ThinQ's offline AppAuth, browser selection, and log-redaction
check passed against its converted 5.2.14330 code. Candidate 2.3 was packaged
with strict code-signature verification for its staged manager. Real saved
account selection, restart reuse, Google One availability, and sync still
need tests after installation. This repair does not address repeated Keychain
prompts or Touch ID.


- Complete end-to-end tests of the new App Sandbox launch and review the broker/launch trust boundary.
- Install and exercise the candidate in isolation; test Keychain denial/lock and
  signing updates end to end. Actual Keychain locking was not performed on the
  user's login Keychain; the failure path was simulated.
- Verify remembered grants and shared reuse through production IPC across app
  restarts through the isolated execution boundary. Synthetic state persistence
  alone does not prove this.
- Test real Google sign-in with a separate test account, with the user entering
  credentials privately. Record a sanitized symbolic Google refusal if it fails.
- Test Authenticator real chooser, selected account, sign-in and code sync
  separately; test LG ThinQ real sign-in and regressions.
- Only after those pass, preserve a recovery copy of the old runtime and update
  the installed application. Never copy plaintext account credentials into that
  recovery directory.

## Continued sign-in diagnosis: candidate 2.9

The live 2.8 broker trace contains 64 repeated `authenticator-task-error`
events at `ox.o`. Bytecode inspection shows `ox.o(Status)` constructs the
bundled Google API exception; this does not identify the failed service or
prove Google rejected the credentials. The trace had lost the preceding user
actions because identical background errors filled the ring.

Candidate 2.9 retains bounded code-only call sites and the pinned bundled
Status numeric code, rejects messages and file paths, and deduplicates identical
broker events. Unresolved GMS service binds now report their action identifier
for Authenticator only. No service success, account activation, tokens or sync
results are fabricated. Existing settings chooser behavior remains unchanged.

Actual bundled Status/ApiException tests verify numeric code extraction,
message/path exclusion and unchanged failed-future results. Native synthetic
tests verify 100 repeated errors retain one event and invalid identifiers are
discarded. Account-provider and LG ThinQ bytecode checks pass. Runtime and
launcher builds pass. This is improved diagnosis, not a login fix.

The original ExpressSignInActivity delegates to Authenticator's injected
account selector. Redirecting Settings to that activity without tracing its
caller and state would be speculative, so it has not been substituted.

## Account ID reverse lookup repair: candidate 2.10 (2026-11-02)

The installed 2.9 trace confirms status 17, with both a Task API failure and
a legacy pending-result API failure. It does not name their APIs. Static
inspection identifies an unsupported account-activation operation:
`bwr` branch 12 calls `ciw.a(String)` (AccountDataService.API) to map a Google
account ID back to an account name. An isolated execution of that original
method, with the correct bundled GMS manifest version 263005000, reproduces
`cmm` status 17. Earlier probe runs with missing/incorrect manifest metadata
were harness errors and are not evidence about the installed app.

Only Authenticator's pinned `ciw.a(String):ddi` is adapted. Its asynchronous
bundled Task now resolves an ID against visible protected-store accounts and
their existing Google-returned accountId metadata. Unknown/empty IDs return
INVALID_ACCOUNT (5), duplicate IDs fail explicitly, and store/permission
errors remain errors. No ID is invented and no token or sync result is created.
Actual `bwr` callback execution now resolves the known synthetic ID. Negative
and duplicate-ID tests, pre-adapter scope checks, failure-message redaction,
account enumeration/model conversion and LG ThinQ bytecode checks pass.

Diagnostics can additionally extract a fixed allowlisted API name from a
bundled Status message without returning any free-form text. This allows a
remaining API failure to be distinguished from unrelated background work.
Real saved-account activation, restart reuse, and sync are still unverified.

## Authenticator-owned activation handoff: candidate 2.11

The installed 2.10 trace names the status-17 requests as Phenotype.API and
ClearcutLogger.API. It shows successful account/profile/feature reads and
chooser selection, but no authenticator-account-id call. Therefore the reverse
lookup repair did not establish the cause of the observed login failure; those
background API errors also do not prove a sign-in service failure.

The Settings bridge previously closed after choosing/granting an account;
this did not invoke Authenticator's account activation UI. Static inspection
of its original `fze.a(ftk)` confirms it returns an explicit
ExpressSignInActivity Intent with no required extras. Candidate 2.11 calls
that original factory after successful broker selection, validates the exact
in-package target, and starts the app-owned selector. Cancellation does not
start it. No account ID or signed-in state is written by the bridge, and no
successful application result is claimed merely for granting broker access.
Factory/start failures show a visible error while preserving the saved login.

The actual factory is exercised using the production AppClassLoader alongside
the account tests. It returns the expected explicit activity. Real selector
rendering, activation, restart persistence, and code sync remain unverified.
Computer-use inspection on this run failed with ScreenCaptureKit -3811.

## Touch ID investigation

The disposable `debug/touch_id_keychain_probe.mm` checks LocalAuthentication availability and creates/deletes only a uniquely named synthetic item in the Data Protection Keychain with `kSecAccessControlUserPresence`. It never accesses the production account vault. On this Mac, biometrics are available, but item creation returned `errSecMissingEntitlement` (-34018). No synthetic item was created. There are zero valid code-signing identities available locally.

The installed vault uses the legacy login Keychain; adding an independent LocalAuthentication prompt would not replace its access-control password prompt. Do not present such a gate as biometric Keychain protection. Native biometric item storage and a verified migration require appropriate signing/entitlements first. Keep the existing vault intact; do not delete it or fall back to files when biometrics are unavailable. Touch ID is not implemented or verified in the installed build.

References: [Apple Keychain implementations](https://developer.apple.com/documentation/technotes/tn3137-on-mac-keychains), [Data Protection Keychain](https://developer.apple.com/documentation/security/ksecusedataprotectionkeychain), [User presence](https://developer.apple.com/documentation/security/secaccesscontrolcreateflags/userpresence).

## Saved-account chooser repair candidate (2.2)

Installed 2.1 diagnostics showed an authenticated Authenticator session issuing `signin` without account-list/profile requests. The password-free account reuse repair is therefore at the account entry point: Authenticator's `AccountManager.addAccount(com.google)` now requests a broker-native `choose-account` dialog. A saved account can be selected, cancelled, or the user can explicitly choose another Google sign-in. This is an Authenticator-specific compatibility behavior; other apps' explicit add-account entry points remain unchanged.

The broker independently pins this chooser to the authenticated Authenticator package, shows stored names only in its native UI, validates the selected index, and still requires the per-app/account `accounts` grant. It returns only the selected account identity, not fabricated tokens or sync results. Empty stores and explicit Add another account retain the sign-in confirmation. Local tests passed single/multiple selection, cancellation, invalid selection, consent denial and other-package rejection. Real account selection, downstream sign-in, Google sync and restart reuse remain unverified until this candidate is installed and tested.

## 2.12: GoogleAuthUtil forward account-ID lookup (2026-11-02)

The unchanged Authenticator `chp.a(email)` / `cho.c(Context,email)` failed in the real-bytecode synthetic test: `cmb` from `cmd.c` via `cho.e`. The existing 2.10 adapter implemented the reverse ID-to-email operation only. A narrowly scoped `cho.c` adapter now reads the Google-returned accountId for an existing broker-visible account, without issuing a token or inventing an ID. Missing accounts, empty names, missing IDs, and other caller packages fail explicitly. Store errors propagate.

The test now runs the original `chp.a` on a worker and the complete original `fvw.a` future pipeline. Both return the exact synthetic saved ID after the repair. Account enumeration, feature matching, GoogleOwner conversion, reverse lookup and failure preservation continue to pass. LG browser/certificate/AppAuth and settings callback regressions pass.

Current installed diagnostics still show a profile list of one and one feature-eligible account; avatar retrieval fails at `egy.h`. This is an additional reproduced Play services gap, not proof of the current selector root cause. Real selection, restart reuse, token issuance, avatar loading, Touch ID and code sync remain unverified/incomplete. No real credential or Authenticator data was changed during these tests.

## 2.13: trace selectable-account delivery (2026-11-02)

Receipt confirms 2.12 is installed. The user's real chooser still marks the saved account Deactivated. The protected trace records one readable account, service metadata and accountId, one GoogleOwner profile and one eligible account. No account-ID request is observed; the repaired ID API did not resolve the visible failure. Do not claim it did.

Extended the offline test through original `cap` branch 8 and `fvr` account-record creation; it retains the eligible synthetic account. The test also updates the original `drb` selectable model, removes accounts, and confirms original exceptions remain unchanged. This narrows the unresolved problem to live account refresh/delivery/selection, but does not identify its cause.

Added observation at original `fyw` and `fzo` calls to `drb.h(hel)`, reporting only selectable-account count or sanitized exception location. Both original callback classes pass JVM bytecode verification; other app classes are unchanged. The native diagnostic whitelist accepts the new bounded phase. Native process/permission/migration/revocation/privacy checks pass. This is a diagnostic candidate, not a sign-in fix. No account data or Keychain grants were removed or changed. Real chooser selection, restart reuse and sync remain incomplete.


## 2.14: prevent selectable accounts from being shadowed by fallback profiles (2026-11-02)

The 2.13 live trace delivered one record to the original selectable model, while the chooser displayed the saved account as deactivated. Original `dtj.a` removes normal rows whose email is also in its fallback profile list, then renders that fallback list with row state 3 (deactivated). The People fallback `egy.a` delegates to `egy.b`, and our local replacement for the latter enumerates all device profiles. Thus a selectable account can be shadowed by the same fallback profile.

Route only Authenticator's original menu-update calls through an overlap filter. The filter reads the original `ehv.d()` selectable entries and excludes exact matching email addresses from the fallback list before invoking the original renderer, preserving default-argument behavior. It never adds selectable records, changes Google service eligibility, creates credentials, marks remote requests successful, or removes unavailable-only profiles. Original failures propagate. Synthetic tests use original `ehr`, `ehs`, and `ehv` types for zero/one/multiple selectable entries, unavailable-only entries, no mutation, and failures. Actual `dti`/`dth` callers pass bytecode verification. Account lookup, feature filtering, identity lookup and LG ThinQ regressions pass.

Real post-install selection, restart reuse, sign-in and sync still require verification. No vault, Keychain grants, or Authenticator data is reset. Touch ID and repeated legacy Keychain prompts remain separate.


## 2.15: diagnose non-responsive account menu input (2026-11-02)

User confirms the email row and close button do nothing after 2.14. Sanitized broker events still show the selectable record and no additional View click callbacks. A native process sample shows AppKit in its normal event loop and the Java main thread polling, rather than a blocked sign-in request. This does not establish which input stage is failing.

Add package-scoped DOWN/UP routing events at host mouse receipt, UI-thread delivery, overlay hit/outside/not-touchable routing, overlay return and activity return. Only fixed stage labels, action numbers, control class identifiers and enabled/handled flags are retained. Never inspect or log control contents, credentials, codes or pointer coordinates. Production event serialization drops unrecognized fields; the native fixture verifies view text, tokens and coordinates cannot pass through. Native account isolation/privacy tests and original Authenticator bytecode checks pass. This version adds diagnostics only; account activation and sync remain unverified.

### 2.15 follow-up: native mouse reproduction and clean restart

A disposable standalone Authenticator run used an in-process invented account
(`fixture@example.invalid`) and a separate Android root, with external URL
opening disabled. No production account store or Authenticator data was read.
Both a surface-pixel tap and a native AppKit mouse gesture closed the original
OneGoogle menu at the measured X. A native mouse gesture on its account row
launched the original LoginRequirementActivity and displayed the app's own
“Start saving codes to this account?” confirmation. This proves those original
callbacks can run in the disposable configuration; it does not establish live
Google sign-in or sync. No synthetic token was treated as a Google success.

The installed trace's outside-menu events are insufficient to diagnose a
coordinate bug without a fresh, identified click. Do not claim that geometry is
the confirmed root cause. The disposable runtime was stopped, the old protected
guest and staged launcher were closed, and the canonical installed Protected
Test launcher was reopened. A new guest process now runs under the installed
protected path. Await a fresh X click before drawing conclusions from the
bounded, deduplicated input events. No repair package was produced by this
investigation and no Keychain grants were changed.

### Membership metadata correction and activation reproduction

Confirmed from original efz/ega bytecode: efz.d(boolean) sets isG1User, a
membership flag. It must not be populated from service_googleone capability.
The email-only profile fallback now supplies false rather than claiming
membership without subscription metadata. Added a real-model regression that
accounts with googleone service metadata still have isG1User=false. Runtime
build, original Authenticator account/model/identity tests, settings callbacks,
and LG ThinQ regressions pass. This correction has not been installed and is
not an activation or sync fix.

The disposable native-mouse reproduction selected its invented account,
displayed LoginRequirementActivity's original confirmation, pressed Continue,
and returned RESULT_OK with data to MainActivity. Reopening the profile menu
still showed “Choose an account”; activation is not established. Test-only Java
agent observation of failed futures exposed Audit.API/Phenotype/Clearcut
SERVICE_INVALID and a can failure in bpn.a for the literal pseudonymous case;
none is proven to be the activation root cause. Do not suppress these failures
or return fabricated Google responses. The diagnostic agent runs only in the
standalone invented-account process and is not packaged. That process was
stopped after tracing. User has closed the real app and is exhausted by repeated
manual tests; do not request another password entry or cosmetic-only install.

### Required consent failure isolated (2026-11-03)

The disposable original-APK run now identifies a blocking dependency rather
than merely an account-menu symptom. Test-only observation follows these steps:

1. Original account selection requests Google record `frv(1)`.
2. Original `fto.c` returns an interaction requirement; `ftc.a` writes
   `account_id=1` to LoginRequirementActivity. `bst.l()` reads back 1 before
   and during Continue. The selected ID is not lost in Activity.getIntent.
3. `bsz.a` calls `bss.b(frv(1), true, ...)` to save consent. The returned
   future fails with the original `cmm`, status 17: `Audit.API` unavailable,
   `SERVICE_INVALID`. The trace includes the app's own "Could not save consent"
   and "Could not save consent for account" messages.
4. Original `bsw.a` (ConsentGivenCallback.onFailure) calls `bst.n(bss.c)`.
   That is the previous pseudonymous account, `frv(2)`, not the Google record.
   MainActivity receives RESULT_OK with `new_account_id=2` and switches back to
   the local guest record. The subsequent `can` exception rejects pseudonymous
   account type. It is downstream of failed consent, not evidence that the
   original chooser selected the wrong identity.

The earlier "wrong account ID" hypothesis is therefore corrected: the app
deliberately falls back after consent fails. Account enumeration/selection alone
cannot establish sign-in or sync. This reproduces a blocking failure in the
disposable configuration; it does not prove it is the only remaining live issue.

Original bytecode confirms `chb.a(chd)` is Audit logAuditRecords (method 6901),
with writeMode 2 and componentId 234 constructed by `bsq`/`chc`. The public
[microG AuditService reference](https://github.com/microg/GmsCore/blob/master/play-services-core/src/main/kotlin/org/microg/gms/audit/AuditService.kt)
explicitly does not implement recording and returns SUCCESS/SUCCESS_CACHE.
Do not copy that placeholder or silently mark consent completed. A real service
implementation needs the recording/queueing contract and actual delivery;
neither is implemented or verified here. Unauthenticated discovery requests to
the candidate auditrecording endpoint returned 403 requiring caller identity.
That is a metadata request, **not** a rejection of the user's account or an
authenticated Authenticator request. No real credentials or consent records
were sent during this investigation.

The prior sanitized API-name allowlist omitted Audit.API. Added that fixed
label in Java and the native broker so this important failure is identifiable
without retaining raw status messages. Regression checks use the actual bundled
Status/cmm types and ensure status 17, the Audit.API label, exact failed-future
cause, and rejection of arbitrary private text. Native in-memory vault/privacy
checks and the LG ThinQ bytecode regression pass. Runtime build and full
Authenticator account/model compatibility check pass. Artifacts:
`test-runs/protected-accounts/{audit-check.log,native-audit-check.log,lg-audit-diagnostic.log}`.

No installer was produced, no live runtime or Keychain access controls changed,
and no saved account/data removed. Activation, restart reuse, code sync and
Touch ID remain incomplete. The next repair must implement the required consent
service honestly; returning a successful result alone is not a fix.

### Downstream token route isolated and repaired (2026-11-03)

The offline investigation now distinguishes consent from later token acquisition:

- A test-only agent in the disposable invented-account runtime substitutes the
  original Audit client with an explicit cached-result double. No such double
  is in production source or any installer. Google HTTP in the account client
  is disabled in that process. This is a dependency test, not consent delivery.
- With that double, the original consent callback returns `new_account_id=1`
  and the original account switch completes for the Google record. This confirms
  the failure-to-guest path described above; it does not verify live sign-in.
- The next sync step calls the bundled `cho.a`/GoogleAuthUtil token entry point
  through `idr.b`, previously failing the original Play services signature check.
  Its actual scope is `oauth2:https://www.googleapis.com/auth/passbox.credential`.
- Added a narrowly scoped `cho.a` adapter to the existing protected broker. The
  broker retains process/package/signature verification and account/scope grants.
  No identity, credential, or request-option override is accepted from the app.
  Unknown accounts, non-Google types, unsupported scopes/options, missing tokens,
  expired tokens and malformed expiry remain errors. The guest receives its own
  original TokenData type with the actual absolute expiry and returned grants.
- The disposable UI run reaches this new broker route with that exact scope.
  Its broker token operation deliberately throws before issuance; no real token
  or cloud-code request is performed. Log: `/private/tmp/macapk-menu-probe/run-token-adapter.log`.

The apparent missing-account-name hypothesis was ruled out. Original GoogleOwner
`ega.b` is displayName, copied to `ful.d`; the real email is `ful.g`. The original
consent request uses the optional displayName. AccountData.pb reload retains the
Google ID/email/type correctly. Added a regression through the original account
converter and protobuf serialization to protect that distinction. Do not fill
missing displayName with an invented value or treat this as a storage failure.

Validation passed: candidate runtime build, full original Authenticator bytecode
checks under `-Xverify:all` (including TokenData, error responses, adapter gating,
and account serialization), and LG ThinQ browser/AppAuth regression checks.
Artifacts: `test-runs/protected-accounts/{runtime-token-adapter.log,token-adapter-check.log,lg-token-adapter-check.log}`.

No live installation or Keychain permissions changed. The required Audit consent
recording service is still missing; its real recording protocol/delivery and
Google acceptance are unresolved. The token adapter is therefore a tested source
candidate, not a complete sign-in/sync repair. Real token issuance, code sync,
restart reuse with live consent, repeated Keychain prompts and Touch ID remain
unverified/unresolved. The disposable test process was stopped after tracing.

### Real consent delivery candidate 2.16 (2026-11-03)

Read the consent contract from the official Google APIs Android 34 reference
system-image package (23.18.18 Play services). The image was neither installed
nor run. No Google binaries, API keys, or proprietary implementation source are
included in the candidate. Reference archive SHA-1:
`e0f6c9a0691aa27bd597d0deb1bcfdc943ac8ca7`.

The mobile service accepts an AuditRecord envelope containing the original app
payload, component ID, caller metadata and timestamps. The actor Google ID is
inside the original payload (4/1/1); the request's optional account-name field
is not a trustworthy account selector. Mac.apk binds the actor to the saved
account, requires per-app consent-recording permission, and rechecks the signed
APK before the trusted worker can authorize or send a record. Caller metadata
contains only verified APK package/version. No GMS identity/version, membership,
private API key, attestation or successful Google response is invented.

Empty requests with no account/credential were sent to determine transport:
the ordinary HTTP path returned 404, while the protobuf `$rpc` path returned
403 / permission-denied: caller identity required. This proves reachability
and a consumer-identity gate; it is not an authenticated user-account test.
The candidate requests the auditrecording-pa OAuth scope using the verified
original APK identity and posts through a fixed HTTPS endpoint. Tokens remain
inside the protected worker. No live account request has yet been tested.

The pinned original `chb.a(chd):ddi` entry point is adapted only for Authenticator.
The original Task completes successfully only after Google's HTTP 200 protobuf
acknowledgement. For the observed mode-2 request we deliberately wait for actual
delivery rather than claiming SUCCESS_CACHE without a durable delivery queue.
Only the observed single-record component-234 request is supported. Bad actor,
unknown account, unsupported batch/mode, denied permission, package replacement,
network failure, malformed acknowledgement and server rejection remain failures.
A native error dialog explains failures without requesting another Google login.

Tests passed: wire envelope and account identity checks using an in-memory HTTP
transport, original bundled Audit Task failure propagation with full JVM
verification, full Authenticator account/model checks, LG ThinQ bytecode/browser
regression, and protected native service tests with an in-memory vault. Test
logs use invented accounts only. Artifacts:
`test-runs/protected-accounts/{consent-bytecode-check.log,lg-consent-check.log,native-consent-check.log}`.

Live Google authorization/delivery, subsequent account activation, passbox token
issuance, code sync and restart reuse are still pending. Keychain/Touch ID remain
separate; no Keychain ACLs or existing app data were changed for this repair.

### Queue semantics corrected in 2.17 (2026-11-03)

2.16 was installed and its installed file hashes/ownership/signatures verified.
The live trace confirms account enumeration and metadata reads succeeded and
the new audit-record operation ran, but that operation failed. Its diagnostics
only retained `google-request`, so the precise remote/local cause was not
established. The user did not see the proposed error dialog. Do not describe
this as a confirmed authenticated Google identity rejection.

2.16 also made the app's mode-2 consent request wait for delivery. Corrected
that unnecessary restriction: mode 2 now validates the original record/actor in
the trusted worker, saves it in the existing Keychain vault, verifies readback,
and returns the original SUCCESS_CACHE (-1) status. This acknowledges actual
protected storage, not Google acceptance. Mode 1 still requires delivery.
No app account state is edited to manufacture consent or sign-in.

The queue retains original consent bytes, verified APK identity/version and
recording time, deduplicates identical records, and caps its size. A real upload
worker runs separately from the request lock and retries no more often than
every 15 minutes, including after broker restarts. Requests go to the fixed
Google endpoint; no fallback endpoint or impersonated identity is accepted.
Permissions/package identity are checked before upload. Revocation/sign-out
removes pending work, late completion cannot restore it, and stale worker state
cannot overwrite newer credentials/permissions. Google failures retain the
record and a fixed diagnostic failure code; they never become delivery success.
No queue payload or credentials are written to ordinary files or logs.

Native in-memory tests cover queue persistence/restart serialization, denied
writes, deduplication, failed uploads, confirmed delivery removal, state races
and revocation. Original Authenticator bytecode under `-Xverify:all` confirms
the real bundled Audit Task returns -1 only after a fixture broker acknowledges
cached storage. The JNI fixture is test-only and absent from the installer.
Wire checks and LG ThinQ regressions pass. Logs:
`test-runs/protected-accounts/{native-queue-check.log,queue-bytecode-check.log,queue-wire-check.log,lg-queue-check.log}`.

2.17 live activation, actual Google upload, passbox token issuance, code sync
and restart reuse remain pending. Shared Keychain credentials and existing app
data are preserved; no new Google login or Cloud setup is part of this update.

### Live 2.17 sync transport failure (2026-11-03)

After the user's saved-account selection and passbox permission prompt, installed
manager `--protected-diagnostics` reports successful account lookup, audit-record
storage, original consent continuation, and token issuance. The subsequent task
fails at `ljf.newBidirectionalStreamBuilder` via `kej.t`, `kho.t`, `kkt.a` and
`kky.l`. Inspection of the actual Authenticator 7.2 translated bytecode confirms
`ljf` is its Java Cronet engine. Its ExperimentalBidirectionalStream builder
unconditionally throws UnsupportedOperationException with the literal message
"The bidirectional stream API is not supported by the Java implementation of Cronet Engine".
This is a concrete local transport failure before the sync exchange completes;
it is not evidence of an empty remote vault, disabled internet, or an invalid
saved account. Token issuance alone does not prove sync-service authorization.

The separate persisted audit-upload result is `consent-authorization`; the
queue remains accessible and retains the undelivered record. Google delivery is
not verified. Phenotype and Clearcut status 17 errors also remain in the trace.

Required follow-up: provide a real compatible HTTP/2 bidirectional transport (or
a supported original gRPC transport fallback), with cancellation, flow control,
trailers and error propagation. Do not replace the throw with a successful stub,
fabricate downloaded codes, or treat avatar/account presence as sync success.
No production code, saved credentials, Keychain permissions or Authenticator
data were changed during this diagnosis. Real code sync and restart reuse are
still unverified.

### Protected candidate 2.18: real HTTP/2 transport (2026-11-03)

The `ljf` unsupported bidirectional builder now routes through the isolated
HTTP/2 bridge described in `runtime/http2_transport/README.md`. It retains the
original Cronet callback ABI and HTTP/gRPC error statuses, including response
trailers. Scope is the existing Authenticator adapter plus the exact original
class/method/exception signature; other apps remain unchanged. There is no
account mutation or synthetic sync acknowledgement. Dependencies and compile-only
API resources build deterministically; only production dependencies ship.

Local interleaved HTTP/2, delayed headers, TLS success/certificate+hostname
rejection, trailers, cancellation, actual original bytecode verification and LG
regressions pass. The package is 2.18 and is not installed by preparation.
Actual Google sync/restart reuse remain unverified. Audit consent authorization
and Touch ID remain separate outstanding issues. No credentials were read while
building/testing this candidate.

### Live 2.18 initialization failure and candidate 2.19

User installed 2.18; receipt and installed jar hashes match the tested candidate.
App shows selected account but no codes. Fresh protected diagnostics show
AuthenticatorHttp2.open failure before any HTTP/2 ready/header stages. The
account token is issued; this is not evidence of an empty remote code list.

A fixture reproducing Boot's actual Dalvik property proves the isolated network
library incorrectly enters Android-only logging/platform initialization and
throws NoClassDefFoundError(android.util.Log). The 2.18 host fixtures missed the
VM-property environment. Candidate 2.19 forces only the pinned isolated stack's
platform probe to the actual OpenJDK host; all APK properties/libraries remain
unchanged. Full local duplex/TLS/trailers/cancellation tests now pass under the
Android-facing VM/vendor/OS properties using the actual packaged dependency jar.
See runtime/http2_transport/README.md. Real Google sync is still pending.

### 2.20: diagnose remaining pre-response sync failure

Live 2.19 selected the account but yielded stream ready then failed before headers, without codes. The previous generic Cronet failure discarded its underlying cause. 2.20 retains that cause inside the host bridge and records only bounded stack identifiers and fixed numeric failure categories, distinguishing callback failures from network/TLS failures. Local HTTP/2, TLS rejection, duplex ordering, cancellation and callback-failure fixtures passed under Boot Android properties; the original Authenticator Cronet ABI check also passed. An anonymous Google HTTPS check with the installed JRE returned HTTP 405, outside the guest sandbox. Real sync remains unverified and the remaining live failure has not yet been identified.

### 2.21: correct confirmed queued-write failure

The live 2.20 trace reports callback failure 1006, rooted in DuplexSession.write via kef.d and kec.onStreamReady. Original kec bytecode drains a collection of queued buffers synchronously; the host bridge incorrectly rejected a second pending write. Cronet queues writes until flush (official BidirectionalStream API). 2.21 queues direct buffers, drains each flushed batch on the serial writer lane, and preserves buffer identity, FIFO callbacks and final EOF. The new Authenticator-pattern regression fails against packaged 2.20 and passes against 2.21. Existing HTTP2/TLS/cancellation/ABI checks pass. This resolves the identified local blocker; real server acceptance and code download still require a live test. Separately, the original egy.h profile error constructs a Google Play Services availability failure; profile metadata remains an unresolved compatibility issue.

### 2.22: isolate host TLS from the APK provider

The fresh live 2.21 trace no longer reports queued-write failure. It reaches TLS but fails in cmd.c through fag.a/fak.createSocket, reached from OkHttp RealConnection.connectTls. Original fak is the APK SSLSocketFactory, and its provider initialization requires unavailable Play Services. 2.22 explicitly uses the bundled JDK SunJSSE provider for the private host transport SSLContext and PKIX trust manager. It preserves global provider order and normal trust/hostname validation. A conflicting-provider fixture reproduces the failure on 2.21, then passes on 2.22 while rejecting an untrusted certificate. Anonymous Google HTTPS with the conflict present succeeds with HTTP 405. The complete local HTTP2/queue/TLS/cancellation suite and original ABI check pass. Real code download remains unverified.

### 2.23: preserve HTTP/2 status in original Cronet metadata

Live 2.22 receives HTTP 200, then the original client cancels and completes its unary future with an error. The adapter omitted :status from UrlResponseInfo header lists because OkHttp keeps it outside Headers. Original khg.i requires khg.n (:status) and returns Missing HTTP status code when absent. 2.23 prepends the actual response status to the adapter header block. A new original-bytecode test fails against 2.22, then verifies both HTTP 200 and 403 are preserved and actual khg.i accepts HTTP 200/application-grpc metadata on 2.23. Sync and profile retrieval remain unverified.

### Live 2.23 code-sync success (2026-11-03)

Installed receipt version 2.23 and android-framework.jar, macapk-loader.jar, macapk-http2.jar hashes matched the tested candidate. The owner ran a fresh isolated Authenticator and confirmed “Codes appeared.” Protected diagnostics independently recorded HTTP 200, gRPC trailers status 0 and transport success. No authenticator codes or response payloads were inspected. Confirmed resolved blockers: multi-buffer queued writes, Android TLS provider selection in the private host stack, and missing :status in original Cronet metadata. Profile/avatar retrieval remains unresolved (egy.h Play Services availability failure). Queued audit consent still reports consent-authorization; no successful audit delivery is claimed. Continue using the canonical installed protected manager; retain account data and all recovery archives.

### 2.24 trackpad boundary correction and remaining profile work

The AppKit scroll bridge previously ignored precise deltas carried by NSEventPhaseBegan or NSEventPhaseEnded. The updated handler includes each boundary delta once while retaining the existing slop and tap-cancellation rules. debug/trackpad_scroll_boundary_check.py extracts and executes the actual handler with a mock AppKit view: begin/end deltas, reversal, a tiny non-click gesture and release pass. The same fixture fails on the old handler. Candidate runtime and launcher built; owner installed 2.24 and reported scrolling improved but remains jittery. A fresh protected trace recorded HTTP 200, gRPC status 0 and transport success. Native __TEXT matched the built runtime. Owner reports the Add a code button only changes appearance and does not open its menu; available input diagnostics do not identify the individual button. A process sample during the follow-up did not establish a decisive jank bottleneck.

Profile photo is still unresolved: the original egy.d request requires a Play Services People API client, and the protected fallback only has email, account ID and names, not an avatar. Google OpenID userinfo requires a valid OAuth client and an appropriately granted profile token. No user profile token, photo URL, fake image, credentials or codes were inspected or fabricated. Do not claim that the avatar or remaining jitter is fixed.

### 2.25 UI candidate: generic precise scrolling, shadow transform and bounded diagnostics

Authenticator only: precise AppKit scroll deltas and momentum now reach the activity/overlay as ACTION_SCROLL, scaled by backing pixels and ViewConfiguration scroll factors. A one-pending-delivery mailbox sums fractional movement under load. No synthetic touch or Android fling is generated; other apps retain legacy handling. Tests cover exact fractional distance/sign conversion, momentum, no touches, app gating and 10000-event bounded coalescing.

A separate pixel regression fails on the previous elevation shadow compositor: it ignored parent scroll and the child's transform while drawing the child correctly. The corrected shadow uses the child's local drawing coordinates and transform. Exact pixels match the reference compositor. Synthetic rounded FAB background/icon/shadow remains stable across 120 alternating full-layout/draw frames. These tests establish a compositor defect, not proof that the live idle blinking root cause has been fully removed.

Manager-only Scrolling diagnostics menu launches one of baseline/no-shadow/draw-only, Authenticator-only. Metrics are bounded to sixty seconds, five-second numeric batches (render counts, max render duration, layout/jank counts, gesture phases, momentum count and max queue delay). No UI text, coordinates, pixels, account identifiers, tokens or codes are recorded. A/B shadow/layout suppression also expires after sixty seconds and is not a shipping workaround. Runtime, launcher/self-containment, legacy gesture boundary fixture and original Cronet ABI regression pass. Version 2.25 package prepared; live scrolling/blinking/sync verification pending. Profile work deferred per owner priority.

### Live UI repair confirmed on 2.28 (2026-11-03)

The owner confirmed 2.25 precise scrolling is smooth, but deliberate pull-to-refresh was lost and the dark region still blinked. 2.26 introduced per-contact pull-vs-generic policy; 2.27 fixed hit testing so transparent/noninteractive decorations do not hide the underlying top-of-list target, while buttons still block refresh behind them. Static APK inspection confirms main_fragment contains RecyclerView inside SwipeRefreshLayout and an ExpandableFloatingActionButton; no real code list contents were inspected. Pure routing/policy/target tests pass.

Earlier menu-selected A/B runs produced no diagnostic session marker, so their apparent results were not treated as reliable. The protected startup handshake now explicitly carries validated diagnostic modes, and the signed manager exposes --protected-ui-test APK MODE with a service acknowledgement. A directly launched 2.27 no-shadow experiment recorded session=2 and the owner confirmed blinking stopped. This established elevation-shadow rendering as the affected subsystem.

The shadow compositor additionally ignored the provider's outline rect and alpha: it drew a full-view shadow at fixed opacity even for inset or transparent outlines. A new pixel test fails on the old renderer, and passes after using the full Outline geometry/opacity, initializing its alpha to 1 before the provider (AOSP View.rebuildOutline contract). Parent scrolling and child transforms remain applied. Empty/transparent outlines cast no shadow; ordinary shadows remain enabled. Synthetic button visuals are stable over 120 layout/draw frames. No all-animation disable, global shadow disable or perpetual full redraw is used as a repair.

Installed 2.28 receipt and three jar hashes match the tested candidate. Direct baseline launch acknowledged by the service; final protected diagnostics show session=1 (normal shadows), HTTP 200, gRPC trailers 0, and success. The owner tested scrolling, deliberate top pull and a full-minute idle observation and reported: “Smooth; refresh works; no blinking.” Recent steady render batches had maxima 6–7ms, with one 46ms idle outlier; no claim of perfect frame pacing is made. Recent active-input maximum delivery delay was 2ms. Counts saturate at 256 and therefore must not be presented as exact FPS. Diagnostic metrics expire after sixty seconds and contain no text, coordinates, pixels, credentials or codes. Saved account and data were preserved.

Relevant regressions: debug/PreciseScrollQueueCheck.java (10000-event coalescing), PreciseScrollRoutingCheck.java (fractional scale/sign, momentum, no touch, app gating), PreciseScrollPolicyCheck.java (deliberate refresh and no momentum-triggered refresh), PreciseScrollTargetCheck.java (decoration/scrim/button target rules), ElevationShadowTransformCheck.java, ElevationShadowOutlineCheck.java, SyntheticFabStabilityCheck.java, and the legacy debug/trackpad_scroll_boundary_check.py. Runtime and launcher/self-containment builds pass. Sanitized live results: test-runs/protected-accounts/http2/ui228-live-diagnostics.json.

### 2.31 normal-launch integration candidate

Normal Launch previously opened the legacy generated app, which staged a different runtime/data path from the verified protected guest. Authenticator's Launch action now calls the authenticated protected broker, and its updated standalone app stub enters the same canonical manager command (--protected-launch) from Finder/Dock before any legacy staging or data migration. Other packages retain existing launch behavior. The broker still verifies the selected APK, installed digest/signer and administrator-owned executable, then supplies the same private session bootstrap and existing container. No account state is copied to the legacy bundle.

Normal requests reuse a verified live instance of the same package/signer/APK digest and executable, excluding stale/recycled PIDs, self-test probes and all shadow/layout diagnostic sessions. The memory-vault broker tests cover those exclusions and existing permission/security behavior. The actual Swift stub path functions pass fixture selection checks and resolve the installed Authenticator APK. The per-app executable updater validates the installed app/package and trusted source, retains the previous standalone executable for rollback, then replaces only Contents/MacOS/Authenticator atomically. It does not replace the app bundle or inspect its data. Build, installation and end-to-end normal launch verification are recorded separately; this entry is not a live-success claim.

Live 2.31 receipt, manager/broker/stub and three jar hashes were verified. The original app's launcher executable was updated with rollback retained. The owner confirmed double-click Launch opens Authenticator, but reported no Dock icon. Full acceptance was not claimed. Version 2.32 gives the Authenticator protected bundle a regular foreground identity and its existing app icon assets; its trusted bootstrap supplies the display label and bundled icon to Cocoa. A Dock reopening without a private FD delegates through LaunchServices to the canonical manager and exits before any guest code loads. The manager then performs the ordinary verified session launch. APK verification, sandbox, container identity and Keychain grants are unchanged. Package metadata/icon assets and self-containment checks pass; live Dock and full behavior verification are pending.

Current usage remains the canonical protected manager → Run isolated test. Normal Launch integration and profile photo retrieval remain deferred. The audit consent queue still reports consent-authorization; this is not represented as successful audit delivery and did not prevent the verified sync.

### 2.29 profile-photo candidate (live Google result pending)

Authenticator 7.2's original egy.d(String,int) avatar method requires a Play Services People client (including transaction 505 and a nullable Bitmap future). Its email/ID-only fallback cannot supply remote images. The Authenticator-only adapter now retains the original hvi future ABI and asynchronously requests a photo from the protected broker. Other packages retain their original method. The broker requires a separate native permission for profile name/photo, verifies the APK and uses its authenticated package/signer identity; guest-provided URLs, scopes and identity are ignored.

The trusted worker requests the standard openid/userinfo.profile scope and fetches Google's UserInfo endpoint. Its sub must exactly match the saved Google account ID. Only genuine allowlisted names and an optional picture are accepted. Photo downloads require Google HTTPS image hosts, reject redirects, and do not receive the UserInfo bearer token. Bounded image bytes, rather than tokens or arbitrary URLs, reach the app. The process-memory photo cache expires after one hour and is cleared on revocation/sign-out. Missing photos remain null, authorization/network failures remain failures, and no paid-membership status is fabricated.

Live 2.29 installation and three jar hashes were verified. The owner still saw an initial. Bounded diagnostics recorded profile-response-size, not authorization failure; that version used the same label for empty/oversized UserInfo and photo responses, so it does not establish the exact failing stage. The 2.30 candidate separates these fixed error categories and permits a bounded 4 MiB source photo, checks image dimensions before decode (maximum 16 megapixels), subsamples and resizes to a maximum 192-pixel PNG in the trusted worker. Only that thumbnail reaches the app. A synthetic high-entropy 1024-pixel PNG exceeds the old transfer limit and now produces the expected bounded thumbnail; empty and malformed images are rejected. Actual photo success remains unverified.

Live 2.30 installed receipt and all three jar hashes matched the tested build. Direct baseline launch acknowledged. Protected diagnostics recorded successful profile-photo operations and authenticator-avatar count 1, plus real sync HTTP 200, gRPC trailers 0 and success. The owner independently confirmed “Correct photo appears,” then “All working” for existing codes, smooth scrolling, deliberate refresh and no blinking. No real photo pixels, account token or codes were inspected. The thumbnail update resolved the live failure. Sanitized evidence: test-runs/protected-accounts/profile-checks/live-230-profile-diagnostics.json. The photo cache is per app identity/account, in memory, with a one-hour TTL; expiry is checked on the next avatar request, not by a live push subscription. Adding another saved account follows the same verified identity and separate permission path but has not been independently exercised in this live verification. Continue using the installed protected manager's Run isolated test workflow; normal Launch integration remains separate.

GoogleProfileValidationCheck passes account-ID mismatch/type rejection, optional photo behavior, HTTPS destination checks and field allowlisting. ProfilePhotoBridgeCheck runs Authenticator's original repository under bytecode verification and passes synthetic Bitmap delivery, listener completion, refusal, missing-photo fallback and other-app gating. The memory-vault native broker suite passes separate approval, authenticated identity, guest-parameter exclusion, cached photo reuse, changed-APK denial (including cache), other-app denial, and existing account/consent/revocation/diagnostic checks. Runtime and launcher/self-containment builds pass. These synthetic results do not establish that Google accepts the requested scope or that the live photo appears; installation and owner comparison are pending. Existing confirmed scrolling/sync corrections are retained.
