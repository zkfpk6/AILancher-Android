# AILancher-Android

AILancher 的 Android 客户端：**不在 Windows 旁，也能操控 Windows 上的 AILancher**——看服务状态、启停服务、看资源占用，必要时直接进入远程桌面。

配套 Windows：[AILancher](https://github.com/zkfpk6/AILancher)（Rust / GPUI；先装 Windows 并开启远程控制，Android 才有可连的主机） · 文档索引：[docs/00_索引.md](docs/00_索引.md)

## 它解决什么问题

AILancher 在 Windows 上管着一堆本地服务。但人不可能一直守在机器前：服务停了想处理一下、模型跑完想看看显存/内存、睡前想确认机器还在正常工作，或者需要直接操作一下桌面。

这个 Android 客户端就是 AILancher 的随身控制台：

- **扫码即连**：扫 Windows 远程控制页的二维码，或粘贴 `ailauncher://p/...` 短链接（旧 `ailauncher://pair?...` 长链接仍可识别）；
- **远程看状态、管服务**：五页控制台覆盖概览、服务、资源、远程、设置；
- **必要时操作桌面**：远程 tab 先给低清只读预览，轻触进入原生全屏画面：屏幕触控 / 鼠标指针 + 虚拟鼠标浮层、键盘抽屉（输入法 / 快捷键 / 电脑键盘）、显示设置（帧率 7 档 15–144 + 画质 5 档 自动/省流/高清/超清/原画 + 自定义码率，仅在全屏会话内调）；
- **多网络自动选路**：同一台 Windows 可能有 Wi-Fi、EasyTier、Tailscale 多个地址，Android 自动挑延迟最低的。

## 使用场景举例

- **躺在客厅 / 床上**：打开 App 看 CPU、内存、GPU 与服务状态；概览直接列出运行中的服务，可停止或进详情看日志。
- **模型 / 任务跑完**：看显存、3D 占用与共享内存；点「释放内存」清理工作集。
- **临时需要这台机器**：远程 tab 的低清预览先确认画面，再轻触进入全屏，用触控手势点按、拖动、滚动，或切到指针模式像触控板一样移动光标。
- **离开家里的网络**：先在 Windows 和 Android 上都启动 EasyTier 或 Tailscale，再扫码配对；虚拟网卡地址会自动进入端点列表，按同网段与延迟自动选择。
- **画面卡顿 / 不够清晰**：进入全屏会话 → 操作 →「显示」，帧率 15 / 30 / 45 / 60 / 90 / 120 / 144 七档横向滑动可选；画质预设 自动 / 省流 3M（540p）/ 高清 8M（720p）/ 超清 14M（1080p）/ 原画 30M（1080p），或自定义码率 500 kbps–30 Mbps；选预设即为固定档，档位「自动」走自适应（默认关闭）。设置页不再提供画质项。
- **白天 / 夜里两种观感**：设置 → 外观，跟随系统或手动浅色 / 深色，再挑紫 / 蓝 / 绿 / 橙一套主色；英文界面在语言卡里切。

## 界面截图

<p align="center">
  <img src="docs/assets/android-devices.png" alt="AILancher Android 设备列表：按主机名显示已配对设备" width="240" />
  <img src="docs/assets/android-console.png" alt="AILancher Android 概览页：连接地址与 CPU / 内存 / 网络 / GPU" width="240" />
</p>

<p align="center">
  <sub>左：设备列表显示主机名而不是 IP，同一台机器只保留一条；右：概览页回显当前连接地址与四项指标。</sub>
</p>

<p align="center">
  <img src="docs/assets/android-services.png" alt="AILancher Android 服务页：查看服务并启停" width="240" />
  <img src="docs/assets/android-resources.png" alt="AILancher Android 资源页：CPU / 内存 / 显卡三磁贴，显卡保留显存、3D 与共享内存" width="240" />
</p>

<p align="center">
  <sub>左：服务页支持搜索、筛选、启停与检查更新；右：资源页 CPU / 内存 / 显卡三种资源五个磁贴，一行两张，显卡保留专用显存、3D 与共享内存，进度条圆角完整裁剪。</sub>
</p>

<p align="center">
  <img src="docs/assets/android-service-log.png" alt="AILancher Android 独立服务日志页：实时输出与回到底部" width="240" />
  <img src="docs/assets/android-appearance.png" alt="AILancher Android 外观设置：主题与主色" width="240" />
</p>

<p align="center">
  <sub>左：服务日志是独立画面，等宽输出区、每秒增量拉取、向上翻自动暂停跟随；右：浅色 / 深色与四套主色。</sub>
</p>

<p align="center">
  <img src="docs/assets/android-english.png" alt="AILancher Android 英文界面" width="240" />
</p>

<p align="center">
  <sub>英文界面：语言卡切换后全部文案与单位一起变，不留中文回落。</sub>
</p>

## 核心功能

### 1. 配对与多端点自动选择

- 首次启动是整屏配对门：**扫描二维码 / 粘贴配对链接 / 从图片识别**，也可接收其他 App 分享的链接。
- 配对链接为 AILancher 自有协议：`ailauncher://p/<base64url>`，包体是 `[version][key:16][IPv4×N]`（最多 16 个同端口 IPv4 端点），非明文显示；Windows 2.5.2 起只生成这一种短链接，旧的 `ailauncher://pair?k=<code>&p=<port>&e=<host[:port],...>` 仅保留解析兼容。
- 扫码、粘贴、深链统一校验：必须为 `ailauncher` scheme、非 `open` 主机、`k/c` 为 16 或 32 字节 base64url；非法二维码或链接直接提示，不写入设备列表。
- 扫码后保存全部端点；每次连接或断线重试：**先筛与 Android 同网段的端点 → 700ms 并行 TCP 探测 → 选择最低延迟**；同网段不可达再试其他端点。
- 连接成功后，Windows 地址变化会静默同步到 Android 并重写本地记录；同一台机器按访问密钥与 `IP:端口` 识别，不会多出一条重复设备。
- 设备列表显示主机名（如 ZKF），不显示裸 IP；同一台机器只保留一条记录。

### 2. 五页控制台

通过端到端加密通道复用 Windows AILancher 的能力：

- **概览**：主机名、在线状态与当前连接地址，CPU / 内存 / 网络 / GPU 四张指标卡；运行中服务直接列出，可停止或进详情，不再跳转服务页。
- **服务**：搜索与筛选，启动 / 停止，检查更新与全部更新，进入详情；点「启动」自动跳到日志页。启停只操作单个服务，不重启 Windows 本体。
- **资源**：CPU / 内存 / 显卡三种资源五个磁贴，一行两张：CPU、内存、GPU 3D、专用显存、共享内存；显卡信息栏保留型号 / 温度 / 功耗。下方网络汇总，磁盘按两列排列，显示活动时间与容量 / 读写，进程 Top 80 与结束进程。
- **远程**：页面自带低清只读预览（固定 360p / 30fps，不写全局画质设置），轻触预览进入全屏远程桌面；离开页面自动停预览。
- **设置**：自动选择或手动指定端点（`IP:端口` 列表带彩色延迟圆点与选中态）、测速、读取 Windows 设置（Token / 镜像站同步，只读回显）、安装 Windows 本体更新、语言（中文 / English）、外观（主题与主色）、关于与自动检查更新。Windows 更新由 Android 触发：下载并替换程序后 Windows 自动重启，客户端自动重连。

### 3. 主题与国际化

- 外观卡：跟随系统 / 浅色 / 深色 × 紫 / 蓝 / 绿 / 橙；切换后就地换肤，不重建页面、不中断连接、不丢滚动位置，状态栏与导航栏图标自动明暗。
- 语言卡：简体中文 / English，全量文案与单位（分钟 / 小时 / 天）随语言切换。

### 4. 全屏远程桌面

- **会话外壳按 参考远程会话 重做（v2.8.0）**：首屏只有 40dp 圆形悬浮球，点开为右侧竖排 4 项工具条（操作 / 键盘 / 显示桌面 / 展示所有窗口），3 秒无操作自动收起；横屏工具条略宽，面板变右侧抽屉。
- **深色控制中心**：点「操作」弹出；根页含快捷条（退出远控 / 旋转屏幕 / 声音 / 小窗模式）、「屏幕触控 / 鼠标指针」页签、三个开关（平板触控模式 / 虚拟鼠标 / 显示鼠标按键）与四个入口（显示 / 安全 / 外设 / 更多）；二级页含连接信息（实时延迟 / 帧率 / 远端画面 / 码率 / 地址）、远程结束后锁屏、被控端静音、外设连接状态（键盘 / 鼠标 / 手柄 / 麦克风）与自动隐藏工具栏；返回键逐级回退。
- **虚拟鼠标**：开启后出现 36dp 白球，点开为按 参考 `w.xml` 几何移植的 156×119dp 浅蓝面板（左键 / 右键 / 滚轮 / 中键 / 掌托 / 指针 / 关闭）；掌托或左键拖动移动 PC 光标，滚轮按步进滚动，左右中键独立按下/抬起；关闭或销毁时释放锁存按键。
- **触控与指针**：轻点=左键，长按=右键，按住拖动=拖拽，双击=两次真点击；双指滑动按手指间距是否变化自动判为滚动或缩放；指针模式为触控板式相对移动。
- **键盘抽屉**：实底 `#111114` 面板，顶部紧凑页签「输入法 / 快捷键 / 电脑键盘」，三页共用高度切换不跳动；输入法只发增量文本、删除发 Backspace；快捷键含 Win+D / Win+Tab / Ctrl+Shift+Esc 与 Ctrl/Alt 锁存；电脑键盘为完整虚拟键盘；返回键先收键盘。
- **显示设置**（只在全屏会话「操作 → 显示」，设置页无远程画面项）：帧率 7 档 15 / 30 / 45 / 60 / 90 / 120 / 144（横向滚动 chip，超出屏宽可滑到 144）；画质预设 5 档 自动 / 省流 3M（540p）/ 高清 8M（720p）/ 超清 14M（1080p）/ 原画 30M（1080p），或自定义码率 500 kbps–30 Mbps；实际编码高度按码率换算（≥12M→1080p，≥6M→720p，≥2.8M→540p，否则 360p），由 Windows 端编码质量闭环逼近。
- **端到端加密**：P-256 ECDH + HKDF-SHA256 + AES-256-GCM；仅直连，不内置中继。跨网络请先使用 EasyTier 或 Tailscale 组网。
## 下载与安装

前往 [AILancher-Android Releases](https://github.com/zkfpk6/AILancher-Android/releases/latest) 下载最新 APK。这个 APK 只是控制器，被控的机器需要先装 Windows [AILancher](https://github.com/zkfpk6/AILancher/releases/latest)（Windows 的 Release 只发布 Windows zip，不含 APK）。

在 Windows「远程控制」页下方的「Android 客户端」卡可直接扫 140×140 下载二维码，或点「下载 APK」/「复制下载链接」跳到本仓库 Release 下载页；上方 188×188 二维码只用于已装 App 的手机扫码配对。

```powershell
& 'C:\Program Files\platform-tools\adb.exe' install -r ..\build\android\release\AILancher-Mobile-2.8.0.apk
# 或手动把 APK 传到 Android 设备安装；首次安装需允许「安装未知来源应用」
```

| 项 | 值 |
|---|---|
| 包名 | `chinggu.pcremote` |
| 应用名 / 图标 | **AILancher**（与 Windows 版一致） |
| 当前版本 | 2.8.0（versionCode 18） |
| minSdk / targetSdk | 26（Android 8.0）/ 34（Android 14） |
| 实现 | 纯 Java，无 AndroidX / Compose；`org.json` + `zxing-core-3.5.3` |

## 快速开始

1. Windows 装 [AILancher](https://github.com/zkfpk6/AILancher/releases/latest)，左侧「远程控制」→ 打开「开启远程控制」（默认关闭；打开后才监听端口、抓屏、出码）。
2. Android 打开 AILancher，点「扫描二维码」，对准 Windows 页面上的二维码；或复制短链接后在配对门粘贴。
3. 进入设备列表，点主机名进入五页控制台；需要操作桌面时切到「远程」tab，先看低清预览，轻触预览进入全屏。
4. 进入全屏会话后点悬浮球弹出工具条，点「操作」→「显示」，按当前网络选择帧率（7 档）与画质预设（自动 / 省流 / 高清 / 超清 / 原画）或自定义码率；Android 设置页不提供远程画面设置。
5. 若 Windows 与 Android 不在同一网络，先在两端启动 EasyTier 或 Tailscale，再重新配对或等待地址自动同步。

## 源码与构建

本目录 `E:\AILancher\android-source` 是独立 Git 仓库 `AILancher-Android` 的本地工作区；构建产物和工具链放在同级 `E:\AILancher\build`，不进 Git。

```powershell
.\build.ps1            # 默认输出 ..\build\android\release\AILancher-Mobile-2.8.0.apk（2.8.0 / 18）
```

`build.ps1` 全流程：先跑三道 UI 门禁（`tools\ui_guard.ps1` 禁颜色字面量与裸 divider、`tools\ui_contrast.ps1` 调色板对比度、`tools\ui_preflight.ps1` 登记的设计/检讨工件齐全）→ `aapt2 compile` → `aapt2 link` → `javac` → `jar` → `d8` → 写入 `classes.dex` → `zipalign` → `apksigner sign`（v2+v3；minSdk 26 不再需要 v1）→ `apksigner verify` / `zipalign -c` / `aapt2 dump badging` / 打印 SHA-256。签名口令来自环境变量 `AILANCHER_KS_PASS` / `AILANCHER_KEY_PASS` 或本地未跟踪的 `keystore\signing.properties`，不写入仓库。

代码结构见文末文档索引；主要入口：`MainActivity`（配对门 + 设备列表）、`DashboardActivity`（五页控制台）、`RemoteActivity`（远程会话调度）、`RemoteView`（画面与 参考 手势）、`RemoteSessionUi`（悬浮球/工具条/控制中心/二级页）、`VirtualMousePanelController` / `PointerMouseController`（虚拟鼠标与指针按键）、`RemoteKeyboardPane`（键盘抽屉）、`RemoteClient` / `ControlClient`（连接循环、端点选择与业务帧）、`StreamSettings`（画面参数）、`Theme` / `I18n`（主题与语言）。

## 验证与边界

- 已通过 `apksigner verify`（v2/v3）、`zipalign -c -v 4`、`aapt2 dump badging`（v2.8.0：`versionCode=18 versionName=2.8.0`，APK 525,545 字节，SHA-256 `4E97DE939E8522D05BA7ACBFEAFE0CDA2555DC6719C7BE946BB82E3D7E80A099`）。
- MuMu 模拟器（Android 15，2026-12-31）实测：扫码 / 粘贴短链接配对、设备去重、五页控制台、服务启停 / 日志 / 释放内存、浅色·深色 × 四套主色、中文 / English 切换、启动自动跳日志页、远程页手势与画面参数回显。
- MuMu 模拟器（Android 15，2027-01-02）v2.8.0 远程会话整体重写后实测（连本机 Windows 远程服务 51820）：竖屏首屏（触控模式无本地箭头）、悬浮球→竖屏底部 4 项工具条、控制中心根页、虚拟鼠标面板与把手绝对拖动（Windows 真实光标 `(0,835)` → `(1075,931)`）、鼠标指针模式 `PointerMouseController` 与绝对定位（`(700,700)` → Windows 光标 `(700,699)`）、键盘抽屉三页签、旋转横屏后右侧工具条 4 项全部在屏与右侧控制中心、PiP 进入；无 `FATAL EXCEPTION`；证据 `build\evidence\v2.8.0\rewrite_*`、报告 `build\notes\测试报告-v2.8.0-参考重做.md`。
- v2.8.0 未实测：虚拟鼠标左/右键点击、中键与滚轮对 Windows 窗口的实际效果；指针面板按键/滚轮条被控端效果；触控单指/双指手势逐项；控制中心二级页逐页复核；PiP 展开回全屏；声音 / 显示桌面 / 展示所有窗口 / 退出锁屏效果；真机双指与扫码；参考 中协议未提供能力的入口（按键映射 / 麦克风 / 文件传输 / 安全中转 / 自动解锁 / 指纹 / 隐私屏保）不显示。
- ⚠️ 未在真实 Android 设备安装验证；真机相机实时扫码、系统输入法可见性、真实双指手势未实测。
- ⚠️ 自签名发布密钥，未经应用商店审核；更换 keystore 需卸载旧版再安装。

## 文档

- [文档索引](docs/00_索引.md)
- [非功能与约束](docs/02_要件定义/F-00_非功能与约束.md)
- [配对与设备](docs/02_要件定义/F-01_配对与设备.md)
- [五页控制台](docs/02_要件定义/F-02_五页控制台.md)
- [远程画面与控制](docs/02_要件定义/F-03_远程画面与控制.md)
- [v2.8.0 版本说明](docs/versions/v2.8.0.md) · [更新日志](docs/CHANGELOG.md)
- [根因与防复发](docs/08_根因与防复发.md)

