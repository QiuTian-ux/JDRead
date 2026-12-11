@echo off
setlocal
rem ---------------------------------------------------------------
rem  ElderHome build script (no Gradle: JDK8 + build-tools 19.1.0)
rem
rem  Tool paths default to the author's machine layout D:\jdread\tools
rem  and can be overridden by environment variables (used by CI):
rem    JDR_TOOLS  tool root        (default D:\jdread\tools)
rem    JDR_JDK    JDK home         (bin\javac.exe)
rem    JDR_BT     build-tools dir  (aapt.exe / dx.bat / zipalign.exe)
rem    JDR_AJAR   android.jar      (platforms\android-19\android.jar)
rem    JDR_LIBS   jar dir          (zxing-core-3.3.0.jar)
rem ---------------------------------------------------------------
set "PROJ=%~dp0"
set "TOOLS=D:\jdread\tools"
if defined JDR_TOOLS set "TOOLS=%JDR_TOOLS%"
set "JDK=%TOOLS%\jdk8\jdk"
if defined JDR_JDK set "JDK=%JDR_JDK%"
set "BT=%TOOLS%\sdk\build-tools\19.1.0"
if defined JDR_BT set "BT=%JDR_BT%"
set "AJAR=%TOOLS%\sdk\platforms\android-19\android.jar"
if defined JDR_AJAR set "AJAR=%JDR_AJAR%"
set "LIBS=%TOOLS%\libs"
if defined JDR_LIBS set "LIBS=%JDR_LIBS%"
set "ZX=%LIBS%\zxing-core-3.3.0.jar"
set "OUT=%PROJ%out"
set "PATH=%JDK%\bin;%PATH%"
if not exist "%JDK%\bin\javac.exe" goto :nojdk
if not exist "%BT%\aapt.exe" goto :nobt
if not exist "%AJAR%" goto :nojar
if not exist "%ZX%" goto :nozx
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
"%JDK%\bin\javac.exe" -encoding UTF-8 -source 1.6 -target 1.6 -nowarn -bootclasspath "%AJAR%" -cp "%ZX%" -d "%PROJ%obj" @"%OUT%\sources.txt"
if errorlevel 1 goto :err

echo [3/6] dx --dex
rem dx.bat locates java via ..\tools\lib\find_java.bat and, when it cannot,
rem silently does "goto :EOF" returning 0 - so no dex is produced and a stale
rem obj\classes.dex from an earlier build hides the failure. Call dx.jar directly
rem with the JDK we already resolved, and assert the artifact afterwards.
set "DXJAR=%BT%\lib\dx.jar"
if not exist "%DXJAR%" set "DXJAR=%BT%\dx.jar"
if not exist "%DXJAR%" goto :nodx
if exist "%PROJ%obj\classes.dex" del /q "%PROJ%obj\classes.dex"
"%JDK%\bin\java.exe" -Xmx1024M -jar "%DXJAR%" --dex --output="%PROJ%obj\classes.dex" "%PROJ%obj" "%ZX%"
if errorlevel 1 goto :err
if not exist "%PROJ%obj\classes.dex" goto :nodex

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
:nozx
echo [ERROR] zxing-core-3.3.0.jar not found: %ZX%
exit /b 1
:err
echo [ERROR] build failed (see above)
exit /b 1
