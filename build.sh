#!/usr/bin/env bash
# Lightweight APK build without Gradle (works with ~1 GB RAM).
# Requires: JDK 17+, Android SDK (platforms;android-36, build-tools;36.0.0), kotlinc 2.1+,
#           okhttp-4.12.0.jar, okio-jvm-3.6.0.jar in $LIBS. No Xposed/LSPosed dependency.
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_HOME:=$HOME/tools/sdk}"
: "${KOTLIN_HOME:=$HOME/tools/kotlinc}"
: "${LIBS:=$HOME/tools/libs}"
BT="$ANDROID_HOME/build-tools/36.0.0"
AJAR="$ANDROID_HOME/platforms/android-36/android.jar"
VERSION_CODE=${VERSION_CODE:-11}
VERSION_NAME=${VERSION_NAME:-3.0.1}
OUT=build/manual
APP=app/src/main
rm -rf "$OUT"; mkdir -p "$OUT"/{res,gen,classes,dex}

echo "[1/6] aapt2 compile"
"$BT/aapt2" compile --dir "$APP/res" -o "$OUT/res.zip"
echo "[2/6] aapt2 link"
# Gradle injects the namespace; do the same for the manual build.
sed 's|<manifest |<manifest package="app.zeta" |' "$APP/AndroidManifest.xml" > "$OUT/AndroidManifest.xml"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$AJAR" --manifest "$OUT/AndroidManifest.xml" \
  --min-sdk-version 24 --target-sdk-version 36 --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  $( [ -d "$APP/assets" ] && echo -A "$APP/assets" ) --java "$OUT/gen" --auto-add-overlay "$OUT/res.zip"

echo "[3/6] kotlinc"
CP="$AJAR:$LIBS/okhttp-4.12.0.jar:$LIBS/okio-jvm-3.6.0.jar"
export JAVA_OPTS="${JAVA_OPTS:--Xmx420m -XX:+UseSerialGC -XX:TieredStopAtLevel=1}"
"$KOTLIN_HOME/bin/kotlinc" -no-reflect -jvm-target 11 -nowarn \
  -cp "$CP" -d "$OUT/classes" $(find "$APP/java" -name '*.kt') $(find "$OUT/gen" -name '*.java')
"$JAVA_HOME/bin/javac" -nowarn -source 11 -target 11 -cp "$AJAR" -d "$OUT/classes" $(find "$OUT/gen" -name '*.java')

echo "[4/6] d8"
"$BT/d8" --release --min-api 24 --lib "$AJAR" --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class') "$KOTLIN_HOME/lib/kotlin-stdlib.jar" "$LIBS/okhttp-4.12.0.jar" "$LIBS/okio-jvm-3.6.0.jar"

echo "[5/6] package + zipalign"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -X "../unsigned.apk" classes*.dex)
"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

echo "[6/6] sign"
KS=${KEYSTORE:-keystore/release.jks}
if [ ! -f "$KS" ]; then
  mkdir -p "$(dirname "$KS")"
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KS" -storepass "${KS_PASS:-zeta-release}" -keypass "${KS_PASS:-zeta-release}" \
    -alias zeta -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Zeta, O=Zeta"
fi
mkdir -p dist
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:${KS_PASS:-zeta-release}" --ks-key-alias zeta \
  --out "dist/Zeta.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --print-certs "dist/Zeta.apk" | head -3
echo "OK -> dist/Zeta.apk"
