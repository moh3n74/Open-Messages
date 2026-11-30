#!/bin/bash
# Build without Gradle: aapt2 + javac + d8 + apksigner. Uses only the Android framework (no AndroidX).
set -e
cd "$(dirname "$0")"
T=/workspace/work/android
export JAVA_HOME=$T/jdk; export PATH=$JAVA_HOME/bin:$PATH
BT=$T/sdk/build-tools/34.0.0
AJAR=$T/sdk/platforms/android-34/android.jar
VERSION_CODE=4
VERSION_NAME=2.1
OUT=build; rm -rf $OUT; mkdir -p $OUT/res $OUT/gen $OUT/classes $OUT/dex
sed 's#<manifest #<manifest package="com.opensms.messages" #' app/src/main/AndroidManifest.xml > $OUT/AndroidManifest.xml
$BT/aapt2 compile --dir app/src/main/res -o $OUT/res/res.zip
$BT/aapt2 link -I $AJAR --manifest $OUT/AndroidManifest.xml -o $OUT/unsigned.apk \
  --java $OUT/gen --min-sdk-version 23 --target-sdk-version 34 \
  --version-code $VERSION_CODE --version-name $VERSION_NAME $OUT/res/res.zip
set +e
javac -encoding UTF-8 -source 17 -target 17 -nowarn -Xlint:none -classpath $AJAR -d $OUT/classes \
  $(find app/src/main/java $OUT/gen -name '*.java') > $OUT/javac.log 2>&1
JRC=$?
set -e
grep -v '^Note:' $OUT/javac.log || true
if [ $JRC -ne 0 ]; then echo "javac failed"; exit 1; fi
java -cp $BT/lib/d8.jar com.android.tools.r8.D8 --min-api 23 --lib $AJAR --output $OUT/dex $(find $OUT/classes -name '*.class')
cp $OUT/unsigned.apk $OUT/app.apk
(cd $OUT/dex && zip -q ../app.apk classes*.dex)
$BT/zipalign -f 4 $OUT/app.apk $OUT/aligned.apk
[ -f release.jks ] || { echo "release.jks missing: refusing to create a new key (would not install over v1)"; exit 1; }
java -jar $BT/lib/apksigner.jar sign --ks ${KS_FILE:-release.jks} --ks-pass env:KS_PASS --key-pass env:KS_PASS --out $OUT/OpenMessages.apk $OUT/aligned.apk
java -jar $BT/lib/apksigner.jar verify $OUT/OpenMessages.apk && ls -la $OUT/OpenMessages.apk
