# Droidover Compatibility Agents

These standalone `-javaagent` modules extend the base runtime for real-world Android apps without modifying proprietary APKs:

| Agent | Source Directory | What It Adds |
|---|---|---|
| `play-device-compat` | `agents/play-device-compat/` | Exposes GLES 3.2, `android.hardware.fingerprint`, hardware feature flags, and live `installed_apps.json` split-APK fallback for Google Play Store |
| `lg-startup-cache` | `agents/lg-startup-cache/` | Memoizes and AES-256-GCM caches `SecurityCheckerUtil.decryptString` across launches to cut LG ThinQ cold-start time (~25.6s → ~4.7s) |
| `authenticator-http2` | `agents/authenticator-http2/` | Bridges `lma.newBidirectionalStreamBuilder` to HTTP/2 duplex streaming (`AuthenticatorHttp2` / `AuthenticatorStream`) for Google Authenticator cloud sync |
| `tata-touchid` | `agents/tata-touchid/` | Fixes `AndroidKeyStoreAuthPolicy` biometric key compatibility, `FingerprintManager` queries, and `LAContext` cancel error recovery for macOS Touch ID |
| `xiaomi-startup` | `agents/xiaomi-startup/` | Ensures clean startup state compatibility for Xiaomi Home |

## Building from Source

After building the runtime (`runtime/scripts/build.sh` so `runtime/build/lib/*.jar` exist):

```bash
bash agents/build_agents.sh
```

Compiled `.class` files and `.jar` / `.replacement` payloads are written to `agents/out/` (gitignored).
