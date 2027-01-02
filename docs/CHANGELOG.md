# AILancher-Android 更新日志（仅保留最新版本）

> 规则：本地只保留最新版本的更新日志与发布说明（当前 v2.7.0）；新版本发布时同步更新本文件、`docs/versions/v<版本>.md`、`build.ps1` 版本号与 README，并清理旧版本文档与旧 APK。

## v2.7.0（2027-01-02）

本版对准真实 UU 远程：远程画面参数只在全屏会话「操作 → 显示」里调，设置页去掉全部远程桌面相关设置；配套 Windows AILancher 2.5.3（远程控制页提供 Android 客户端下载二维码）。

### 设置页

- **删除「远程画面」整段**：`SettingsActivity` 移除 `addStreamCard()`（自适应开关 / 分辨率 / 帧率 / 预设全部不再出现在设置页），只保留 连接、语言、外观、Windows 同步（更新配置）、关于；类注释注明画质只在全屏会话「操作 → 显示」调整（A-ADR-018）。

### 全屏会话「显示」页（对齐 UU `RemoteDisplaySettingsFragment`）

- **帧率 7 档横向滚动 chip**：`fpsTabs()` 用 `HorizontalScrollView` + `RemoteTheme` 自绘 chip，遍历 `StreamSettings.FPS_OPTIONS` 全部 7 档 15/30/45/60/90/120/144；超出屏宽可横向滑到 144；选中态跟随 `stream.fps`，点击即设固定档（`adaptive=false`）、保存、下发并刷新摘要 + toast。删除只认 4 档的 `nearestFps()`。
- **画质预设 5 档**：自动 / 省流 3M（540p）/ 高清 8M（720p）/ 超清 14M（1080p）/ 原画 30M（1080p）；「省流」为新增档，3 Mbps 按 `resolveHeight` 得 540p；选中判定按 kbps 30000/14000/8000/3000 或 adaptive→自动。保留自定义码率 500 kbps–30 Mbps。
- **清理**：`StreamSettings` 删除不再使用的 `HEIGHT_LABELS`，javadoc 更新。

### 兼容

- minSdk 26 / targetSdk 34；包名 `chinggu.pcremote`；versionCode 17；签名 v2/v3 有效。
- 连接协议、配对短链接 `ailauncher://p/<base64url>` 与 v2.5.0 一致；与 Windows AILancher 2.3.0 及以上互通（v2.7.0 配套 Windows 2.5.3；Windows 2.5.2 协议同样可用，仅手机侧选项集合变化）。

### 构建与验证

- `build.ps1` 默认 `VersionName=2.7.0`、`VersionCode=17`；七步全过，三道 UI 门禁 OK（`build\notes\build-android-2.7.0.log`）；`i18n-check` `keys=410 missing=0`。
- 产物：`build\android\release\AILancher-Mobile-2.7.0.apk`，486,441 字节，SHA-256 `0CD9C025FD88C0FBB201DA914F95730AC9253181AB8DCD08EC4DB32BB3725A54`；旧 2.6.0 APK 已删除。
- L2/L3（MuMu Android 15 1440×2560 + Windows 2.5.3 沙盒）：设置页中/英文/滚到底均无远程画面节点；显示页竖屏/横屏/1.3 字体 7 档 chip 全可达、5 预设不重叠；省流→`stream-msg preview=false adaptive=false h=540 f=30` + `capture stream=960x540@30fps kbps=3000`；15/144 帧与自动档下发一致。证据 `build\evidence\v2.7.0\`，报告 `build\notes\测试报告-v2.7.0-对齐.md`。
- 文档：`02` F-03 v2.7.0（REQ-C06 重写、新增 C17/C18 与 §3）、`04` F-03 v2.7.0、`05` v2.7.0 追溯补充、`06` v2.7.0 执行记录、`07` A-ADR-018、`08` 第 37 条与检查清单 52、`README.md`、`docs/00_索引.md`。