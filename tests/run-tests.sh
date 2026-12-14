#!/usr/bin/env bash
# 快速逻辑测试（不需要模拟器，~1s）
set -e
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [ -z "$SDK" ] || [ ! -d "$SDK/platforms" ]; then
  for cand in /tmp/sdk/sdkroot "$HOME/Android/Sdk" /opt/android-sdk /usr/lib/android-sdk; do
    if [ -d "$cand/platforms" ]; then SDK="$cand"; break; fi
  done
fi
PLATFORM="$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)/android.jar"
PROJ=$(cd "$(dirname "$0")/.." && pwd)
TMP=$(mktemp -d)
JSON_JAR="$TMP/json.jar"
if [ ! -f "$JSON_JAR" ]; then
  curl -sSL -o "$JSON_JAR" https://repo1.maven.org/maven2/org/json/json/20231013/json-20231013.jar
fi
# 测试用的 App 桩（只是静态 store）
cat > "$TMP/App.java" <<'JAVA'
package com.gw.app;
public class App {
    public static final Model.Store store = new Model.Store();
    public static String uid(String prefix) {
        return prefix + "_" + (System.nanoTime() & 0xFFFFFF);
    }
}
JAVA
cp "$PROJ/tests/CoreTests.java" "$TMP/"
javac --release 8 -nowarn -encoding UTF-8 \
  -classpath "$PLATFORM:$JSON_JAR:$PROJ/libs/okhttp-3.14.9.jar:$PROJ/libs/okio-1.17.2.jar" -d "$TMP/out" \
  "$TMP/App.java" "$TMP/CoreTests.java" \
  "$PROJ/src/com/gw/app/Model.java" "$PROJ/src/com/gw/app/SmartParser.java" \
  "$PROJ/src/com/gw/app/Exporter.java" "$PROJ/src/com/gw/app/SiteSync.java" \
  "$PROJ/src/com/gw/app/BuildConfig.java" "$PROJ/src/com/gw/app/Net.java" \
  "$PROJ/src/com/gw/app/Scripts.java" "$PROJ/src/com/gw/app/Fmt.java" \
  "$PROJ/src/com/gw/app/FmtExt.java" "$PROJ/src/com/gw/app/ui/Palette.java" "$PROJ/src/com/gw/app/ui/GovLogic.java" "$PROJ/src/com/gw/app/ui/PingText.java" "$PROJ/src/com/gw/app/ui/SourceText.java" "$PROJ/src/com/gw/app/ui/MetricsHelper.java" "$PROJ/src/com/gw/app/HelpText.java"

java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "$TMP/out:$JSON_JAR:$PROJ/libs/okhttp-3.14.9.jar:$PROJ/libs/okio-1.17.2.jar" com.gw.app.CoreTests > "$TMP/res.txt" 2>&1; cat "$TMP/res.txt"
