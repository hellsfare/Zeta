#!/usr/bin/env bash
# Robolectric UI smoke test: launches MainActivity, opens every tab and the custom-activity screens,
# and clicks every clickable view (dialogs are dismissed). Fails on any exception.
# Needs: ./build.sh run first (uses build/manual/{classes,base.apk,AndroidManifest.xml}),
#        JDK 17, kotlinc, Robolectric 4.14.1 + junit 4.13.2 + androidx.test monitor/core jars in $ROBO_CP,
#        android-all-instrumented jars in $ROBO_DEPS (e.g. 15-robolectric-12650502-i7, 11-…, 7.0.0_r1-…).
# usage: run.sh <sdk 24|30|35> <light|dark> [targets]
set -euo pipefail
cd "$(dirname "$0")"; ROOT=$(cd ../..; pwd); M=$ROOT/build/manual
: "${KOTLIN_HOME:=$HOME/tools/kotlinc}"; : "${LIBS:=$HOME/tools/libs}"
mkdir -p out/com/android/tools tmp
printf 'android_merged_manifest=%s\nandroid_resource_apk=%s\nandroid_custom_package=app.zeta\n' "$M/AndroidManifest.xml" "$M/base.apk" > out/com/android/tools/test_config.properties
echo "sdk=${1:-35}" > out/robolectric.properties
CP="$ROBO_CP:$M/classes:$KOTLIN_HOME/lib/kotlin-stdlib.jar:$LIBS/okhttp-4.12.0.jar:$LIBS/okio-jvm-3.6.0.jar:$PWD/out"
[ -f out/SmokeTest.class ] || "$KOTLIN_HOME/bin/kotlinc" -nowarn -jvm-target 11 -cp "$CP:$ANDROID_HOME/platforms/android-36/android.jar" -d out SmokeTest.kt
java -Djava.io.tmpdir=$PWD/tmp -Xmx520m -Drobolectric.offline=true -Drobolectric.dependency.dir="$ROBO_DEPS" \
  -Dtheme=${2:-light} -Dtargets=${3:-HOME,DEVICE,ACTIVITY,APPS,SETTINGS,ABOUT,CUSTOM_LIST,CUSTOM_NEW,CUSTOM_EDIT} \
  -cp "$CP" org.junit.runner.JUnitCore SmokeTest
