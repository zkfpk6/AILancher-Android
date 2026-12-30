# 通过 adb 安装 AILancher，并可选立即用指定链接启动
param(
    [string]$Apk = (Join-Path (Split-Path $PSScriptRoot -Parent) 'build\android\release\AILancher-Mobile-2.0.0.apk'),
    [string]$Url = '',
    [string]$Adb = 'C:\Program Files\Netease\MuMu\nx_main\adb.exe'
)
$ErrorActionPreference = 'Stop'
if (-not (Test-Path $Adb)) { $Adb = 'adb' }
if (-not (Test-Path $Apk)) { throw "找不到 APK：$Apk，请先运行 build.ps1" }
$devices = & $Adb devices | Select-Object -Skip 1 | Where-Object { $_ -match '\sdevice$' }
if (-not $devices) { throw '没有检测到已连接的安卓设备（请打开 USB 调试或先 adb connect）' }
& $Adb install -r $Apk
if ($LASTEXITCODE) { throw 'adb install 失败' }
if ($Url) {
    # 通过 --es url 直接下发链接（无需 URL 编码）
    & $Adb shell am start -n chinggu.pcremote/.MainActivity --es url $Url
    if ($LASTEXITCODE) { throw 'am start 失败' }
} else {
    & $Adb shell monkey -p chinggu.pcremote -c android.intent.category.LAUNCHER 1 | Out-Null
}
'完成。'