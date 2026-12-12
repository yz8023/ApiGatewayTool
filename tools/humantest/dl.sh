#!/bin/bash
# 下载 UI 自测需要的全部 jar（Robolectric 4.11.1 全套 + JUnit + android-all）
set -u
cd "$(cd "$(dirname "$0")" && pwd)"
mkdir -p deps && cd deps
M=https://repo1.maven.org/maven2
G=https://dl.google.com/dl/android/maven2
get() { # $1=url $2=filename
  [ -s "$2" ] || curl -sSL -o "$2" "$1" || echo "FAIL $2"
}
for u in \
 org/robolectric/robolectric/4.11.1/robolectric-4.11.1.jar \
 org/robolectric/shadows-framework/4.11.1/shadows-framework-4.11.1.jar \
 org/robolectric/utils/4.11.1/utils-4.11.1.jar \
 org/robolectric/utils-reflector/4.11.1/utils-reflector-4.11.1.jar \
 org/robolectric/annotations/4.11.1/annotations-4.11.1.jar \
 org/robolectric/resources/4.11.1/resources-4.11.1.jar \
 org/robolectric/pluginapi/4.11.1/pluginapi-4.11.1.jar \
 org/robolectric/sandbox/4.11.1/sandbox-4.11.1.jar \
 org/robolectric/shadowapi/4.11.1/shadowapi-4.11.1.jar \
 org/robolectric/junit/4.11.1/junit-4.11.1.jar \
 org/robolectric/nativeruntime/4.11.1/nativeruntime-4.11.1.jar \
 org/robolectric/nativeruntime-dist-compat/1.0.2/nativeruntime-dist-compat-1.0.2.jar \
 junit/junit/4.13.2/junit-4.13.2.jar \
 org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar \
 org/ow2/asm/asm/9.5/asm-9.5.jar \
 org/ow2/asm/asm-commons/9.5/asm-commons-9.5.jar \
 org/ow2/asm/asm-util/9.5/asm-util-9.5.jar \
 org/ow2/asm/asm-tree/9.5/asm-tree-9.5.jar \
 org/ow2/asm/asm-analysis/9.5/asm-analysis-9.5.jar \
 com/google/guava/guava/31.1-jre/guava-31.1-jre.jar \
 com/google/code/gson/gson/2.10.1/gson-2.10.1.jar \
 org/bouncycastle/bcprov-jdk18on/1.77/bcprov-jdk18on-1.77.jar \
 com/ibm/icu/icu4j/72.1/icu4j-72.1.jar \
 javax/inject/javax.inject/1/javax.inject-1.jar \
 javax/annotation/javax.annotation-api/1.3.2/javax.annotation-api-1.3.2.jar \
 org/json/json/20231013/json-20231013.jar \
 org/conscrypt/conscrypt-openjdk-uber/2.5.2/conscrypt-openjdk-uber-2.5.2.jar ; do
  get "$M/$u" "$(basename "$u")"
done

# android-all（instrumented 版，Robolectric 4.11 默认就用它）
get "$M/org/robolectric/android-all-instrumented/14-robolectric-10818077-i4/android-all-instrumented-14-robolectric-10818077-i4.jar" \
    android-all-instrumented-14-robolectric-10818077-i4.jar

# androidx.test monitor / core（Robolectric 的 ActivityScenario 需要，只在 Google Maven）
for a in "monitor 1.6.1" "core 1.5.0"; do
  set -- $a
  if [ ! -s "$1-$2.jar" ]; then
    curl -sSL -o "/tmp/$1.aar" "$G/androidx/test/$1/$2/$1-$2.aar" &&
      (cd /tmp && unzip -o -q "$1.aar" classes.jar && mv classes.jar "$OLDPWD/$1-$2.jar") || echo "FAIL $1"
  fi
done
echo "deps: $(ls | wc -l) files, $(du -sh . | cut -f1)"
