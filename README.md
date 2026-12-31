# AILancher-Android

AILancher 的 Android：**不在电脑前，也能操控 Windows 上的 AILancher**——看服务状态、启停服务、看资源占用，必要时直接进入远程桌面。

配套 Windows：[AILancher](https://github.com/zkfpk6/AILancher)（Windows，Rust / GPUI；先装 Windows 并开启远程控制，Android 才有可连的主机） · 文档索引：[docs/00_索引.md](docs/00_索引.md)

## 它解决什么问题

AILancher 在电脑上管着一堆本地服务。但人不可能一直坐在电脑前：服务挂了想重启一下、模型跑完想看看显存/内存、睡前想确认电脑还在正常工作，或者需要直接操作一下桌面。

这个 Android 客户端就是 AILancher 的随身控制台：

- **扫码即连**：扫 Windows 远程控制页的二维码，或粘贴一条 `ailauncher://p/...` 短链接；
- **远程看状态、管服务**：五页控制台覆盖概览、服务、资源、远程、设置；
- **必要时操作桌面**：原生全屏远程画面，支持触控手势、键盘输入与指针模式；
- **多网络自动选路**：同一台电脑可能有 Wi-Fi、EasyTier、Tailscale 多个地址，手机自动挑延迟最低的。

## 使用场景举例

- **躺在客厅 / 床上**：打开 App 看电脑 CPU、内存、GPU、服务状态；发现某个服务停了，直接在手机上调起并重启。
- **模型 / 任务跑完**：看显存和进程占用；点「释放内存」清理工作集。
- **临时需要电脑**：进入远程桌面，用触控手势点按、拖动、滚动，或切到指针模式像触控板一样移动光标。
- **离开家里的网络**：先在电脑和手机上都启动 EasyTier 或 Tailscale，再扫码配对；虚拟网卡地址会自动进入端点列表，手机按同网段与延迟自动选择。
- **画面卡顿**：在远程页底部点「画面」，切到固定 720p / 30fps，或交给自适应模式自动升降档。

## 界面截图

<p align="center">
  <img src="docs/assets/android-devices.png" alt="AILancher Android 设备列表：按电脑名显示已配对电脑" width="240" />
  <img src="docs/assets/android-console.png" alt="AILancher Android 五页控制台概览页" width="240" />
</p>

<p align="center">
  <sub>左：设备列表显示电脑名而不是 IP，列出地址数量和自动选择延迟；右：五页控制台总览，查看主机状态与 CPU / 内存 / GPU / 网络 / 磁盘。</sub>
</p>

<p align="center">
  <img src="docs/assets/android-services.png" alt="AILancher Android 服务页：查看服务并启停" width="240" />
  <img src="docs/assets/android-endpoints.png" alt="AILancher Android 设置页：连接端点与延迟，可手动切换" width="430" />
</p>

<p align="center">
  <sub>左：服务页支持搜索、筛选与启停；右：设置页列出每个 IP:port 的延迟，可手动切换端点。</sub>
</p>

<p align="center">
  <img src="docs/assets/android-service-log.png" alt="AILancher Android 独立服务日志页：实时输出与回到底部" width="240" />
</p>

<p align="center">
  <sub>服务日志是独立画面：等宽深色输出区、每秒增量拉取，向上翻自动暂停跟随并给出「回到底部」。</sub>
</p>

## 核心功能

### 1. 配对与多端点自动选择

- 首次启动是整屏配对门：**扫描二维码 / 粘贴配对链接 / 从图片识别**，也可接收其他 App 分享的链接。
- 配对链接为 AILancher 自有协议：`ailauncher://p/<base64url>`，包体是 `[version][key:16][IPv4×N]`，非明文显示；3 个地址约 54 字符。
- 扫码后保存全部端点；每次连接或断线重试：**先筛与手机同网段的端点 → 700ms 并行 TCP 探测 → 选择最低延迟**；同网段不可达再试其他端点。
- 连接成功后，电脑地址变化会静默同步到手机并重写本地记录；同一台电脑按 key 识别，地址或主机名变化不会多出一台设备。
- 设备列表显示电脑名（如 ZKF），不显示 IP。

### 2. 五页手机控制台

通过端到端加密通道复用 Windows AILancher 的能力：

- **概览**：主机名、在线状态、CPU / 内存 / GPU / 网络 / 磁盘 / 服务数，运行中服务，释放内存。
- **服务**：搜索与筛选服务，启动 / 停止 / 重启，查看日志、只读配置与 Web 页面。
- **资源**：CPU / 内存 / 网络汇总，进程 Top 80，排序与受保护的结束进程。
- **远程**：进入全屏远程桌面。
- **设置**：当前电脑、全部连接端点 `IP:port` 与延迟、手动切换端点、复制链接、解除配对与安全说明。

### 3. 全屏远程桌面

- 远程画面全屏铺满，顶部小把手点开工具条：关闭 / 状态 / 指针 / 适应·铺满·1:1 / 旋转 / 按键；左下角键盘键，底部按键页包含「画面 / 断开 / 收起」。
- **触控手势**：轻点=左键单击，长按=右键，按住拖动=拖拽，双指上下滑=滚轮，双指捏合=缩放，双指拖动=平移，双击=放大/还原；指针模式为触控板式相对移动。
- **画面参数由手机侧决定**：底部「画面」打开设置——模式为自适应（默认）或固定；分辨率 360p / 540p / 720p / 1080p（16:9，640×360 至 1920×1080）；帧率 15 / 30 / 45 / 60 fps。自适应按实测帧率与延迟自动升降档，Windows 只执行并回显。
- **端到端加密**：P-256 ECDH + HKDF-SHA256 + AES-256-GCM；仅直连，不内置中继。跨网络请先使用 EasyTier 或 Tailscale 组网。

## 下载与安装

前往 [AILancher-Android Releases](https://github.com/zkfpk6/AILancher-Android/releases/latest) 下载最新 APK。这个 APK 只是控制器，被控的电脑需要先装 Windows [AILancher](https://github.com/zkfpk6/AILancher/releases/latest)（Windows 的 Release 只发布 Windows zip，不含 APK）。

在 Windows「远程控制」页也可以直接扫码下载本 App，不用另开浏览器。

```powershell
& 'C:\Program Files\Netease\MuMu\nx_main\adb.exe' install -r ..\build\android\release\AILancher-Mobile-2.2.0.apk
# 或手动把 APK 传到手机安装；首次安装需允许「安装未知来源应用」
```

| 项 | 值 |
|---|---|
| 包名 | `chinggu.pcremote` |
| 应用名 / 图标 | **AILancher**（与 PC 版一致） |
| 当前版本 | 2.2.0（versionCode 11） |
| minSdk / targetSdk | 26（Android 8.0）/ 34（Android 14） |
| 实现 | 纯 Java，无 AndroidX / Compose；`org.json` + `zxing-core-3.5.3` |

## 快速开始

1. 电脑装 [AILancher](https://github.com/zkfpk6/AILancher/releases/latest)，打开后左侧「远程控制」→ 打开「开启远程控制」（默认关闭；打开后才监听端口、抓屏、出码）。
2. 手机打开 AILancher，点「扫描二维码」，对准 PC 页面上的二维码；或复制短链接后在配对门粘贴。
3. 进入设备列表，点电脑名进入五页控制台；需要操作桌面时点「打开远程桌面」。
4. 远程页底部点「画面」可按当前网络情况选择自适应或固定分辨率 / 帧率。
5. 若电脑和手机不在同一网络，先在两端启动 EasyTier 或 Tailscale，再重新配对或等待地址自动同步。

## 源码与构建

本目录 `E:\AILancher\android-source` 是独立 Git 仓库 `AILancher-Android` 的本地工作区；构建产物和工具链放在同级 `E:\AILancher\build`，不进 Git。

```powershell
.\build.ps1            # 默认输出 ..\build\android\release\AILancher-Mobile-2.2.0.apk
```

`build.ps1` 全流程：`aapt2 compile` → `aapt2 link` → `javac` → `jar` → `d8` → 写入 `classes.dex` → `zipalign` → `apksigner sign`（v1+v2+v3）→ `apksigner verify` / `aapt2 dump badging` / 打印 SHA-256。签名口令来自环境变量 `AILANCHER_KS_PASS` / `AILANCHER_KEY_PASS` 或本地未跟踪的 `keystore\signing.properties`，不写入仓库。

代码结构见文末文档索引；主要入口：`MainActivity`（配对门 + 设备列表）、`DashboardActivity`（五页控制台）、`RemoteActivity` / `RemoteView`（远程画面与手势）、`RemoteClient` / `ControlClient`（连接循环、端点选择与业务帧）、`StreamSettings`（画面参数）。

## 验证与边界

- 已通过 `apksigner verify`（v1/v2/v3）、`zipalign -c -v 4`、`aapt2 dump badging`。
- MuMu 模拟器（Android 15，2026-12-30）实测：扫码 / 粘贴短链接配对、设备列表按电脑名合并、EasyTier 地址同步、五页控制台、服务启停 / 日志 / 释放内存、远程页手势与画面参数固定 720p·30fps 后 PC 回显。
- ⚠️ 未在真实安卓手机安装验证；真机相机实时扫码、系统输入法可见性、真实双指手势未实测。
- ⚠️ 自签名发布密钥，未经应用商店审核；更换 keystore 需卸载旧版再安装。

## 文档

- [文档索引](docs/00_索引.md)
- [非功能与约束](docs/02_要件定义/F-00_非功能与约束.md)
- [配对与设备](docs/02_要件定义/F-01_配对与设备.md)
- [五页控制台](docs/02_要件定义/F-02_五页控制台.md)
- [远程画面与控制](docs/02_要件定义/F-03_远程画面与控制.md)
- [v2.2.0 版本说明](docs/versions/v2.2.0.md) · [更新日志](docs/CHANGELOG.md)
