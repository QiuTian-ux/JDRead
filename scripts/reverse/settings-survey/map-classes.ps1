param(
  [string]$Work = 'D:\jdread\reverse\settings-survey'
)
$ErrorActionPreference = 'Stop'
$dexDir = Join-Path $Work 'dex'

function Read-Uleb128([byte[]]$b, [ref]$p) {
  $result = 0; $shift = 0
  while ($true) {
    $byte = $b[$p.Value]; $p.Value++
    $result = $result -bor (($byte -band 0x7F) -shl $shift)
    if (($byte -band 0x80) -eq 0) { break }
    $shift += 7
  }
  return $result
}

function Get-DexString([byte[]]$b, [int]$off) {
  $p = $off
  [void](Read-Uleb128 $b ([ref]$p))
  $sb = New-Object System.Text.StringBuilder
  while ($b[$p] -ne 0) {
    [void]$sb.Append([char]$b[$p]); $p++
  }
  return $sb.ToString()
}

function Get-U32([byte[]]$b, [int]$off) {
  return [System.BitConverter]::ToUInt32($b, $off)
}

$summary = @()
foreach ($f in Get-ChildItem $dexDir -Filter *.dex | Sort-Object Name) {
  $b = [System.IO.File]::ReadAllBytes($f.FullName)
  $strSize = Get-U32 $b 0x38; $strOff = [int](Get-U32 $b 0x3C)
  $typeSize = Get-U32 $b 0x40; $typeOff = [int](Get-U32 $b 0x44)
  $cdSize = Get-U32 $b 0x60; $cdOff = [int](Get-U32 $b 0x64)
  $classes = New-Object System.Collections.Generic.List[string]
  for ($i = 0; $i -lt $cdSize; $i++) {
    $base = $cdOff + ($i * 32)
    $classIdx = [int](Get-U32 $b $base)
    if ($classIdx -ge $typeSize) { continue }
    $typeIdx = [int](Get-U32 $b ($typeOff + ($classIdx * 4)))
    if ($typeIdx -ge $strSize) { continue }
    $strIdxOff = [int](Get-U32 $b ($strOff + ($typeIdx * 4)))
    $classes.Add((Get-DexString $b $strIdxOff))
  }
  $out = Join-Path $Work ("def-" + $f.BaseName + ".txt")
  $classes | Sort-Object -Unique | Set-Content -Encoding UTF8 $out
  $summary += [pscustomobject]@{ Dex = $f.Name; Defined = $classes.Count; File = $out }
}
$summary | Format-Table -AutoSize

# index which dex defines the classes we care about
$want = Get-Content (Join-Path $Work 'want-classes.txt') | Where-Object { $_ -and $_ -notmatch '^\s*#' }
$map = @{}
foreach ($f in Get-ChildItem $Work -Filter 'def-*.txt') {
  $set = Get-Content $f.FullName
  $dexName = $f.BaseName -replace '^def-', ''
  foreach ($c in $want) {
    $desc = 'L' + ($c -replace '\.', '/') + ';'
    if ($set -contains $desc) {
      if (-not $map.ContainsKey($c)) { $map[$c] = @() }
      $map[$c] += $dexName
    }
  }
}
$res = $map.GetEnumerator() | Sort-Object Name | ForEach-Object { [pscustomobject]@{ Class = $_.Key; Dex = ($_.Value -join ',') } }
$res | Format-Table -AutoSize
$res | Export-Csv -NoTypeInformation -Encoding UTF8 (Join-Path $Work 'class-dex-map.csv')
$missing = $want | Where-Object { -not $map.ContainsKey($_) }
if ($missing) { Write-Output "=== NOT FOUND ==="; $missing }
