@echo off
setlocal
set "PROJ=%~dp0"
set "TOOLS=D:\jdread\tools"
set "JDK=%TOOLS%\jdk8\jdk"
set "BT=%TOOLS%\sdk\build-tools\19.1.0"
set "AJAR=%TOOLS%\sdk\platforms\android-19\android.jar"
set "OUT=%PROJ%out"
set "PATH=%JDK%\bin;%PATH%"
if not exist "%JDK%\bin\javac.exe" goto :nojdk
if not exist "%BT%\aapt.exe" goto :nobt
if not exist "%AJAR%" goto :nojar
if not exist "%OUT%" mkdir "%OUT%"
if not exist "%PROJ%gen" mkdir "%PROJ%gen"
if not exist "%PROJ%obj" mkdir "%PROJ%obj"
if not exist "%PROJ%tools" mkdir "%PROJ%tools"

echo [1/6] aapt gen R.java
"%BT%\aapt.exe" package -f -m -J "%PROJ%gen" -M "%PROJ%AndroidManifest.xml" -S "%PROJ%res" -I "%AJAR%"
if errorlevel 1 goto :err

echo [2/6] javac
dir /b /s "%PROJ%src\*.java" > "%OUT%\sources.txt"
echo %PROJ%gen\com\jdread\elderhome\R.java>> "%OUT%\sources.txt"
"%JDK%\bin\javac.exe" -encoding UTF-8 -source 1.6 -target 1.6 -nowarn -bootclasspath "%AJAR%" -cp "D:\jdread\tools\libs\zxing-core-3.3.0.jar" -d "%PROJ%obj" @"%OUT%\sources.txt"
if errorlevel 1 goto :err

echo [3/6] dx --dex
call "%BT%\dx.bat" --dex --output="%PROJ%obj\classes.dex" "%PROJ%obj" "D:\jdread\tools\libs\zxing-core-3.3.0.jar"
if errorlevel 1 goto :err

echo [4/6] package apk
"%BT%\aapt.exe" package -f -M "%PROJ%AndroidManifest.xml" -S "%PROJ%res" -I "%AJAR%" -F "%OUT%\elderhome-unsigned.apk"
if errorlevel 1 goto :err

echo [5/6] add classes.dex + zipalign
pushd "%PROJ%obj"
"%BT%\aapt.exe" add "%OUT%\elderhome-unsigned.apk" classes.dex
popd
if errorlevel 1 goto :err
"%BT%\zipalign.exe" -f 4 "%OUT%\elderhome-unsigned.apk" "%OUT%\elderhome-aligned.apk"
if errorlevel 1 goto :err

echo [6/6] sign
if not exist "%PROJ%tools\elderhome.keystore" "%JDK%\bin\keytool.exe" -genkeypair -v -keystore "%PROJ%tools\elderhome.keystore" -alias elderhome -keyalg RSA -keysize 2048 -validity 10000 -storepass 123456 -keypass 123456 -dname "CN=JDRead"
if errorlevel 1 goto :err
"%JDK%\bin\jarsigner.exe" -keystore "%PROJ%tools\elderhome.keystore" -storepass 123456 -keypass 123456 -signedjar "%OUT%\elderhome-signed.apk" "%OUT%\elderhome-aligned.apk" elderhome
if errorlevel 1 goto :err
echo BUILD_OK %OUT%\elderhome-signed.apk
exit /b 0

:nojdk
echo [ERROR] JDK not found: %JDK%
exit /b 1
:nobt
echo [ERROR] build-tools not found: %BT%
exit /b 1
:nojar
echo [ERROR] android.jar not found: %AJAR%
exit /b 1
:err
echo [ERROR] build failed (see above)
exit /b 1
