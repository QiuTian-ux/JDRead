@echo off
rem ku-kinguser 构建（复用 ElderHome 那套 JDK8 + build-tools 19.1，不需要 zxing）
setlocal
set "PROJ=%~dp0"
set "TOOLS=D:\jdread\tools"
set "JDK=%TOOLS%\jdk8\jdk"
set "BT=%TOOLS%\sdk\build-tools\19.1.0"
set "AJAR=%TOOLS%\sdk\platforms\android-19\android.jar"
set "OUT=%PROJ%out"
set "PATH=%JDK%\bin;%PATH%"
if not exist "%OUT%" mkdir "%OUT%"
if not exist "%PROJ%gen" mkdir "%PROJ%gen"
if not exist "%PROJ%obj" mkdir "%PROJ%obj"

echo [1/6] aapt gen R.java
"%BT%\aapt.exe" package -f -m -J "%PROJ%gen" -M "%PROJ%AndroidManifest.xml" -I "%AJAR%"
if errorlevel 1 goto :err

echo [2/6] javac
dir /b /s "%PROJ%src\*.java" > "%OUT%\sources.txt"
"%JDK%\bin\javac.exe" -encoding UTF-8 -source 1.6 -target 1.6 -nowarn -bootclasspath "%AJAR%" -d "%PROJ%obj" @"%OUT%\sources.txt"
if errorlevel 1 goto :err

echo [3/6] dx --dex
call "%BT%\dx.bat" --dex --output="%PROJ%obj\classes.dex" "%PROJ%obj"
if errorlevel 1 goto :err

echo [4/6] package apk
"%BT%\aapt.exe" package -f -M "%PROJ%AndroidManifest.xml" -I "%AJAR%" -F "%OUT%\kinguser-standin-unsigned.apk"
if errorlevel 1 goto :err

echo [5/6] add classes.dex + zipalign
pushd "%PROJ%obj"
"%BT%\aapt.exe" add "%OUT%\kinguser-standin-unsigned.apk" classes.dex
popd
if errorlevel 1 goto :err
"%BT%\zipalign.exe" -f 4 "%OUT%\kinguser-standin-unsigned.apk" "%OUT%\kinguser-standin-aligned.apk"
if errorlevel 1 goto :err

echo [6/6] sign
if not exist "%PROJ%tools\kinguser-standin.keystore" "%JDK%\bin\keytool.exe" -genkeypair -v -keystore "%PROJ%tools\kinguser-standin.keystore" -alias kinguser-standin -keyalg RSA -keysize 2048 -validity 10000 -storepass 123456 -keypass 123456 -dname "CN=KU-Decoy"
if errorlevel 1 goto :err
"%JDK%\bin\jarsigner.exe" -keystore "%PROJ%tools\kinguser-standin.keystore" -storepass 123456 -keypass 123456 -signedjar "%OUT%\kinguser-standin-signed.apk" "%OUT%\kinguser-standin-aligned.apk" kinguser-standin
if errorlevel 1 goto :err
echo BUILD_OK %OUT%\kinguser-standin-signed.apk
exit /b 0

:err
echo [ERROR] build failed
exit /b 1
