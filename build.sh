#!/usr/bin/env bash
# EF-52 控制台 + 投屏接收端 构建脚本（aapt + javac + d8 + zipalign + apksigner，无 gradle）
set -e
ROOT=$(cd "$(dirname "$0")" && pwd)
AJ=${AJ:-/usr/lib/android-sdk/platforms/android-23/android.jar}
D8=${D8:-}
if [ -z "$D8" ]; then
  for c in "$ROOT/d8.jar" /root/tools/android-14/lib/d8.jar /usr/lib/android-sdk/build-tools/29.0.3/lib/d8.jar; do
    if [ -f "$c" ]; then D8=$c; break; fi
  done
fi
if [ -z "$D8" ]; then echo "找不到 d8.jar，用 D8=/path/to/d8.jar 指定"; exit 1; fi
echo "d8 = $D8"
SZ=$ROOT/sz-12.1.0.jar
SZP=$ROOT/shizuku-provider.jar
SZA=$ROOT/shizuku-aidl.jar
B=$ROOT/build
KS=$B/debug.keystore

[ -f "$KS" ] || { mkdir -p "$B"; keytool -genkeypair -keystore "$KS" -storepass android -keypass android \
  -alias androiddebugkey -dname "CN=EF52 Control, O=DSH, C=CN" -keyalg RSA -keysize 2048 -validity 10000; }

pack() { # $1=模块根 $2=输出apk $3=额外classpath
  local M=$1 OUT=$2 EXTRA=$3
  local NM=$(basename "$M")
  local O=$B/obj-$NM
  rm -rf "$O" "$O.jar" "$B/$NM.apk" "$B/$NM.aligned.apk" "$B/$NM.uns.apk"
  mkdir -p "$O"
  # 用 --release 8 而不是 -bootclasspath：android.jar(API23) 缺 java.lang.invoke，
  # javac 编 lambda 会报 MethodHandles not found；--release 8 用 JDK 符号，android 类走 classpath。
  javac --release 8 -nowarn -classpath "$AJ${EXTRA:+:${EXTRA// /:}}" -d "$O" $(find "$M/src" -name "*.java")
  (cd "$O" && jar cf "$O.jar" .)
  if [ -n "$EXTRA" ]; then
    java -cp "$D8" com.android.tools.r8.D8 --min-api 23 --lib "$AJ" --output "$B" "$O.jar" $EXTRA
  else
    java -cp "$D8" com.android.tools.r8.D8 --min-api 23 --lib "$AJ" --output "$B" "$O.jar"
  fi
  (cd "$M" && aapt package -f -M AndroidManifest.xml -S res -I "$AJ" -F "$B/$NM.uns.apk")
  cp "$B/$NM.uns.apk" "$B/$NM.apk"
  (cd "$B" && aapt add "$NM.apk" classes.dex >/dev/null)
  (cd "$B" && zipalign -f -p 4 "$NM.apk" "$NM.aligned.apk")
  apksigner sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
    --v1-signing-enabled true --v2-signing-enabled true --out "$OUT" "$B/$NM.aligned.apk"
  apksigner verify "$OUT"
  ls -l "$OUT"
}

# 1) 手机端控制台（含 Shizuku provider，需把三个 jar 一起打进 dex）
pack "$ROOT/app" "$ROOT/EF52-Control-v1.2.apk" "$SZ $SZP $SZA"
# 2) 投影仪端投屏接收器
pack "$ROOT/rx" "$ROOT/EF52-Receiver-v1.0.apk" ""
echo "OK"
