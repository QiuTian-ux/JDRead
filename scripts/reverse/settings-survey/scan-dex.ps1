param(
  [string]$Apk = 'D:\jdread\reverse\JDRead-release.apk',
  [string]$Work = 'D:\jdread\reverse\settings-survey'
)
$ErrorActionPreference = 'Stop'
New-Item -ItemType Directory -Force -Path $Work | Out-Null
$dexDir = Join-Path $Work 'dex'
New-Item -ItemType Directory -Force -Path $dexDir | Out-Null

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($Apk)
$entries = $zip.Entries | Where-Object { $_.FullName -match '\.dex$' }
Write-Output "=== DEX entries ==="
foreach ($e in $entries) {
  Write-Output ("{0}`t{1}`t{2}" -f $e.FullName, $e.Length, $e.CompressedLength)
  $target = Join-Path $dexDir $e.FullName
  [System.IO.Compression.ZipFileExtensions]::ExtractToFile($e, $target, $true)
}
$zip.Dispose()
Write-Output ""
Write-Output "=== extracted ==="
Get-ChildItem $dexDir | Select-Object Name, Length | Format-Table -AutoSize

# Latin-1 decode -> regex class-descriptor scan
$enc = [System.Text.Encoding]::GetEncoding(28591)
$kw = 'setting|preference|config|device|wifi|bluetooth|power|sleep|refresh|font|key|epd|display|light|battery|storage|locale|language|update|about|accessib'
foreach ($f in Get-ChildItem $dexDir -Filter *.dex) {
  $bytes = [System.IO.File]::ReadAllBytes($f.FullName)
  $s = $enc.GetString($bytes)
  $m = [regex]::Matches($s, 'L[a-zA-Z0-9$_]+(?:/[a-zA-Z0-9$_]+)+;')
  $all = New-Object System.Collections.Generic.HashSet[string]
  foreach ($x in $m) { [void]$all.Add($x.Value) }
  $hits = $all | Where-Object { $_ -imatch $kw } | Sort-Object
  $outFile = Join-Path $Work ("classes-" + $f.BaseName + ".txt")
  $all | Sort-Object | Set-Content -Encoding UTF8 (Join-Path $Work ("all-" + $f.BaseName + ".txt"))
  $hits | Set-Content -Encoding UTF8 $outFile
  Write-Output ("{0}: total={1} filtered={2} -> {3}" -f $f.Name, $all.Count, $hits.Count, $outFile)
}
