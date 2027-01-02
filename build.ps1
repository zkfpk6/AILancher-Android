# AILancher 安卓客户端构建脚本（无需 Android Studio / Gradle）
# 源码在 android-source，工具链与产物统一放在同级 build：
#   build\toolchain\android（JDK 17 / build-tools 34.0.0 / platform android-34 / zxing）
#   build\android\build（中间产物）  build\android\release（最终 APK）
param(
    [string]$Toolchain = (Join-Path (Split-Path $PSScriptRoot -Parent) 'build\toolchain\android'),
    [string]$Output = (Join-Path (Split-Path $PSScriptRoot -Parent) 'build\android\release\AILancher-Mobile-2.7.0.apk'),
    [string]$VersionName = '2.7.0',
    [int]$VersionCode = 17,
    [string]$ZxingJar = (Join-Path (Split-Path $PSScriptRoot -Parent) 'build\toolchain\android\libs\zxing-core-3.5.3.jar')
)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
# 开发前/构建前 UI 门禁：页面颜色必须走 token，裸 divider 直接拦截；五套调色板对比度必须达标。
foreach ($gate in @('tools\ui_preflight.ps1', 'tools\ui_guard.ps1', 'tools\ui_contrast.ps1')) {
    $gatePath = Join-Path $root $gate
    if (Test-Path -LiteralPath $gatePath) {
        & $gatePath
        if ($LASTEXITCODE) { throw "UI gate failed: $gate" }
    }
}
$jdk = (Get-ChildItem (Join-Path $Toolchain 'jdk') -Directory | Select-Object -First 1).FullName
$bt = (Get-ChildItem (Join-Path $Toolchain 'build-tools') -Directory | Select-Object -First 1).FullName
$androidJar = (Get-ChildItem (Join-Path $Toolchain 'platform-34') -Directory | Select-Object -First 1).FullName + '\android.jar'
$env:JAVA_HOME = $jdk
$env:Path = "$jdk\bin;$bt;$env:Path"

$build = Join-Path (Split-Path $PSScriptRoot -Parent) 'build\android\build'
if (Test-Path $build) { Remove-Item -Recurse -Force $build }
New-Item -ItemType Directory -Force -Path $build, "$build\gen", "$build\classes", "$build\dex", (Split-Path $Output) | Out-Null

Write-Host '[1/7] aapt2 compile'
& "$bt\aapt2.exe" compile --dir "$root\res" -o "$build\res.zip"
if ($LASTEXITCODE) { throw 'aapt2 compile failed' }

Write-Host '[2/7] aapt2 link'
& "$bt\aapt2.exe" link -o "$build\base.apk" -I $androidJar --manifest "$root\AndroidManifest.xml" `
    "$build\res.zip" --java "$build\gen" --auto-add-overlay `
    --min-sdk-version 26 --target-sdk-version 34 --version-code $VersionCode --version-name $VersionName
if ($LASTEXITCODE) { throw 'aapt2 link failed' }

Write-Host '[3/7] javac'
$rJava = Get-ChildItem -Recurse "$build\gen" -Filter R.java | Select-Object -First 1
$sources = @($rJava.FullName) + (Get-ChildItem -Recurse "$root\src" -Filter *.java | ForEach-Object FullName)
if (-not (Test-Path $ZxingJar)) { throw "缺少 ZXing 解码库：$ZxingJar（扫一扫需要 zxing-core）" }
& "$jdk\bin\javac.exe" -encoding UTF-8 -source 8 -target 8 -nowarn -cp $ZxingJar -bootclasspath $androidJar -d "$build\classes" @sources
if ($LASTEXITCODE) { throw 'javac failed' }

Write-Host '[4/7] d8'
# 先把编译产物打成 jar：类多了以后逐个传 .class 会超过 Windows 命令行长度限制
& "$jdk\bin\jar.exe" --create --file "$build\classes.jar" -C "$build\classes" .
if ($LASTEXITCODE) { throw 'jar failed' }
& "$bt\d8.bat" --release --min-api 26 --lib $androidJar --output "$build\dex" "$build\classes.jar" $ZxingJar
if ($LASTEXITCODE) { throw 'd8 failed' }
if (-not (Test-Path "$build\dex\classes.dex")) { throw 'classes.dex not produced' }

Write-Host '[5/7] package classes.dex into APK'
Add-Type -AssemblyName System.IO.Compression.FileSystem
Copy-Item "$build\base.apk" "$build\unsigned.apk" -Force
$zip = [System.IO.Compression.ZipFile]::Open("$build\unsigned.apk", 'Update')
try {
    [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, "$build\dex\classes.dex", 'classes.dex', 'Optimal')
} finally { $zip.Dispose() }

Write-Host '[6/7] zipalign'
& "$bt\zipalign.exe" -p -f 4 "$build\unsigned.apk" "$build\aligned.apk"
if ($LASTEXITCODE) { throw 'zipalign failed' }

Write-Host '[7/7] sign'
$ksDir = Join-Path $root 'keystore'
$ks = Join-Path $ksDir 'pcremote-release.jks'
New-Item -ItemType Directory -Force -Path $ksDir | Out-Null
$ksPass = $env:AILANCHER_KS_PASS
$keyPass = $env:AILANCHER_KEY_PASS
$signProps = Join-Path $ksDir 'signing.properties'
if (Test-Path $signProps) {
    foreach ($line in Get-Content -LiteralPath $signProps -Encoding UTF8) {
        if ($line -match '^\s*ksPass\s*=\s*(.+?)\s*$' -and -not $ksPass) { $ksPass = $Matches[1] }
        if ($line -match '^\s*keyPass\s*=\s*(.+?)\s*$' -and -not $keyPass) { $keyPass = $Matches[1] }
    }
}
if (-not $keyPass) { $keyPass = $ksPass }
if (-not $ksPass) { throw '缺少签名口令：设置环境变量 AILANCHER_KS_PASS/AILANCHER_KEY_PASS，或创建本地未跟踪的 keystore\signing.properties（ksPass/keyPass）。' }
if (-not (Test-Path $ks)) {
    & "$jdk\bin\keytool.exe" -genkeypair -keystore $ks -alias pcremote -keyalg RSA -keysize 2048 `
        -validity 10000 -storepass $ksPass -keypass $keyPass `
        -dname 'CN=PC Remote, OU=PCRemote, O=chinggu, L=Shenyang, ST=Liaoning, C=CN'
    if ($LASTEXITCODE) { throw 'keytool failed' }
}
& "$bt\apksigner.bat" sign --ks $ks --ks-key-alias pcremote --ks-pass "pass:$ksPass" --key-pass "pass:$keyPass" `
    --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false `
    --out $Output "$build\aligned.apk"
if ($LASTEXITCODE) { throw 'apksigner sign failed' }

Write-Host "`n== verify =="
& "$bt\apksigner.bat" verify --verbose --print-certs $Output
if ($LASTEXITCODE) { throw 'apksigner verify failed' }
& "$bt\zipalign.exe" -c -v 4 $Output | Select-Object -Last 2
& "$bt\aapt2.exe" dump badging $Output | Select-String -Pattern '^package:|^sdkVersion|^targetSdkVersion|^uses-permission|application-label:|launchable-activity' | ForEach-Object { $_.Line }
Get-FileHash $Output -Algorithm SHA256 | ForEach-Object { "SHA256: $($_.Hash)" }
"APK: $Output ($([math]::Round((Get-Item $Output).Length/1KB)) KB)"

