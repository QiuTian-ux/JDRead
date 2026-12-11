# 源码快照：把 ElderHome 的源码树复制到 D:\jdread\backups\src-<时间戳>，并维护一个 src-latest
# 用法：在改代码前后都跑一次；至少每轮跑一次
$ErrorActionPreference = 'Stop'
$proj = 'D:\jdread\ElderHome'
$root = 'D:\jdread\backups'
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$dst = Join-Path $root "src-$stamp"
$latest = Join-Path $root 'src-latest'

New-Item -ItemType Directory -Force -Path $dst | Out-Null
Copy-Item -Path (Join-Path $proj 'src') -Destination $dst -Recurse -Force
Copy-Item -Path (Join-Path $proj 'AndroidManifest.xml') -Destination $dst -Force
Copy-Item -Path (Join-Path $proj 'build.bat') -Destination $dst -Force
if (Test-Path (Join-Path $proj 'res')) {
  Copy-Item -Path (Join-Path $proj 'res') -Destination $dst -Recurse -Force
}

# P77 修复：删除动作在本机被安全策略拦（[safe-delete] FAIL_CLOSED: trash-failed），
# 而 $ErrorActionPreference='Stop' 会让脚本**在更新 src-latest 之前就中止** ——
# 结果：带时间戳的快照是好的，但 src-latest 被删空、12 份上限也永远执行不到。
# 因此这两处删除全部改成"失败不影响主线"：src-latest 改为"原地覆盖更新"，旧快照清不掉就只告警。
$latestOk = $true
if (Test-Path $latest) {
  try {
    Remove-Item $latest -Recurse -Force -ErrorAction Stop
  } catch {
    # 本机的安全包装是"先删掉、再抛错"，所以不能凭异常判失败 —— 看路径还在不在
    if (Test-Path $latest) {
      Write-Warning "src-latest 删不掉（安全策略拦截），改为原地覆盖更新"
      $latestOk = $false
    }
  }
}
if ($latestOk) {
  Copy-Item -Path $dst -Destination $latest -Recurse -Force
} else {
  if (-not (Test-Path $latest)) { New-Item -ItemType Directory -Force -Path $latest | Out-Null }
  Copy-Item -Path (Join-Path $dst '*') -Destination $latest -Recurse -Force
}

# 只保留最近 12 份时间戳快照
# 两个坑都踩过：
#  ① Remove-Item 不接受管道传进来的 DirectoryInfo（必须 -LiteralPath），
#     老写法 `... | Remove-Item -Recurse -Force` 会报 ParameterBindingException，
#     旧快照永远清不掉；
#  ② 用 LastWriteTime 排序不可靠（目录时间戳会被外部操作刷新），
#     时间戳目录名本身就能按字符串正确排序，直接按 Name 排。
$snaps = @(Get-ChildItem -LiteralPath $root -Directory |
  Where-Object { $_.Name -like 'src-2*' } |
  Sort-Object Name -Descending)
$pruned = 0
$failed = 0
if ($snaps.Count -gt 12) {
  $snaps[12..($snaps.Count - 1)] | ForEach-Object {
    # 注意：catch 里的 $_ 是 ErrorRecord，不是循环项 —— 必须先把路径存下来
    $old = $_.FullName
    try {
      Remove-Item -LiteralPath $old -Recurse -Force -ErrorAction Stop
      $pruned++
    } catch {
      # 同上：异常不代表没删掉，以"路径是否还在"为准
      if (Test-Path -LiteralPath $old) { $failed++ } else { $pruned++ }
    }
  }
}
if ($failed -gt 0) {
  Write-Warning "有 $failed 份旧快照删不掉（安全策略拦截）—— 需要人工清理，否则 backups\ 会一直增长"
}

$files = (Get-ChildItem $dst -Recurse -File).Count
$bytes = (Get-ChildItem $dst -Recurse -File | Measure-Object -Property Length -Sum).Sum
"快照完成：$dst（$files 个文件，$([math]::Round($bytes/1024,1)) KB），src-latest 已更新=$latestOk，清理旧快照=$pruned（失败 $failed）"
