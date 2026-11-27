#!/usr/bin/env bash
# Local installer DMG. Includes the normal app and account service in one PKG.
set -euo pipefail
repo="$(cd "$(dirname "$0")/.." && pwd)"
version="$(tr -d '[:space:]' < "$repo/VERSION")"
package="$repo/build/Mac.apk-Installer.pkg"
test -f "$package"
stage="$(mktemp -d "${TMPDIR:-/private/tmp}/macapk-installer-dmg.XXXXXX")"
trap 'rm -rf "$stage"' EXIT
ditto "$package" "$stage/Install Mac.apk.pkg"
cat > "$stage/Read Me.txt" <<EOF
Mac.apk $version — local Apple Silicon build for macOS 26

INSTALL
1. Open Install Mac.apk.pkg and complete macOS Installer.
2. Open Mac.apk in Applications. Use Launch or double-click an installed app.
3. Install your APKs again through Mac.apk's APK picker or by opening them with
   Mac.apk. Reinstall Authenticator too so its app icon uses the updated launcher.

The separate Protected Test launcher is retired after the new installation
validates. Saved Google accounts, app permissions and app containers are kept.
You do not need Run isolated test for normal Authenticator use.

IN THIS BUILD
Authenticator: real account photo, working code sync, smooth trackpad scrolling,
deliberate pull-to-refresh, corrected button shadow and normal Dock support.
The included protected Authenticator runtime matches the verified 7.2 APK.
Other APK versions need matching support; app compatibility varies.

REINSTALL CHECK
For each app, check installation, launch, its main functions, Dock behavior and
reopening after quitting. Authenticator should retain its saved account, show
your existing codes and photo, scroll smoothly and avoid the blinking square.
This build has not been verified against every application; this DMG lets you
run those checks on the updated program.

This is a locally signed build, not a notarized public release.
EOF
mkdir -p "$repo/build/dist"
output="$repo/build/dist/Mac.apk-$version.dmg"
hdiutil create -volname "Mac.apk $version" -srcfolder "$stage" -ov -format UDZO "$output"
hdiutil verify "$output"
shasum -a 256 "$output" > "$output.sha256"
echo "Prepared: $output"
