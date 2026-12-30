# AILancher-Android · 原生客户端（APK 2.0.0）

独立仓库：https://github.com/zkfpk6/AILancher-Android · 文档索引：[docs/00_索引.md](docs/00_索引.md)

AILancher v2.0.0「远程控制」的手机端。**原生 Android App，不是 WebView 壳**：手机端按 Alma 安卓端的信息架构重做——首次启动是整屏配对门（扫描二维码 / 粘贴配对链接），配对后是「设备」列表与五页控制台（概览 / 服务 / 资源 / 远程 / 设置）；远程画面全屏，底部按键页提供「画面」按钮在手机侧设置分辨率与帧率。抓屏、输入注入、端到端加密、配对全部在 PC 侧 AILancher 完成，手机只负责显示与采集输入；仅直连，不内置中继。

## 产物

| 项 | 值 |
|---|---|
| 安装包 | `..\build\android\release\AILancher-Mobile-2.0.0.apk`（约 357 KB） |
| 包名 | `chinggu.pcremote` |
| 应用名 | **AILancher**（与 PC 一致；启动器与配对门图标使用 PC `app.ico` 同源图标） |
| 版本 | 2.0.0 (versionCode 9) |
| minSdk / targetSdk / compileSdk | 23（Android 6.0）/ 34（Android 14） |
| 语言/依赖 | 纯 Java（无 AndroidX/Compose），`org.json` + `zxing-core-3.5.3` |
| 签名 | v1 + v2 + v3 均通过 `apksigner verify`；自签名证书 `CN=PC Remote, OU=PCRemote, O=chinggu`（10000 天） |
| 密钥库 | 本地 `keystore\pcremote-release.jks`（alias `pcremote`，不进仓库；口令来自环境变量或本地未跟踪的 `keystore\signing.properties`） |

权限：`INTERNET / ACCESS_NETWORK_STATE / ACCESS_WIFI_STATE / VIBRATE / WAKE_LOCK / CAMERA`（相机 `required=false`，没相机仍可用图片识别）。

## 本地目录规则

本目录 `E:\AILancher\android-source` 是独立 Git 仓库 `AILancher-Android` 的本地工作区；构建产物与工具链仍放在同级 `E:\AILancher\build`，不进 Git。

- `E:\AILancher\android-source`：只放 Android 源码、资源、构建脚本和签名（本目录），不放 `build/`、`dist/`、APK。
- `E:\AILancher\win-source`：Windows（Rust/GPUI）源码与文档。
- `E:\AILancher\build`：构建产物、工具链、测试证据与笔记。本工程用到的：
  - `build\toolchain\android`：便携 JDK 17 / build-tools 34 / platform-34 / zxing；
  - `build\android\build`：`build.ps1` 每次重建的中间产物；
  - `build\android\release`：当前版本 APK（只保留最新版本）；
  - `build\win\release`：Windows 当前版本发布件（只发 zip）；
  - `build\evidence\v2.0.0\remote-test`：当前版本测试证据。
- `E:\AILancher\app`：用户自用目录，不读写、不清理。
- **永远只保留最新版本**：旧版本 APK、旧构建缓存、旧测试证据一律清理；新版本发布时替换 `build\android\release` 中旧文件（详见 `..\build\README.md`）。

## 安装

```powershell
& 'C:\Program Files\Netease\MuMu\nx_main\adb.exe' install -r ..\build\android\release\AILancher-Mobile-2.0.0.apk
# 或使用 install.ps1（默认读取 ..\build\android\release 下的 APK；先 adb install，再可选立即用链接启动）
.\install.ps1
.\install.ps1 -Url 'ailauncher://p/<短链接编码>'
```

也可以把 APK 传到手机（微信/网盘/数据线）手动安装；首次安装需允许「安装未知来源应用」。

## 用法

1. PC 上打开 AILancher → 侧栏「远程控制」→ 打开「开启远程控制」（默认关闭，开启后才启动监听/抓屏/出码服务）。PC 会枚举全部已启用 IPv4 网卡（含 EasyTier / Tailscale 虚拟网卡）并实时刷新地址、二维码与短链接；跨网请先使用 EasyTier 或 Tailscale。
2. 手机首次打开 **AILancher**：整屏配对门，任选一种：
   - **扫描二维码**（推荐）：点绿色大按钮，对准 PC 页面上的配对二维码；
   - **粘贴配对链接**：粘贴 `ailauncher://p/<base64url>` 短链接；
   - **从图片识别**：扫码页底部的「从图片识别」，选二维码截图（无相机的模拟器也能配对）；
   - 其他 App 把链接**分享**到 AILancher。
3. 配对成功后保存链接内全部端点并进入「设备」列表（显示电脑名，如 ZKF）。点设备卡即连；右上 `＋` 或「＋ 添加设备」继续添加。长按设备卡可删除。
4. 每次连接与断线重试：先筛与手机同网段的端点，700ms 并行 TCP 探测选最低延迟；同网段全失败再测其余端点。连接成功后 PC 会静默同步地址变化，手机按链接内 code 合并设备，不新增重复电脑。
5. 设置页「连接端点」显示全部 `IP:port` 与延迟，可点击手动切换并立即重连（仅本次会话生效，不持久化）。底部五个标签：概览 / 服务 / 资源 / 远程 / 设置。
6. 远程页：画面全屏，顶部小把手点开工具条；底部按键页含「画面 / 断开 / 收起」，点「画面」打开「画面参数（手机侧设置）」：自适应（默认）/ 固定、360p/540p/720p/1080p（16:9）、15/30/45/60 fps；选择即保存并下发 PC（PC 不设画质档位）。返回键退出远程页。

## 远程页交互（参考 Alma）

| 操作 | 效果 |
|---|---|
| 顶部把手轻点 | 展开 / 收起工具条（展开后 4 秒自动收起） |
| 轻点画面 | 左键单击（触摸模式） |
| 长按 550ms | 右键单击 |
| 按住 250ms 后拖动 | 按住左键拖拽 |
| 双指上下滑 | 滚轮 |
| 双指捏合 | 本地缩放 1–4× |
| 缩放后双指拖动 | 平移画面 |
| 双击 | 放大 / 还原 |
| 工具条「指针」 | 触控板式指针：单指相对移动光标，轻点在光标处单击 |
| 工具条「适应/铺满/1:1」 | 显示模式循环：整屏可见 / 裁边铺满 / 原始像素 |
| 工具条「旋转」 | 横屏 / 竖屏切换 |
| 工具条「按键」 | Esc、Tab、⏎、Ctrl 锁存、Alt、←↑↓→、画面、断开、收起 |
| 左下角键盘键 | 隐藏 `EditText` 调系统输入法；文字走 Unicode `text` 帧，DEL/ESC/TAB/方向键/Enter 走 `key` 帧 |

## 五页控制台

- **概览**：连接状态、主机名、版本、CPU/内存/电量等摘要，刷新。
- **服务**：查看 PC 服务列表与状态，可启停并查看日志/配置。
- **资源**：进程 Top、内存占用、释放内存、结束进程保护。
- **远程**：远程画面入口与连接控制。
- **设置**：配对链接、连接端点（全部 IP 与延迟，可手动切换仅本次会话）、断开/删除设备等。

## 代码结构

```
src\chinggu\pcremote\MainActivity.java       配对门 + 设备列表 + 深链/分享/扫码回传/粘贴链接
src\chinggu\pcremote\DashboardActivity.java  五页控制台（概览/服务/资源/远程/设置）
src\chinggu\pcremote\RemoteActivity.java     全屏远程页：把手/工具条/键盘键/按键页/画面参数/指针/显示模式
src\chinggu\pcremote\RemoteView.java         原生画布（Bitmap/Canvas，fit/fill/1:1/zoom/pan）+ 手势 + 指针模式
src\chinggu\pcremote\RemoteClient.java       连接循环、退避重连、多端点探测/切换、握手看门狗、ping、画面帧、输入发送
src\chinggu\pcremote\ControlClient.java      控制台 `ctl` 业务帧
src\chinggu\pcremote\StreamSettings.java     画面参数（自适应/固定、360p–1080p、15/30/45/60fps）
src\chinggu\pcremote\EndpointSelector.java   同网段优先 + 700ms 并行 TCP 探测最低延迟
src\chinggu\pcremote\Target.java             配对目标模型（短链接解码、code、名称、全部端点）
src\chinggu\pcremote\Prefs.java              SharedPreferences JSON（设备与端点持久化）
src\chinggu\pcremote\E2e.java                P-256 ECDH + HKDF-SHA256 + AES-256-GCM
src\chinggu\pcremote\Ws.java                 手写 WebSocket 客户端
src\chinggu\pcremote\ScanActivity.java       扫码页：相机预览解码 + Photo Picker 图片识别
src\chinggu\pcremote\Ui.java                 原生控件/配色工具
AndroidManifest.xml                          权限、相机 feature、分享/深链 intent-filter
build.ps1 / install.ps1                      构建（输出到 ..\build\android\release）/ adb 安装
docs\                                        阶段化文档（00 索引 / 02 要件 / 03 基本设计 / 04 详细设计 / 05 追溯 / 06 测试 / 07 决策 / versions）
LICENSE                                      MIT License
keystore\pcremote-release.jks                本地发布签名（不进仓库）
```

本仓库为独立的 `AILancher-Android` 仓库（与 Windows 仓库 `AILancher` 分离），发布只包含 Android APK；Windows 的发布只发布 Windows zip。共通规范见 `E:\AILancher\RULES.md`、`E:\AILancher\SOP.md`、`E:\AILancher\RELEASE.md`。

## 重新构建（无需 Android Studio / Gradle）

```powershell
.\build.ps1            # 默认输出 ..\build\android\release\AILancher-Mobile-2.0.0.apk，中间产物在 ..\build\android\build
```

`build.ps1` 全流程：`aapt2 compile` → `aapt2 link`（生成 R.java）→ `javac -source 8 -target 8` → `jar` 打包全部 class → `d8 --release --min-api 23 --lib android.jar`（含 ZXing class）→ `classes.dex` 写入 APK → `zipalign -p -f 4` → `apksigner sign`（v1+v2+v3）→ `apksigner verify` / `aapt2 dump badging` / 打印 SHA-256。d8 之前先打 `classes.jar`，避免 class 太多触发 Windows 命令行长度限制。

依赖同级 `..\build\toolchain\android` 的便携工具链（官方包解压，未写系统 PATH/注册表）：

```
..\build\toolchain\android\jdk\jdk-17.0.21.1+2                  Microsoft OpenJDK 17.0.21.1
..\build\toolchain\android\build-tools\android-14              Android SDK Build-Tools 34.0.0
..\build\toolchain\android\platform-34\android-34\android.jar  Android Platform 34
..\build\toolchain\android\libs\zxing-core-3.5.3.jar           ZXing 3.5.3 core
```

## 协议与安全

- 配对短链接：`ailauncher://p/<base64url>`，包体 `[version][key:16][IPv4×N]`（v1 默认端口 51820，v2 带自定义端口），非明文、可还原，不依赖服务器；3 地址约 54 字符。
- WebSocket 直连路径：`ws://<IP>:<端口>/ws`（仅直连，无中继）。
- 内层：明文 `hi{epk,n,bin:1,k}` → 宿主 `hi{epk,n,cr}` → 手机 `ok{ci}` → ready；之后所有帧为 AES-256-GCM 密文二进制帧（`{t:"screen",seq,w,h}` + JPEG、`status`、`ping/pong`、`pointer`、`wheel`、`key`、`text`、`stream`）。
- 密钥：P-256 ECDH（SPKI 头 + 65 字节裸点）→ HKDF-SHA256（salt=配对链接 code）→ AES-256-GCM，nonce = 4×0x00 ‖ counter BE64，1024 帧滑动窗口；`k` 与 `pairing-replaced` 证明算法与 PC 端 `crypto.rs` 一致。
- 所有输入发送在独立发送线程完成；主线程只更新 UI，`onDestroy` 只关 socket 不写 Close 帧。

## 验证记录与边界

- ✅ `apksigner verify`：v1/v2/v3 全部通过；`zipalign -c -v 4` 通过。
- ✅ `aapt2 dump badging`：`versionCode='9' versionName='2.0.0'`、`sdkVersion:'23'`、`targetSdkVersion:'34'`、label「AILancher」、launchable-activity `MainActivity`、含 `CAMERA` 权限。
- ✅ MuMu 模拟器实测（Android 15，1440×2560，2026-12-30）：
  - 清数据后扫码/粘贴短链接可配对，设备列表按电脑名合并为 1 台电脑（ZKF），显示全部地址数与自动选择延迟；
  - EasyTier 启停后 PC 地址实时变化并静默同步，设置页地址数量随之更新；
  - 五页控制台（概览/服务/资源/远程/设置）可切换，服务启停/详情日志/释放内存已实测；
  - 远程页默认只显示顶部把手与左下键盘键；底部按键页含「画面·自适应」；点「画面」打开手机侧画面参数对话框，自适应默认 1080p·45fps，固定 720p·30fps 后 PC 回显一致；
  - 轻点/拖拽/指针模式/适应→铺满/旋转/系统输入法均已实测。
- ⚠️ 未在真实安卓手机安装验证；真机相机实时扫码、系统输入法可见性、双指滚动/捏合未实测（MuMu 无摄像头、无真实双指注入）。
- ⚠️ 签名为自签名发布密钥，未经应用商店审核；换 keystore 需卸载旧版再装。

## 测试辅助（`..\build\evidence\v2.0.0\remote-test\`）

- `fake-host.mjs [port] [code]`：假宿主，轮播合成帧；不注入真实桌面，用于验证原生渲染与手势。
- `MakeQr.java` + 二维码图片：用 ZXing 生成测试二维码，push 到 `/sdcard/Pictures/` 后可在「从图片识别」里选。
- 真机调试：`adb logcat -s PCRemote` 可看到连接/握手/发送异常日志。
