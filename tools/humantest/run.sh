#!/bin/bash
set -e
cd "$(cd "$(dirname "$0")" && pwd)"
HERE=$(pwd)
ROOT=$(cd "$HERE/../.." && pwd)
AJ=${ANDROID_JAR:-/tmp/sdk/sdkroot/platforms/android-34/android.jar}
DEPS="deps/*:$ROOT/libs/okhttp-3.14.9.jar:$ROOT/libs/okio-1.17.2.jar"
rm -rf out && mkdir -p out
javac --release 8 -nowarn -encoding UTF-8 -classpath "$AJ:${DEPS}" -d out \
  $ROOT/build/gen/com/gw/app/R.java \
  $(find $ROOT/src -name '*.java') \
  $HERE/test/com/gw/app/UiTest.java $HERE/test/com/gw/app/LayoutTest.java $HERE/test/com/gw/app/DeviceTest.java $HERE/test/com/gw/app/ShotTest.java 2>&1 | grep -E "error" && exit 1
echo "== 编译完成，开始跑 Robolectric =="
java -Xmx900m -Dstdout.encoding=UTF-8 -Dfile.encoding=UTF-8 -Djava.io.tmpdir=$HERE/tmp \
  -Drobolectric.offline=true -Drobolectric.dependency.dir=$HERE/deps \
  -Drobolectric.resourcesMode=binary \
  -Drobolectric.packageName=com.gw.app \
  -cp "cfg:out:${DEPS}" org.junit.runner.JUnitCore com.gw.app.UiTest com.gw.app.LayoutTest com.gw.app.DeviceTest com.gw.app.ShotTest
