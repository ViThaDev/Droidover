#!/usr/bin/env bash
# Compiles the standalone Java compatibility agents against the built runtime JARs.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
RUNTIME_LIB="${MACAPK_RUNTIME_LIB:-$REPO_DIR/runtime/build/lib}"
OUT_DIR="$SCRIPT_DIR/out"

if [ ! -f "$RUNTIME_LIB/android-framework.jar" ] || [ ! -f "$RUNTIME_LIB/macapk-loader.jar" ]; then
    echo "ERROR: Missing runtime JARs in $RUNTIME_LIB" >&2
    echo "Run runtime/scripts/build.sh first (or set MACAPK_RUNTIME_LIB)." >&2
    exit 1
fi

JDK_HOME="${MACAPK_JDK_HOME:-}"
if [ -z "$JDK_HOME" ] && [ -x /opt/homebrew/opt/openjdk@21/bin/javac ]; then
    JDK_HOME="/opt/homebrew/opt/openjdk@21"
fi
JAVAC="${JDK_HOME:+$JDK_HOME/bin/}javac"
JAR="${JDK_HOME:+$JDK_HOME/bin/}jar"

RT_CP="$RUNTIME_LIB/android-framework.jar:$RUNTIME_LIB/macapk-loader.jar"
ASM_FLAGS=(
    --add-exports java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED
    --add-exports java.base/jdk.internal.org.objectweb.asm.tree=ALL-UNNAMED
)
if [ -d "$RUNTIME_LIB/jdk_unsupported_patch" ]; then
    ASM_FLAGS+=(--patch-module "jdk.unsupported=$RUNTIME_LIB/jdk_unsupported_patch")
fi

rm -rf "$OUT_DIR"
mkdir -p "$OUT_DIR"

echo "[1/5] Compiling play-device-compat..."
mkdir -p "$OUT_DIR/play-device-compat"
"$JAVAC" -cp "$RT_CP" -d "$OUT_DIR/play-device-compat" \
    "$SCRIPT_DIR/play-device-compat/src/org/macapk/playfix/PlayDeviceCompatAgent.java" \
    "$SCRIPT_DIR/play-device-compat/SelfCheck.java"
"$JAVAC" "${ASM_FLAGS[@]}" -d "$OUT_DIR/play-device-compat" \
    "$SCRIPT_DIR/play-device-compat/BuildReplacements.java"

echo "[2/5] Compiling lg-startup-cache..."
mkdir -p "$OUT_DIR/lg-startup-cache"
"$JAVAC" -cp "$RT_CP" -d "$OUT_DIR/lg-startup-cache" \
    "$SCRIPT_DIR/lg-startup-cache/src/macapk/lg/LgStartupCompatibility.java" \
    "$SCRIPT_DIR/lg-startup-cache/LgSelfCheck.java"
"$JAVAC" "${ASM_FLAGS[@]}" -d "$OUT_DIR/lg-startup-cache" \
    "$SCRIPT_DIR/lg-startup-cache/BuildLgStartup.java"

echo "[3/5] Compiling authenticator-http2..."
mkdir -p "$OUT_DIR/authenticator-http2/classes" \
         "$OUT_DIR/authenticator-http2/cronet-stubs" \
         "$OUT_DIR/authenticator-http2/adapter-classes"
"$JAVAC" -d "$OUT_DIR/authenticator-http2/cronet-stubs" \
    "$SCRIPT_DIR"/authenticator-http2/cronet-stubs/org/chromium/net/*.java
"$JAVAC" -cp "$RT_CP" -d "$OUT_DIR/authenticator-http2/classes" \
    "$SCRIPT_DIR/authenticator-http2/src/com/macapk/loader/AuthenticatorHttp2.java" \
    "$SCRIPT_DIR/authenticator-http2/src/macapk/auth/AuthenticatorCompatibility.java"
"$JAVAC" -cp "$RT_CP:$OUT_DIR/authenticator-http2/classes:$OUT_DIR/authenticator-http2/cronet-stubs" \
    -d "$OUT_DIR/authenticator-http2/adapter-classes" \
    "$SCRIPT_DIR/authenticator-http2/adapter/AuthenticatorStream.java" \
    "$SCRIPT_DIR/authenticator-http2/AuthSelfCheck.java"
"$JAVAC" "${ASM_FLAGS[@]}" -d "$OUT_DIR/authenticator-http2/classes" \
    "$SCRIPT_DIR/authenticator-http2/BuildAuthCompat.java"

echo "[4/5] Compiling tata-touchid..."
mkdir -p "$OUT_DIR/tata-touchid"
"$JAVAC" -cp "$RT_CP" -d "$OUT_DIR/tata-touchid" \
    "$SCRIPT_DIR/tata-touchid/src/macapk/tata/TataTouchIdCompatibility.java" \
    "$SCRIPT_DIR/tata-touchid/TataSelfCheck.java"
"$JAVAC" "${ASM_FLAGS[@]}" -d "$OUT_DIR/tata-touchid" \
    "$SCRIPT_DIR/tata-touchid/BuildTataTouchId.java"

echo "[5/5] Checking xiaomi-startup source..."
mkdir -p "$OUT_DIR/xiaomi-startup"
"$JAVAC" -cp "$RT_CP" -d "$OUT_DIR/xiaomi-startup" \
    "$SCRIPT_DIR/xiaomi-startup/src/XiaomiHomeStartupCompatibility.java"

echo "PASS: All compatibility agents compiled cleanly into $OUT_DIR"
