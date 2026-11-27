#!/bin/bash
# Focused regression checks. First build runtime/scripts/build.sh.
set -euo pipefail
cd "$(dirname "$0")/.."
sony_apk="${1:?Pass the unchanged Sound Connect base.apk}"
sony_jdk="${JAVA_HOME:-/opt/homebrew/opt/openjdk@21}"
sony_classes="$(mktemp -d /tmp/macapk-sound-checks.XXXXXX)"
trap 'rm -rf "$sony_classes"' EXIT
mkdir -p "$sony_classes/fixture/androidx/lifecycle"
cat > "$sony_classes/fixture/androidx/lifecycle/LifecycleOwner.java" <<'JAVA'
package androidx.lifecycle;
public interface LifecycleOwner {}
JAVA
sony_cp="runtime/build/lib/android-framework.jar:runtime/build/lib/macapk-loader.jar"
"$sony_jdk/bin/javac" -cp "$sony_cp" -d "$sony_classes" \
  "$sony_classes/fixture/androidx/lifecycle/LifecycleOwner.java" \
  debug/BluetoothApiCheck.java debug/SonyAppearanceCheck.java debug/FragmentTagIsolationCheck.java \
  debug/BitmapTintCheck.java debug/RotateDrawableCompatibilityCheck.java debug/CardChromeCompatibilityCheck.java \
  debug/WindowCompatibilityCheck.java debug/ViewPropertyAnimatorCheck.java debug/SonyLayoutSpacingCheck.java debug/BluetoothEnableRequestCheck.java debug/SonyDialogBackgroundCheck.java debug/RelativeScrollRangeCheck.java debug/ImageBitmapLayoutCheck.java
for sony_check in BluetoothApiCheck SonyAppearanceCheck FragmentTagIsolationCheck BitmapTintCheck \
                  RotateDrawableCompatibilityCheck CardChromeCompatibilityCheck WindowCompatibilityCheck ViewPropertyAnimatorCheck SonyLayoutSpacingCheck SonyDialogBackgroundCheck RelativeScrollRangeCheck ImageBitmapLayoutCheck; do
  # WindowCompatibilityCheck's optional arguments are Xiaomi fixtures.
  if [[ "$sony_check" == SonyAppearanceCheck || "$sony_check" == FragmentTagIsolationCheck || "$sony_check" == SonyLayoutSpacingCheck || "$sony_check" == SonyDialogBackgroundCheck ]]; then
    MACAPK_LOG_LEVEL=99 "$sony_jdk/bin/java" -Xverify:all -Djava.awt.headless=true -cp "$sony_classes:$sony_cp" "$sony_check" "$sony_apk"
  else
    MACAPK_LOG_LEVEL=99 "$sony_jdk/bin/java" -Xverify:all -Djava.awt.headless=true -cp "$sony_classes:$sony_cp" "$sony_check"
  fi
done
MACAPK_REAL_LOOPER=0 MACAPK_LOG_LEVEL=99 "$sony_jdk/bin/java" -Xverify:all -Djava.awt.headless=true -cp "$sony_classes:$sony_cp" BluetoothEnableRequestCheck
python3 debug/looper_affinity_check.py
python3 debug/unity_vsync_classification_check.py
clang++ -std=c++17 -fobjc-arc \
  -I "$sony_jdk/include" -I "$sony_jdk/include/darwin" \
  debug/BluetoothTransportCheck.mm \
  -L "$sony_jdk/libexec/openjdk.jdk/Contents/Home/lib/server" -ljvm \
  -Wl,-rpath,"$sony_jdk/libexec/openjdk.jdk/Contents/Home/lib/server" \
  -framework Foundation -framework IOBluetooth -framework CoreBluetooth \
  -o "$sony_classes/transport-check"
"$sony_classes/transport-check" "$sony_cp"
