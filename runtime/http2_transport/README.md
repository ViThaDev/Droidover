# Authenticator HTTP/2 transport (protected candidate 2.23)

This candidate replaces only Authenticator 7.2's Java Cronet engine's unsupported
bidirectional-stream builder, gated by the existing Authenticator account-provider
adapter and the original class name, method descriptor and exception marker.
Other apps retain their original transport. Live Google code sync was verified on protected version 2.23: the owner confirmed codes appeared, and protected diagnostics recorded HTTP 200, gRPC status 0 and transport success.

`DuplexSession` sends actual interleaved HTTP/2 requests using OkHttp 4.12.0 and
Okio 3.6.0. TLS/hostname validation remains enabled. There is no disk cache,
redirect following, automatic replay, account-store access, or payload logging.
Delayed headers, bounded transfer buffers, cancellation, request/response EOF,
serialized callbacks, and response trailers are supported. The HTTP stack and
its pinned Kotlin dependencies load in a separate platform-parent classloader,
so they do not replace any APK's bundled Kotlin/OkHttp classes.

`AuthenticatorStream` is defined by the guest loader from administrator-installed
adapter resources. Compile-only Cronet ABI declarations and test servers are not
packaged. `AuthenticatorHttp2` loads the dependency jar beside the trusted runtime
jars. Existing protected-code installation ownership protects that jar too.

Only fixed HTTP/2 stages and numeric HTTP/gRPC status values enter the bounded
protected-service diagnostics. URLs, headers, body bytes, server messages,
tokens and verification codes are never diagnostic fields.

Verification (synthetic accounts/data only):
- Actual local HTTP/2 request/response interleaving, immediate and deferred starts.
- HTTP 403 and nonempty grpc-status=7 trailers preserved for the original caller.
- Successful TLS/HTTP2 negotiation with a fixture CA; untrusted certificate and
  wrong-hostname rejection; in-flight/idempotent cancellation; cleartext rejection.
- Original translated Authenticator ljf bytecode under -Xverify:all, adapter type
  compatibility, original callback delivery and unchanged behavior for other apps.
- Original account compatibility/consent tests and LG browser/AppAuth regression.
- Reproducible isolated dependency jar; candidate hashes match verified runtime;
  no mock server, JUnit, Hamcrest or compile-only Cronet classes in the runtime jar.

Test sources: debug/{DuplexTransportCheck,CronetBridgeCheck}.java and
`debug/cronet_fixture/StreamCallback.java`. Results are under
`test-runs/protected-accounts/http2/`.

Install/real test still required: original saved-account selection, real sync,
and restart reuse. No new Google login or Cloud project is required by this
transport update. Google's separate audit upload previously reported
`consent-authorization`; this update does not invent consent delivery success.
Touch ID/Keychain prompts remain separate issues.

## Installed-environment correction in 2.19

The live 2.18 trace failed in AuthenticatorHttp2.open before HTTP/2 stages.
Reproduction with Boot's actual `java.vm.name=Dalvik` property demonstrated
NoClassDefFoundError for android.util.Log inside OkHttp's AndroidLog startup.
The earlier host fixture did not set Boot's Android properties and missed this.

The deterministic builder now changes only the pinned private dependency copy's
Platform.Companion.isAndroid() method to false. This stack executes on OpenJDK;
it must use JDK TLS/ALPN even when APK-facing system properties say Android.
Neither global VM properties nor the APK's own libraries/probes are modified.
The input jar checksum and exact method signature are verified during build.

`debug/Http2AndroidEnvironmentCheck.java` reproduces initialization in an isolated
platform-parent loader. `debug/Http2AndroidFixtureRunner.java` runs all transport
and TLS tests under Boot's Android VM/vendor/OS properties, using the actual
packaged jar; all pass and global Android properties remain unchanged. Results:
`test-runs/protected-accounts/http2/android-properties-check.log`.

Host initialization failures now report only sanitized exception type/stack
identifiers through the protected diagnostics; no exception messages or payloads.
Real download of the user's existing codes remains unverified.

Version 2.20 preserves the underlying transport or callback failure internally and reports only bounded stack identifiers and fixed numeric failure categories. No exception messages, request URLs, headers or bodies are recorded. The live 2.19 test reached stream readiness but failed before response headers; its cause remains unidentified. Anonymous Google HTTPS using the installed JRE succeeded (HTTP 405), which does not establish connectivity from the isolated guest or acceptance by the sync service.

Version 2.21 corrects a confirmed live callback failure: Authenticator drains multiple gRPC write buffers during onStreamReady, whereas 2.20 rejected a second outstanding write. Writes now queue until flush, preserving original direct-buffer ownership, FIFO completion callbacks and explicit end-of-stream. A regression fixture fails on packaged 2.20 and passes on 2.21, including two nonempty buffers and an empty final buffer before the first flush. Full TLS/HTTP2 fixtures and original Cronet ABI checks pass. Live Google sync remains unverified.

Version 2.22 addresses the next live blocker: 2.21 reached TLS but selected the APK-registered SSLContext provider (fak/fag), which failed a Play Services check in cmd.c. Host transport explicitly selects the bundled JDK SunJSSE TLS context and PKIX trust manager, retaining the configured default trust store, certificate validation and default hostname verification. No global security providers are removed/reordered. A conflicting-provider regression fails on 2.21 and passes on 2.22, including rejection of an untrusted certificate and unchanged provider order. Anonymous Google HTTPS succeeds with that conflict present (HTTP 405); this still does not prove account sync.

Version 2.23 preserves the actual HTTP response code as the :status entry in the original Cronet header list. OkHttp stores the status separately; the APK gRPC header validator khg.i requires :status in metadata, otherwise reports Missing HTTP status code and cancels. The live 2.22 request received HTTP 200 and was canceled. An original-bytecode regression fails on 2.22, then passes on 2.23: HTTP 200 and 403 are preserved without substituting success; HTTP 200 plus application/grpc passes the APK validator. Real code download still needs verification.

Live verification on 2026-11-03: installed version 2.23 receipt and three runtime jar hashes matched the tested build. After a fresh isolated launch, the owner confirmed codes appeared. Protected diagnostics showed ready → headers/200 → trailers/0 → success. No codes, account payloads or tokens were read for verification. Profile/avatar retrieval still fails its original Play Services availability check (egy.h); the consent audit queue also still reports consent-authorization and is not represented as delivered. These remaining failures did not prevent the verified code download.
