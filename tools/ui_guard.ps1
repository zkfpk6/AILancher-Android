# AILancher Android UI token guard
# 目的：页面层不得再写死颜色、不得再用全宽裸 divider、不得再引入非 token 字号/圆角。
# 规则来源：docs/UI设计规范-v1.0.md 与 检讨-v2.5.1.md（开发前必看）。
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$src = Join-Path $root 'src\chinggu\pcremote'

# 颜色只允许出现在设计系统与全屏画布/相机页。
$colorAllowed = @(
    'Theme.java',
    'Ui.java',
    'RemoteTheme.java',
    'ScreenSurfaceView.java',
    'ScanActivity.java',
    'EndpointSelector.java'   # 仅 CIDR 掩码常量，不是 UI 色值
)

$errors = New-Object System.Collections.Generic.List[string]

Get-ChildItem -LiteralPath $src -Filter *.java | ForEach-Object {
    $name = $_.Name
    $text = Get-Content -LiteralPath $_.FullName -Raw
    if ($colorAllowed -notcontains $name) {
        $matches = [regex]::Matches($text, '0x[0-9A-Fa-f]{8}')
        foreach ($m in $matches) {
            $line = ($text.Substring(0, $m.Index) -split "`n").Count
            $errors.Add("${name}:${line} 出现页面级颜色字面量 $($m.Value)；请改用 Theme/Ui/RemoteTheme token")
        }
    }
    if ($text -match 'Ui\.divider\s*\(') {
        $line = ($text.Substring(0, $text.IndexOf('Ui.divider')) -split "`n").Count
        $errors.Add("${name}:${line} 使用裸 Ui.divider；请改为 Ui.listDivider / sectionDivider / cardDivider")
    }
}

if ($errors.Count -gt 0) {
    Write-Host '[UI GUARD] FAILED' -ForegroundColor Red
    $errors | ForEach-Object { Write-Host " - $_" -ForegroundColor Red }
    exit 1
}
Write-Host '[UI GUARD] OK：页面无颜色字面量、无裸 divider' -ForegroundColor Green
