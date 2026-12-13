#!/usr/bin/env bash
set -e
ROOT=$(cd "$(dirname "$0")" && pwd)
AJ=/usr/lib/android-sdk/platforms/android-23/android.jar
D8=/root/workspace/ef52ctl/d8.jar
B=$ROOT/build
rm -rf "$B/obj" "$B/classes.jar" "$B/classes.dex" "$B/app.apk" "$B/app.aligned.apk"
mkdir -p "$B/obj"
javac -source 8 -target 8 -nowarn -bootclasspath "$AJ" -d "$B/obj" $(find "$ROOT/app/src" -name "*.java")
(cd "$B/obj" && jar cf ../classes.jar .)
java -cp "$D8" com.android.tools.r8.D8 --min-api 23 --lib "$AJ" --output "$B" "$B/classes.jar"
(cd "$ROOT/app" && aapt package -f -M AndroidManifest.xml -S res -I "$AJ" -F "$B/app.unsigned.apk")
cp "$B/app.unsigned.apk" "$B/app.apk"
(cd "$B" && aapt add app.apk classes.dex >/dev/null)
zipalign -f -p 4 "$B/app.apk" "$B/app.aligned.apk"
[ -f "$B/debug.keystore" ] || keytool -genkeypair -keystore "$B/debug.keystore" -storepass android -keypass android \
  -alias androiddebugkey -dname "CN=EF52 Cursor, O=DSH, C=CN" -keyalg RSA -keysize 2048 -validity 10000
apksigner sign --ks "$B/debug.keystore" --ks-pass pass:android --key-pass pass:android \
  --v1-signing-enabled true --v2-signing-enabled true --out "$ROOT/EF52-Cursor-v1.0.apk" "$B/app.aligned.apk"
apksigner verify "$ROOT/EF52-Cursor-v1.0.apk" && ls -l "$ROOT/EF52-Cursor-v1.0.apk"
