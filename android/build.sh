#!/usr/bin/env bash
# إغاثة APK builder — manual pipeline (no Gradle), simplified Raseel pattern.
# Needs: JDK 17 (javac/keytool/jar on PATH or JAVA_HOME) + Android SDK
# ($ANDROID_SDK_ROOT / $ANDROID_HOME / ~/android-sdk) with build-tools+platforms.
#
# Signing: uses $KEYSTORE/$KEYSTORE_PASS if given; otherwise generates a
# throwaway keystore under build/ (git-ignored). NOTE: a fresh keystore per
# CI build means the new APK's signature differs, so installing it OVER the
# old one will fail — the user must uninstall first. For stable in-app
# updates, store one keystore base64 as a GitHub secret and pass it in.
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/android-sdk}}"
BT="$(ls -d "$SDK"/build-tools/*/ | sort -V | tail -1)"
BT="${BT%/}"
BTVER="$(basename "$BT" | cut -d. -f1)"
AJAR="$SDK/platforms/android-$BTVER/android.jar"
[ -f "$AJAR" ] || AJAR="$(ls "$SDK"/platforms/android-*/android.jar | sort -V | tail -1)"
if [ -n "${JAVA_HOME:-}" ]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
WORK="$PWD/build/work"
OUT="$PWD/Eghatha.apk"
KS="${KEYSTORE:-$PWD/build/eghatha.keystore}"
KS_PASS="${KEYSTORE_PASS:-eghatha123}"
echo "build-tools: $BT"
echo "android.jar: $AJAR"
mkdir -p "$PWD/build"
if [ ! -f "$KS" ]; then
  echo "generating throwaway keystore: $KS"
  keytool -genkeypair -keystore "$KS" -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -alias eghatha -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Eghatha, O=Eslam Ahmed, C=EG" >/dev/null 2>&1
fi
rm -rf "$WORK"
mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/assets"
"$BT/aapt2" compile --dir app/src/main/res -o "$WORK/compiled.zip"
"$BT/aapt2" link -o "$WORK/unsigned.apk" -I "$AJAR" \
  --manifest app/src/main/AndroidManifest.xml -A "$WORK/assets" \
  --min-sdk-version 24 --target-sdk-version 35 "$WORK/compiled.zip"
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$AJAR" \
  -d "$WORK/classes" $(find app/src/main/java -name '*.java')
jar --create --file "$WORK/classes.jar" -C "$WORK/classes" .
"$BT/d8" --min-api 24 --output "$WORK/dex" "$WORK/classes.jar"
(cd "$WORK/dex" && "$BT/aapt" add ../unsigned.apk classes.dex >/dev/null)
"$BT/zipalign" -f 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --out "$OUT" "$WORK/aligned.apk"
"$BT/apksigner" verify "$OUT"
"$BT/aapt" dump badging "$OUT" | head -5
ls -la "$OUT"
echo "DONE: $OUT"
