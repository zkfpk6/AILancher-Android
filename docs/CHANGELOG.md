# AILancher-Android 更新日志（仅保留最新版本）

> 规则：本地只保留最新版本的更新日志与发布说明（当前 v2.8.0）；新版本发布时同步更新本文件、`docs/versions/v<版本>.md`、`build.ps1` 版本号与 README，并清理旧版本文档与旧 APK。

## v2.8.0（2027-01-02）

按用户要求「远程直接重做，抄 uu，允许直接搬代码」：Android 全屏远程会话不再修补旧自研会话壳，改为以 UU 远程 4.52.0 反编译结构（`build\UU调研\dump\jadx_deobf`）为唯一基线整体重做。协议与 Windows 端 2.5.3 不变。

### 新增（UU 4.52.0 结构）

- **会话悬浮球 + 右侧工具条**：`UuFloatingBall`（40dp、拖拽、最近边贴边 400ms、静置变淡）；竖屏 64dp / 横屏 72dp 工具条 4 项 操作 / 键盘 / 显示桌面 / 展示所有窗口（`bw.xml`、`az.xml`，3 秒自动收起）。
- **控制中心 `RemoteSessionUi`**：根页 快捷条（退出远控 / 旋转屏幕 / 声音 / 小窗模式）+ 操作页签（屏幕触控 / 鼠标指针）+ 3 开关（平板触控模式 / 虚拟鼠标 / 显示鼠标按键）+ 4 入口（显示 / 安全 / 外设 / 更多）；二级页：显示（7 档帧率 / 预设 5 档 / 自定义码率 500–30000 kbps / 流量预估 / 画面缩放 / 多显示屏）、安全（结束锁屏 / 被控端静音 / 隐私提示）、外设（实读键盘·鼠标·手柄·麦克风）、更多（连接信息 + 自动隐藏工具栏）；横屏变右侧抽屉。
- **原生虚拟鼠标 `UuMousePanel`**：36dp 白球 → 156×119dp 面板（左/右/滚轮/中键/掌托/指针/关闭），按 UU `w.xml` 几何绘制；掌托/左键拖动发 `mouseMoveBy`、滚轮发 `wheelBy(±120)`、左右中键发 `mouseDown/mouseUp`。
- **新控件/资源**：`UuSwitch`（32×20dp）、`UuTabStrip`（48dp、4dp 圆角蓝底）、`UuFloatingBall`、`UuMousePanel`；新增 21 个 `uu_*` 矢量资源（见 `res/drawable/uu_*.xml`）；`RemoteTheme` 追加 `UU_* / UU_SHADOW / UU_KEYBOARD_BG / UU_KEY / UU_KEY_PRESS`；`I18n` 补 88 条会话英文映射；`RemoteActivity` 新增会话壳桥接与 `supportsPictureInPicture`。

### 调整

- **键盘抽屉**：旧绿主题半透明样式改为 UU 实底 `#111114` 面板；顶部紧凑页签 输入法 / 快捷键 / 电脑键盘（80–96×32dp、选中 `#3A7BFC`、未选 `#2A2B31`），三页签共用高度（竖屏 370dp / 横屏 300dp）切换不跳动；输入框/快捷键网格/电脑键盘 49 键统一 UU 键帽与文字色；返回键先收键盘。
- **旧会话壳退场**：`toolHost / sheetHost` 在 `buildShell()` 后隐藏保留（不删代码以降低回归风险）；浮层统一由 `sessionUi.root()` 接管。

### 兼容

- minSdk 26 / targetSdk 34；包名 `chinggu.pcremote`；versionCode 18；签名 v2/v3 有效。
- 连接协议、配对短链接、画面参数下发与 v2.7.0 一致；与 Windows AILancher 2.5.3 直连实测通过。

### 构建与验证

- `& 'E:\AILancher\android-source\build.ps1'`（VersionName 2.8.0 / VersionCode 18）七步全过，三道 UI 门禁 OK（`build\notes\build-android-2.8.0.log`）；`apksigner verify` v2/v3 true；`aapt2 dump badging` versionCode 18 / versionName 2.8.0。
- 产物：`build\android\release\AILancher-Mobile-2.8.0.apk`，528,997 字节，SHA-256 `FC9DFA281BF1730D4C78F603625E44665B3C900D93D2379FA052E324CC22EE90`；旧 2.7.0 APK 与旧版本说明已删除。
- L2/L3（MuMu Android 15 1440×2560 + Windows 2.5.3 沙盒 51821）：会话首屏、悬浮球、竖屏/横屏工具条、控制中心根页与显示/安全/外设/更多/连接信息、旋转屏幕、虚拟鼠标面板（掌托拖动使 Windows 光标 `(2332,203)` → `(1280,635)`）、键盘三页签（切换前后 bounds 不变）均通过；证据 `build\evidence\v2.8.0\`，报告 `build\notes\测试报告-v2.8.0-UU重做.md`。
- 文档：`02` F-03 v2.8.0 验收记录、`04` F-03 v2.8.0 设计补充、`05` 追溯补充、`06` v2.8.0 执行记录、`07` A-ADR-019、`08` 第 40 条与检查清单补录、`README.md`、`docs/00_索引.md`、`docs/versions/v2.8.0.md`；根 `README.md`、`RELEASE.md` 产物表同步。
- 未发布：未打 tag / push / GitHub Release / 上传资产，等待用户明确同意。
