param(
  [string]$Work = 'D:\jdread\reverse\settings-survey',
  [string]$SrcGlob = 'D:\jdread\reverse\settings-survey\src-jd\sources\com\onyx\jdread\setting'
)
$ErrorActionPreference = 'Stop'
$res = Join-Path $Work 'apktool-res\res'

# id -> info
$pub = [xml](Get-Content -Raw -Encoding UTF8 (Join-Path $res 'values\public.xml'))
$idMap = @{}
foreach ($p in $pub.resources.public) {
  $idMap[[Convert]::ToInt32($p.id, 16)] = @{ Type = $p.type; Name = $p.name }
}

function Load-Strings([string]$path) {
  $map = @{}
  if (-not (Test-Path $path)) { return $map }
  $xml = [xml](Get-Content -Raw -Encoding UTF8 $path)
  foreach ($n in $xml.resources.string) { if ($n.name) { $map[$n.name] = ($n.'#text' -as [string]) } }
  return $map
}
function Load-Arrays([string]$path) {
  $map = @{}
  if (-not (Test-Path $path)) { return $map }
  $xml = [xml](Get-Content -Raw -Encoding UTF8 $path)
  foreach ($n in $xml.resources.array) { if ($n.name) { $map[$n.name] = (($n.item | ForEach-Object { $_.'#text' }) -join ' | ') } }
  foreach ($n in $xml.resources.'string-array') { if ($n.name) { $map[$n.name] = (($n.item | ForEach-Object { $_.'#text' }) -join ' | ') } }
  foreach ($n in $xml.resources.'integer-array') { if ($n.name) { $map[$n.name] = (($n.item | ForEach-Object { $_.'#text' }) -join ' | ') } }
  return $map
}

$zhStr = Load-Strings (Join-Path $res 'values-zh-rCN\strings.xml')
$enStr = Load-Strings (Join-Path $res 'values\strings.xml')
$zhArr = Load-Arrays (Join-Path $res 'values-zh-rCN\arrays.xml')
$enArr = Load-Arrays (Join-Path $res 'values\arrays.xml')

# collect ids + where used
$files = Get-ChildItem $SrcGlob -Recurse -Filter *.java
$hits = @{}
foreach ($f in $files) {
  $txt = Get-Content -Raw -Encoding UTF8 $f.FullName
  foreach ($m in [regex]::Matches($txt, '\b213[0-9]{7}\b')) {
    $id = [int]$m.Value
    if (-not $hits.ContainsKey($id)) { $hits[$id] = New-Object System.Collections.Generic.HashSet[string] }
    [void]$hits[$id].Add($f.Name)
  }
}

$rows = foreach ($id in ($hits.Keys | Sort-Object)) {
  $info = $idMap[$id]
  $type = if ($info) { $info.Type } else { '?' }
  $name = if ($info) { $info.Name } else { '?' }
  $zh = ''; $en = ''
  if ($type -eq 'string') { if ($zhStr.ContainsKey($name)) { $zh = $zhStr[$name] }; if ($enStr.ContainsKey($name)) { $en = $enStr[$name] } }
  elseif ($type -match 'array') { if ($zhArr.ContainsKey($name)) { $zh = $zhArr[$name] }; if ($enArr.ContainsKey($name)) { $en = $enArr[$name] } }
  [pscustomobject]@{ Id = $id; Type = $type; Name = $name; ZH = $zh; EN = $en; UsedIn = (($hits[$id] | Sort-Object) -join ',') }
}
$rows | Sort-Object Type, Name | Format-Table -AutoSize -Wrap | Out-String -Width 400 | Set-Content -Encoding UTF8 (Join-Path $Work 'r-ids-table.txt')
$rows | Export-Csv -NoTypeInformation -Force -Encoding UTF8 (Join-Path $Work 'jd-r-ids.csv')
Write-Output ("rows: " + $rows.Count)
