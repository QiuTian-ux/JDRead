# ElderHome 原生 PowerShell 构建脚本（build.bat 的等价物）
# 用途：本环境禁止从 Bash/PowerShell 调 cmd.exe，所以把 build.bat 的 6 步原生化。
#       dx.bat 的真身 = java -Xmx1024M -Xss1m -Djava.ext.dirs=<build-tools> -jar <build-tools>\lib\dx.jar
# 产物：out\elderhome-signed.apk（与 build.bat 完全一致）
# 用法：& D:\JDRead\ElderHome\build-native.ps1
#
# 坑（PS 5.1）：全局 $ErrorActionPreference='Stop' 会让"往 stderr 写日志的原生命令"
# 直接抛终止错误（javac 的 -source 1.6 警告就会触发），必须在跑原生命令时改回 Continue，
# 再靠 $LASTEXITCODE 判断成败。
$ErrorActionPreference = 'Continue'

function Invoke-Step {
  param([string]$Name, [scriptblock]$Block)
  Write-Output "[$Name]"
  & $Block 2>&1 | ForEach-Object { Write-Output ("    " + $_) }
  if ($LASTEXITCODE -ne 0) { throw "$Name failed (exit=$LASTEXITCODE)" }
}

$PROJ  = 'D:\JDRead\ElderHome'
$TOOLS = 'D:\JDRead\tools'
$JDK   = "$TOOLS\jdk8\jdk"
$BT    = "$TOOLS\sdk\build-tools\19.1.0"
$AJAR  = "$TOOLS\sdk\platforms\android-19\android.jar"
$ZX    = "$TOOLS\libs\zxing-core-3.3.0.jar"
$OUT   = "$PROJ\out"
$env:PATH = "$JDK\bin;$env:PATH"

foreach ($p in @("$JDK\bin\javac.exe", "$BT\aapt.exe", $AJAR)) {
  if (-not (Test-Path $p)) { throw "缺少依赖: $p" }
}
foreach ($d in @($OUT, "$PROJ\gen", "$PROJ\obj", "$PROJ\tools")) {
  if (-not (Test-Path $d)) { New-Item -ItemType Directory -Force -Path $d | Out-Null }
}

Invoke-Step '1/6 aapt gen R.java' {
  & "$BT\aapt.exe" package -f -m -J "$PROJ\gen" -M "$PROJ\AndroidManifest.xml" -S "$PROJ\res" -I "$AJAR"
}

Invoke-Step '2/6 javac' {
  # 注意：PS 5.1 的 Set-Content 默认写 UTF-16，javac 的 @argfile 必须 ASCII
  $srcs = @(Get-ChildItem "$PROJ\src" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
  $srcs += "$PROJ\gen\com\jdread\elderhome\R.java"
  [System.IO.File]::WriteAllLines("$OUT\sources.txt", $srcs)
  & "$JDK\bin\javac.exe" -encoding UTF-8 -source 1.6 -target 1.6 -nowarn `
    -bootclasspath "$AJAR" -cp "$ZX" -d "$PROJ\obj" "@$OUT\sources.txt"
}

Invoke-Step '3/6 dx --dex' {
  & "$JDK\bin\java.exe" -Xmx1024M -Xss1m "-Djava.ext.dirs=$BT" -jar "$BT\lib\dx.jar" `
    --dex "--output=$PROJ\obj\classes.dex" "$PROJ\obj" "$ZX"
}

Invoke-Step '4/6 package apk' {
  & "$BT\aapt.exe" package -f -M "$PROJ\AndroidManifest.xml" -S "$PROJ\res" -I "$AJAR" `
    -F "$OUT\elderhome-unsigned.apk"
}

Invoke-Step '5/6 add classes.dex + zipalign' {
  Push-Location "$PROJ\obj"
  try { & "$BT\aapt.exe" add "$OUT\elderhome-unsigned.apk" classes.dex }
  finally { Pop-Location }
  if ($LASTEXITCODE -ne 0) { throw 'aapt add classes.dex failed' }
  & "$BT\zipalign.exe" -f 4 "$OUT\elderhome-unsigned.apk" "$OUT\elderhome-aligned.apk"
}

Invoke-Step '6/6 sign' {
  if (-not (Test-Path "$PROJ\tools\elderhome.keystore")) {
    & "$JDK\bin\keytool.exe" -genkeypair -v -keystore "$PROJ\tools\elderhome.keystore" `
      -alias elderhome -keyalg RSA -keysize 2048 -validity 10000 `
      -storepass 123456 -keypass 123456 -dname 'CN=JDRead'
  }
  & "$JDK\bin\jarsigner.exe" -keystore "$PROJ\tools\elderhome.keystore" `
    -storepass 123456 -keypass 123456 `
    -signedjar "$OUT\elderhome-signed.apk" "$OUT\elderhome-aligned.apk" elderhome
}

Write-Output "BUILD_OK $OUT\elderhome-signed.apk"
