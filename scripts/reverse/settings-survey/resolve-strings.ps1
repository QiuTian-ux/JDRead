param(
  [string]$Res = 'D:\jdread\reverse\settings-survey\apktool-res\res',
  [string]$NamesFile = 'D:\jdread\reverse\settings-survey\want-strings.txt'
)
$ErrorActionPreference = 'Stop'

function Load-Strings([string]$path) {
  $map = @{}
  if (-not (Test-Path $path)) { return $map }
  $xml = [xml](Get-Content -Raw -Encoding UTF8 $path)
  foreach ($n in $xml.resources.string) {
    if ($null -ne $n.name) { $map[$n.name] = ($n.'#text' -as [string]) }
  }
  return $map
}

$zh = Load-Strings (Join-Path $Res 'values-zh-rCN\strings.xml')
$en = Load-Strings (Join-Path $Res 'values\strings.xml')

$names = Get-Content $NamesFile | Where-Object { $_ -and $_ -notmatch '^\s*#' } | ForEach-Object { $_.Trim() }
$rows = foreach ($n in $names) {
  $z = if ($zh.ContainsKey($n)) { $zh[$n] } else { '' }
  $e = if ($en.ContainsKey($n)) { $en[$n] } else { '' }
  [pscustomobject]@{ Name = $n; ZH = $z; EN = $e }
}
$rows | Format-Table -AutoSize -Wrap

# arrays
foreach ($arrName in @('long_press_feature_summary','long_press_feature_value','homepage_preference','homepage_preference_values')) {
  foreach ($v in @('values-zh-rCN', 'values')) {
    $p = Join-Path $Res "$v\arrays.xml"
    if (-not (Test-Path $p)) { continue }
    $xml = [xml](Get-Content -Raw -Encoding UTF8 $p)
    foreach ($a in $xml.resources.array) {
      if ($a.name -eq $arrName) {
        Write-Output "ARRAY $arrName ($v):"
        foreach ($it in $a.item) { Write-Output ("   - " + $it.'#text') }
      }
    }
  }
}
