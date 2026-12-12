#!/bin/bash
set -e
cd "$(cd "$(dirname "$0")" && pwd)"
AJ=${ANDROID_JAR:-$ANDROID_HOME}/platforms/android-34/android.jar
DEPS="deps/*:$(cd "$(dirname "$0")/../.." && pwd)/libs/okhttp-3.14.9.jar:$(cd "$(dirname "$0")/../.." && pwd)/libs/okio-1.17.2.jar"
rm -rf out && mkdir -p out
javac --release 8 -nowarn -encoding UTF-8 -classpath "$AJ:${DEPS}" -d out \
  $(cd "$(dirname "$0")/../.." && pwd)/build/gen/com/gw/app/R.java \
  $(find $(cd "$(dirname "$0")/../.." && pwd)/src -name '*.java') \
  test/com/gw/app/UiTest.java test/com/gw/app/LayoutTest.java test/com/gw/app/DeviceTest.java test/com/gw/app/ShotTest.java 2>&1 | grep -E "error" && exit 1
echo "== 编译完成，开始跑 Robolectric =="
java -Xmx900m -Dstdout.encoding=UTF-8 -Dfile.encoding=UTF-8 -Djava.io.tmpdir=$(cd "$(dirname "$0")" && pwd)/tmp \
  -Drobolectric.offline=true -Drobolectric.dependency.dir=$(cd "$(dirname "$0")" && pwd)/deps \
  -Drobolectric.resourcesMode=binary \
  -Drobolectric.packageName=com.gw.app \
  -Dandroid_resource_apk=$(cd "$(dirname "$0")/../.." && pwd)/build/base.apk \
  -Dandroid_merged_manifest=$(cd "$(dirname "$0")/../.." && pwd)/build/base.apk \
  -Dandroid_merged_resources=$(cd "$(dirname "$0")/../.." && pwd)/res \
  -Dandroid_merged_assets=$(cd "$(dirname "$0")/../.." && pwd)/res \
  -Dandroid_custom_package=com.gw.app \
  -cp "cfg:out:${DEPS}" org.junit.runner.JUnitCore com.gw.app.UiTest com.gw.app.LayoutTest com.gw.app.DeviceTest com.gw.app.ShotTest
