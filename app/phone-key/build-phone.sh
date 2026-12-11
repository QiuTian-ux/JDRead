#!/usr/bin/env bash
# ============================================================================
# JDRead 手机遥控 App 构建脚本（hand-build，无 Gradle）
# 工具链：D:\JDRead\tools\phone-sdk（android-34 + build-tools 34）+ JDK8
# 产物：dist\JDReadPhoneKey.apk（装到手机上）
# ============================================================================
set -eu
SDK="D:/JDRead/tools/phone-sdk"
BT="$SDK/bt34/android-14"
JDK="D:/JDRead/tools/jdk8/jdk/bin"
PRJ="D:/JDRead/phone-key"
AJ="$SDK/platforms/android-30/android.jar"

export PATH="$JDK:$PATH"
export JAVA_HOME='D:\JDRead\tools\jdk8\jdk'
cd "$PRJ"
rm -rf classes dexout obj dist
mkdir -p classes dexout dist

echo "[1/6] aapt 打包 manifest"
"$BT/aapt.exe" package -f -M AndroidManifest.xml -I "$AJ" -F dist/unsigned.apk

echo "[2/6] javac"
"$JDK/javac.exe" -encoding UTF-8 -source 8 -target 8 -nowarn -bootclasspath "$AJ" -d classes \
  src/com/jdread/phonekey/MainActivity.java

echo "[3/6] d8 → classes.dex（d8 需要 JDK11+，用 jdk17）"
JAVA_HOME='D:\JDRead\tools\jdk17\jdk' "$BT/d8.bat" --release --min-api 29 --lib "$AJ" --output dexout \
  classes/com/jdread/phonekey/*.class

echo "[4/6] 装入 dex"
( cd dexout && "$BT/aapt.exe" add ../dist/unsigned.apk classes.dex >/dev/null )

echo "[5/6] zipalign"
"$BT/zipalign.exe" -f 4 dist/unsigned.apk dist/aligned.apk

if [ ! -f "$PRJ/phonekey.ks" ]; then
  echo "[6/6] 生成签名密钥"
  "$JDK/keytool.exe" -genkeypair -keystore "$PRJ/phonekey.ks" -alias pk \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass 123456 -keypass 123456 -dname "CN=JDReadPhone" >/dev/null 2>&1
fi
echo "[6/6] apksigner 签名（同样用 jdk17）"
JAVA_HOME='D:\JDRead\tools\jdk17\jdk' "$BT/apksigner.bat" sign --ks "$PRJ/phonekey.ks" \
  --ks-pass pass:123456 --key-pass pass:123456 --out dist/JDReadPhoneKey.apk dist/aligned.apk
JAVA_HOME='D:\JDRead\tools\jdk17\jdk' "$BT/apksigner.bat" verify --print-certs dist/JDReadPhoneKey.apk | head -3

echo "BUILD_OK $PRJ/dist/JDReadPhoneKey.apk"
