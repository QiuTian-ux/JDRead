# 抓取并"加料" pc-direct-root.sh —— 在 KingRoot 的提权脚本末尾追加两条命令，
# 把授权 App 直接放进 /system/app/（绕开被厂商魔改的 pm install 限制）。
# 用法: powershell -File inject.ps1
$ErrorActionPreference = 'Continue'
$d    = 'C:\Users\Cwl\AppData\Roaming\KingRoot\3.5.0\root\root_1_1446539077_001_1'
$adb  = Join-Path $d 'adb.exe'
$grab = 'D:\jdread\reverse\kingroot-pc\grabbed'
$marker = '# ==== INJECTED BY DSH ===='

$payload = @"

$marker
kr_cat /sdcard/Kinguser.apk /system/app/Kinguser.apk
kr_set_perm 0 0 u:object_r:system_file:s0 00644 /system/app/Kinguser.apk
/system/bin/toolbox ls -l /system/app/Kinguser.apk > /data/local/tmp/OURPROOF.txt 2>&1
/system/bin/toolbox id >> /data/local/tmp/OURPROOF.txt 2>&1
echo "INJECT_DONE" >> /data/local/tmp/OURPROOF.txt
# ==== END INJECTED ====
"@

Write-Host "[inject] 开始监视并改写 pc-direct-root.sh ..."
for ($i = 0; $i -lt 900; $i++) {
    $tmp = Join-Path $grab 'pc-direct-root.sh.tmp'
    Remove-Item $tmp -Force -ErrorAction SilentlyContinue
    & $adb pull /data/local/tmp/pc-direct-root.sh $tmp 2>&1 | Out-Null
    if ((Test-Path $tmp) -and ((Get-Item $tmp).Length -gt 1000)) {
        $txt = Get-Content $tmp -Raw -Encoding UTF8
        if ($txt -notmatch [regex]::Escape($marker)) {
            $new = $txt + $payload
            $outFile = Join-Path $grab 'pc-direct-root.sh.patched'
            [System.IO.File]::WriteAllText($outFile, $new, (New-Object System.Text.UTF8Encoding($false)))
            & $adb push $outFile /data/local/tmp/pc-direct-root.sh 2>&1 | Out-Null
            Write-Host "[inject] 已注入改造版（第 $i 轮，原 $($txt.Length) 字符 -> 新 $($new.Length) 字符）"
        }
    }
    Start-Sleep -Milliseconds 120
}
Write-Host "[inject] 监视结束"
