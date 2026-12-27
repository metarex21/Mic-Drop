#!/bin/sh
# Usage: ANDROID_JAR=/path/to/android.jar KEYSTORE=/path/to/key.jks KEYPASS=... ./build.sh
# Needs a JDK, aapt, zipalign, apksigner and dalvik-exchange (Ubuntu packages).
set -e
: "${ANDROID_JAR:?}" "${KEYSTORE:?}" "${KEYPASS:?}"
rm -rf build && mkdir -p build/classes
javac -encoding UTF-8 --release 8 -nowarn -classpath "$ANDROID_JAR" -d build/classes src/app/micdrop/*.java
dalvik-exchange --dex --min-sdk-version=26 --output=build/classes.dex build/classes
aapt package -f -0 arsc -M AndroidManifest.xml -S res -I "$ANDROID_JAR" -F build/unaligned.apk
(cd build && aapt add unaligned.apk classes.dex >/dev/null)
zipalign -f 4 build/unaligned.apk build/aligned.apk
apksigner sign --ks "$KEYSTORE" --ks-pass "pass:$KEYPASS" --out build/MicDrop.apk build/aligned.apk
apksigner verify build/MicDrop.apk
echo "Built build/MicDrop.apk"
