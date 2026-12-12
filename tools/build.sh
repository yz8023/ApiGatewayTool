#!/usr/bin/env bash
# 一键打包 APK（纯命令行，无 Gradle，秒级编译）
set -e
# 自动定位 Android SDK：优先环境变量，其次常见路径
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [ -z "$SDK" ] || [ ! -d "$SDK/platforms" ]; then
  for cand in /tmp/sdk/sdkroot "$HOME/Android/Sdk" /opt/android-sdk /usr/lib/android-sdk; do
    if [ -d "$cand/platforms" ]; then SDK="$cand"; break; fi
  done
fi
if [ -z "$SDK" ] || [ ! -d "$SDK/platforms" ]; then
  echo "找不到 Android SDK，请设置 ANDROID_HOME 后重试"; exit 1
fi
BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
PLATFORM="$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)/android.jar"
PROJ=$(cd "$(dirname "$0")/.." && pwd)
OUT=$PROJ/build
AAPT2=$BT/aapt2
D8=$BT/d8
APKSIGNER=$BT/apksigner
ZIPALIGN=$BT/zipalign

rm -rf "$OUT"; mkdir -p "$OUT/res" "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "==> 1/6 编译资源"
"$AAPT2" compile --dir "$PROJ/res" -o "$OUT/res/compiled.zip" >/dev/null

echo "==> 2/6 链接资源"
"$AAPT2" link -o "$OUT/base.apk" -I "$PLATFORM" \
  --manifest "$PROJ/AndroidManifest.xml" \
  --java "$OUT/gen" \
  --min-sdk-version 24 --target-sdk-version 34 \
  --auto-add-overlay \
  -A "$PROJ/assets" \
  "$OUT/res/compiled.zip"

echo "==> 3/6 生成 R.java & 编译 Java"
SRCS=$(find "$PROJ/src" "$OUT/gen" -name '*.java')
mkdir -p "$OUT/gen-classes"
javac --release 8 -nowarn -encoding UTF-8 \
  -classpath "$PLATFORM:$(ls $PROJ/libs/*.jar | tr '\n' ':')" \
  -d "$OUT/gen-classes" $SRCS

echo "==> 4/6 D8 dex"
find "$OUT/gen-classes" -name '*.class' > "$OUT/classlist.txt"
# 注意：依赖 jar 必须作为「程序输入」传给 d8（不能只给 --classpath，否则不会被打进 dex，
# 运行时就会 NoClassDefFoundError: okhttp3/MediaType）
"$D8" --release --min-api 24 --lib "$PLATFORM" \
  --output "$OUT/dex" $(cat "$OUT/classlist.txt") $(ls $PROJ/libs/*.jar | tr '\n' ' ') >/dev/null

if ! unzip -l "$OUT/base.apk" | grep -q "assets/stats_probe.js"; then
  echo "!! 内置统计脚本 assets/stats_probe.js 未打进 apk，构建失败"; exit 1
fi

echo "    校验依赖是否已打包进 dex"
if ! strings "$OUT/dex/classes.dex" | grep -qx "Lokhttp3/OkHttpClient;"; then
  echo "!! okhttp3 未进入 dex，构建失败"; exit 1
fi
if ! strings "$OUT/dex/classes.dex" | grep -qx "Lokio/Buffer;"; then
  echo "!! okio 未进入 dex，构建失败"; exit 1
fi

echo "==> 5/6 打包"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes*.dex)

echo "==> 6/6 签名 & 对齐"
"$ZIPALIGN" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
KS="$PROJ/tools/debug.keystore"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -v -keystore "$KS" -storepass android -keypass android \
    -alias gw -keyalg RSA -keysize 2048 -validity 10950 \
    -dname "CN=ApiGatewayTool, OU=GW, O=GW, L=Singapore, S=SG, C=SG" 2>/dev/null
fi
"$APKSIGNER" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --ks-key-alias gw --out "$OUT/GatewayKeyManager.apk" "$OUT/aligned.apk"
"$APKSIGNER" verify "$OUT/GatewayKeyManager.apk" | head -3
ls -lh "$OUT/GatewayKeyManager.apk"
