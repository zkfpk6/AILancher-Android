# UI 开发前门禁（工件完整性）：构建前必须存在本次任务的设计与检讨工件，缺一不编译。
# 目的：把 SOP 第 0 步「先读检讨、先出设计，再写页面」变成机器可拦的门，而不是靠自觉。
# 检查项：
#   1) build\notes\.ui_preflight.json 已登记本次任务（tools\ui_preflight.ps1 -Begin -Task <任务>）
#   2) build\notes\开发前UI设计-<任务>.md 含：受影响页面 / 根因 / TOKEN 映射 / 状态矩阵 / BEFORE / AFTER / 证据
#   3) build\notes\开发前检讨-<任务>.md 含五问：漏出原因 / 为什么漏 / 如何防止 / 对策 / 流程缺环
# 说明：门禁保证「工件在位」，是否真的先读后写由人复核；工件缺失时构建直接失败。
param(
    [switch]$Begin,
    [string]$Task = ""
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$notes = [System.IO.Path]::GetFullPath((Join-Path $root '..\build\notes'))
$state = Join-Path $notes '.ui_preflight.json'

function Test-Sections([string]$path, [string[]]$sections) {
    if (-not (Test-Path -LiteralPath $path)) { return "缺少文件：$path" }
    $text = Get-Content -LiteralPath $path -Raw
    foreach ($s in $sections) {
        if ($text -notmatch [regex]::Escape($s)) { return "缺少段落「$s」：$path" }
    }
    return $null
}

if ($Begin) {
    if (-not $Task) { throw 'ui_preflight -Begin 需要 -Task' }
    $doc = Join-Path $notes ('开发前UI设计-' + $Task + '.md')
    $rev = Join-Path $notes ('开发前检讨-' + $Task + '.md')
    $err = Test-Sections $doc @('受影响页面', '根因', 'TOKEN 映射', '状态矩阵', 'BEFORE', 'AFTER', '证据')
    if ($err) { Write-Host "[UI PREFLIGHT] $err"; exit 1 }
    $err = Test-Sections $rev @('漏出原因', '为什么漏', '如何防止', '对策', '流程缺环')
    if ($err) { Write-Host "[UI PREFLIGHT] $err"; exit 1 }
    @{ task = $Task; created = (Get-Date).ToString('o'); doc = $doc; review = $rev } |
        ConvertTo-Json | Set-Content -LiteralPath $state -Encoding UTF8
    Write-Host "[UI PREFLIGHT] 已登记任务 $Task（$(Get-Date -Format 'yyyy-MM-dd HH:mm')）"
    exit 0
}

if (-not (Test-Path -LiteralPath $state)) {
    Write-Host '[UI PREFLIGHT] 未登记本次 UI 任务：先写 开发前UI设计-<任务>.md 与 开发前检讨-<任务>.md，'
    Write-Host '                再执行 tools\ui_preflight.ps1 -Begin -Task <任务>；否则不得构建页面改动。'
    exit 1
}
$meta = Get-Content -LiteralPath $state -Raw | ConvertFrom-Json
$err = Test-Sections ([string]$meta.doc) @('受影响页面', '根因', 'TOKEN 映射', '状态矩阵', 'BEFORE', 'AFTER', '证据')
if (-not $err) { $err = Test-Sections ([string]$meta.review) @('漏出原因', '为什么漏', '如何防止', '对策', '流程缺环') }
if ($err) { Write-Host "[UI PREFLIGHT] $err"; exit 1 }
Write-Host "[UI PREFLIGHT] OK：任务 $($meta.task)，设计与检讨工件齐全"
exit 0
