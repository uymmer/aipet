#!/usr/bin/env bash
# 手工打包（不用 Gradle）：aapt2 + javac + d8 + zipalign + apksigner
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="$HOME/workspace/tools/jdk17"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="$HOME/workspace/tools/android-sdk"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
export _JAVA_OPTIONS="-Xmx512m"

rm -rf build
mkdir -p build/gen build/classes build/dex

echo "== aapt2 compile/link =="
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/base.apk \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  -A assets \
  --java build/gen \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  build/res.zip

echo "== javac =="
find src build/gen -name "*.java" > build/sources.txt
javac -encoding UTF-8 -classpath "$ANDROID_JAR" -source 8 -target 8 \
  -d build/classes @build/sources.txt

echo "== d8 =="
"$BT/d8" --min-api 26 --lib "$ANDROID_JAR" --output build/dex \
  $(find build/classes -name "*.class")

echo "== 组装 APK =="
cp build/base.apk build/unsigned.apk
python3 - <<'EOF'
import zipfile
with zipfile.ZipFile('build/unsigned.apk', 'a', zipfile.ZIP_DEFLATED) as z:
    z.write('build/dex/classes.dex', 'classes.dex')
EOF
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk

echo "== 签名 =="
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -alias arachne \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass android -keypass android \
    -dname "CN=Arachne Pet, O=Gubhost, C=CN"
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out aipet.apk build/aligned.apk

echo "== 验证 =="
"$BT/apksigner" verify --verbose aipet.apk | head -8
"$BT/aapt" dump badging aipet.apk | grep -E "^(package|sdkVersion|targetSdkVersion|uses-permission|application-label:)"
ls -lh aipet.apk
