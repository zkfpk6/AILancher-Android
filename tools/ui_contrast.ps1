# AILancher Android UI contrast gate
# 目的：每次构建前对 Theme.java 的深色/浅色四套主色做对比度对账，防止“颜色相近看不清”再次漏出。
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$themePath = Join-Path $root 'src\chinggu\pcremote\Theme.java'
$lines = Get-Content -LiteralPath $themePath

function Convert-ToRgb([string]$hex) {
    $v = [Convert]::ToUInt32($hex.Substring(2), 16)
    return @((($v -shr 16) -band 255), (($v -shr 8) -band 255), ($v -band 255))
}
function Linear([double]$c) {
    if ($c -le 0.03928) { return $c / 12.92 }
    return [Math]::Pow(($c + 0.055) / 1.055, 2.4)
}
function Luminance([string]$hex) {
    $rgb = Convert-ToRgb $hex
    return 0.2126 * (Linear ($rgb[0] / 255.0)) + 0.7152 * (Linear ($rgb[1] / 255.0)) + 0.0722 * (Linear ($rgb[2] / 255.0))
}
function Contrast([string]$a, [string]$b) {
    $la = Luminance $a; $lb = Luminance $b
    if ($la -lt $lb) { $t = $la; $la = $lb; $lb = $t }
    return ($la + 0.05) / ($lb + 0.05)
}

# 从 Theme.java 顺序读取每个调色板：遇到 Ui.BG 开新组，直到下一个 Ui.BG。
$palettes = New-Object System.Collections.Generic.List[object]
$current = $null
foreach ($line in $lines) {
    if ($line -match 'Ui\.BG\s*=\s*(0x[0-9A-Fa-f]{8})') {
        if ($current -and $current.ContainsKey('BG')) { $palettes.Add($current) }
        $current = @{}
    }
    if ($line -match 'Ui\.([A-Z0-9_]+)\s*=\s*(0x[0-9A-Fa-f]{8})') {
        if ($null -eq $current) { $current = @{} }
        $current[$Matches[1]] = $Matches[2]
    }
}
if ($current -and $current.ContainsKey('BG')) { $palettes.Add($current) }

$checks = @(
    @('TEXT','BG',4.5), @('TEXT','SURFACE',4.5),
    @('MUTED','BG',4.5), @('MUTED','SURFACE',4.5),
    @('FAINT','BG',4.5), @('FAINT','SURFACE',4.5),
    @('CONTROL_BORDER','SURFACE',3.0),
    @('CARD_BORDER','BG',1.25), @('DIVIDER','BG',1.25),
    @('OK','SURFACE',4.5), @('WARN','SURFACE',4.5), @('DANGER','SURFACE',4.5)
)

$names = @('深色', '浅色·蓝', '浅色·绿', '浅色·橙', '浅色·紫')
$failed = $false
Write-Host '== UI 对比度对账 =='
for ($i = 0; $i -lt $palettes.Count; $i++) {
    $p = $palettes[$i]
    $name = if ($i -lt $names.Count) { $names[$i] } else { "调色板$i" }
    Write-Host "`n[$name] BG=$($p['BG']) TEXT=$($p['TEXT'])"
    foreach ($c in $checks) {
        $fg = $c[0]; $bg = $c[1]; $min = [double]$c[2]
        if (-not $p.ContainsKey($fg) -or -not $p.ContainsKey($bg)) { continue }
        $ratio = [Math]::Round((Contrast $p[$fg] $p[$bg]), 2)
        $ok = $ratio -ge $min
        if (-not $ok) { $failed = $true }
        $flag = if ($ok) { 'OK ' } else { 'FAIL' }
        Write-Host ("  {0} {1}/{2} = {3}:1 (>= {4})" -f $flag,$fg,$bg,$ratio,$min) -ForegroundColor $(if ($ok) { 'Gray' } else { 'Red' })
    }
}

# 主色在 Theme.java 里由 p/onP/pc/onPc 变量计算，不在 Ui.* 字段里；单独解析并核对。
$primarySets = New-Object System.Collections.Generic.List[object]
foreach ($line in $lines) {
    if ($line -match '(?:case\s+\d+|default)\s*:\s*p\s*=\s*(0x[0-9A-Fa-f]{8});\s*onP\s*=\s*(0x[0-9A-Fa-f]{8});\s*pc\s*=\s*(0x[0-9A-Fa-f]{8});\s*onPc\s*=\s*(0x[0-9A-Fa-f]{8})') {
        $primarySets.Add(@{ PRIMARY = $Matches[1]; ON_PRIMARY = $Matches[2]; PRIMARY_CONTAINER = $Matches[3]; ON_PRIMARY_CONTAINER = $Matches[4] })
    }
}
if ($primarySets.Count -ne 8) {
    Write-Host "[UI CONTRAST] FAILED：主色组应有 8 组（深色 4 + 浅色 4），实际 $($primarySets.Count)" -ForegroundColor Red
    $failed = $true
} else {
    $darkPalette = $palettes[0]
    for ($i = 0; $i -lt 4; $i++) {
        $set = $primarySets[$i]
        $palette = $darkPalette
        $label = "深色·主色$i"
        $checksPrimary = @(
            @('PRIMARY','SURFACE',4.5), @('PRIMARY','BG',4.5),
            @('ON_PRIMARY','PRIMARY',4.5), @('ON_PRIMARY_CONTAINER','PRIMARY_CONTAINER',4.5)
        )
        Write-Host "`n[$label] PRIMARY=$($set['PRIMARY'])"
        foreach ($c in $checksPrimary) {
            $fg = $c[0]; $bg = $c[1]; $min = [double]$c[2]
            $bgVal = if ($bg -eq 'PRIMARY' -or $bg -eq 'PRIMARY_CONTAINER') { $set[$bg] } else { $palette[$bg] }
            $ratio = [Math]::Round((Contrast $set[$fg] $bgVal), 2)
            $ok = $ratio -ge $min
            if (-not $ok) { $failed = $true }
            Write-Host ("  {0} {1}/{2} = {3}:1 (>= {4})" -f $(if ($ok) { 'OK ' } else { 'FAIL' }),$fg,$bg,$ratio,$min) -ForegroundColor $(if ($ok) { 'Gray' } else { 'Red' })
        }
    }
    for ($i = 0; $i -lt 4; $i++) {
        $set = $primarySets[4 + $i]
        $palette = $palettes[1 + $i]
        $label = $names[1 + $i]
        $checksPrimary = @(
            @('PRIMARY','SURFACE',4.5), @('PRIMARY','BG',4.5),
            @('ON_PRIMARY','PRIMARY',4.5), @('ON_PRIMARY_CONTAINER','PRIMARY_CONTAINER',4.5)
        )
        Write-Host "`n[$label·主色] PRIMARY=$($set['PRIMARY'])"
        foreach ($c in $checksPrimary) {
            $fg = $c[0]; $bg = $c[1]; $min = [double]$c[2]
            $bgVal = if ($bg -eq 'PRIMARY' -or $bg -eq 'PRIMARY_CONTAINER') { $set[$bg] } else { $palette[$bg] }
            $ratio = [Math]::Round((Contrast $set[$fg] $bgVal), 2)
            $ok = $ratio -ge $min
            if (-not $ok) { $failed = $true }
            Write-Host ("  {0} {1}/{2} = {3}:1 (>= {4})" -f $(if ($ok) { 'OK ' } else { 'FAIL' }),$fg,$bg,$ratio,$min) -ForegroundColor $(if ($ok) { 'Gray' } else { 'Red' })
        }
    }
}

if ($failed) {
    Write-Host "`n[UI CONTRAST] FAILED" -ForegroundColor Red
    exit 1
}
Write-Host "`n[UI CONTRAST] OK：全部调色板达到正文 4.5 / 控件 3.0 / 装饰边 1.25" -ForegroundColor Green

