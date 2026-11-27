# Contributing to Droidover

Thanks for helping! All contributions to this fork are accepted under the project's **[GNU AGPL v3.0](LICENSE)** license (with no CLA required).

## Report how an app runs

Open an issue on GitHub with:

- Your Droidover version and macOS version
- The app name, version, and source
- What happened
- Relevant logs from `~/Library/Logs/macapk/` (review logs before posting publicly so you don't accidentally include personal paths, tokens, or account details)

## Send code

1. Read [BUILDING.md](BUILDING.md) and get a local build running.
2. Make your change on a branch and open a pull request explaining what it fixes and which apps you tested it on.

### Guidelines

- **Behave like Android.** Framework classes under `runtime/java/android/...` should match AOSP's public API and observable behaviour.
- **Keep fixes general.** Avoid hardcoding app-specific hacks when a proper framework, loader, ABI shim, or macOS bridge fix helps every app.
- **No emulation or virtualization.** Native code runs as arm64 (ARM32 is recompiled to arm64), Java runs on HotSpot, and the bridge lives at the Bionic libc / Android framework boundary.
- **Keep licenses clean.** Contributions must be compatible with GNU AGPL v3.0 and include proper attribution for any third-party components.
- **Never commit personal data or proprietary APKs.** Do not include Play Store / GMS `.apk` files, local app profiles, keys, or personal paths in commits or releases.

### Out of scope

Pull requests that bypass license checks/copy protection, forge attestation tokens, bypass account/payment security, or redistribute copyrighted APK binaries will be closed.

## Security issues

See [SECURITY.md](SECURITY.md). Please do not disclose security vulnerabilities in public issues.
