param(
  [string]$Jar = 'D:\jdread\reverse\framework.jar',
  [string]$Work = 'D:\jdread\reverse\settings-survey'
)
$ErrorActionPreference = 'Stop'
New-Item -ItemType Directory -Force -Path $Work | Out-Null
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($Jar)
$dexOut = Join-Path $Work 'framework-classes.dex'
$e = $zip.Entries | Where-Object { $_.FullName -eq 'classes.dex' }
[System.IO.Compression.ZipFileExtensions]::ExtractToFile($e, $dexOut, $true)
$zip.Dispose()

$b = [System.IO.File]::ReadAllBytes($dexOut)
Write-Output ("framework classes.dex: {0} bytes" -f $b.Length)
$s = [System.Text.Encoding]::GetEncoding(28591).GetString($b)

$keys = @(
  'key_map_mode','long_press_feature','screen_off_timeout','auto_poweroff_timeout','close_wifi_delay',
  'wake_up_brightness','pwm-backlight','backlight','brightness','DeviceController','FrontLight',
  'setFrontLightValue','onyx','onyx_hw','sys.panel','light_step','refresh_rate','gc_interval',
  'dpad_center','key_binding','long_short_click','density','ro.onyx'
)
foreach ($k in $keys) {
  $c = ([regex]::Matches($s, [regex]::Escape($k))).Count
  Write-Output ("{0,-26} {1}" -f $k, $c)
}

Write-Output ""
Write-Output "=== sysfs / proc paths in framework ==="
[regex]::Matches($s, '/sys/[A-Za-z0-9_\-/\.]{3,60}') | ForEach-Object { $_.Value } | Sort-Object -Unique | Select-Object -First 80
Write-Output ""
Write-Output "=== light / epd related class descriptors ==="
$all = New-Object System.Collections.Generic.HashSet[string]
foreach ($m in [regex]::Matches($s, 'L[a-zA-Z0-9$_]+(?:/[a-zA-Z0-9$_]+)+;')) { [void]$all.Add($m.Value) }
$all | Where-Object { $_ -imatch 'light|epd|onyx|refresh|keymap|key_map|devicecontrol' } | Sort-Object | Select-Object -First 120
