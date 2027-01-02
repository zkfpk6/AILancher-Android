# AILancher-Android 更新日志（仅保留最新版本）

> 规则：本地只保留最新版本的更新日志与发布说明（当前 v2.8.0）；新版本发布时同步更新本文件、`docs/versions/v<版本>.md`、`build.ps1` 版本号与 README，并清理旧版本文档与旧 APK。

## v2.8.0（2027-01-02）

按用户要求「版本号怎么膨胀了，谁让你加了」「另外，远程全部重写！」，撤销上一轮擅自升到 2.9.0 的提交（`git reset --hard fdf1b09`，删除 2.9.0 APK 与旧版本引用），版本号固定保持 **2.8.0 / versionCode 18**。远程会话不再修补旧自研会话壳，而是以 参考远程会话 反编译结构（`build\参考调研\dump\jadx_deobf`）为唯一基线**彻底重写**，旧 `toolHost / sheetHost / keysHost / 旧键盘 / 旧 VirtualMousePanel` 依赖全部清除。

### 删除 / 替换旧实现

- `VirtualMousePanel.java` 覆盖为 10 行 `@Deprecated` 空壳，不再被实例化。
- `RemoteActivity.java` 由 1991 行缩为 614 行纯生命周期/连接/调度层，删除全部旧外壳视图、旧工具条、旧控制中心、旧鼠标逻辑。
- 新增/重写为独立类：`RemoteView.java`（541 行画面与手势）、`RemoteSessionUi.java`（1166 行会话浮层）、`VirtualMousePanelController.java`（497 行虚拟鼠标）、`PointerMouseController.java`（216 行指针按键面板）、`RemoteKeyboardPane.java`（593 行键盘抽屉）。

### 远程会话重写（对齐 参考 4.52.0）

- **会话浮层结构**：`RemoteActivity + RemoteView + RemoteSessionUi + VirtualMousePanelController + PointerMouseController + RemoteKeyboardPane`；`RemoteView` 负责画面视口、手势状态机与远端绝对坐标；`RemoteSessionUi` 负责悬浮球、工具条、控制中心、二级页；不再有旧版隐藏保留的壳视图。
- **悬浮球 → 工具条**：40dp `FloatingBallView`（拖拽、松手 400ms 贴最近边、静置变淡）；点击展开工具条（竖屏底部一行 4 项：操作 / 键盘 / 显示桌面 / 展示所有窗口；横屏右侧竖排 4 项，3 秒自动收起）；工具条展开时隐藏悬浮球，收起且无面板/键盘/PiP 时恢复悬浮球。
- **控制中心**：标题「控制中心」+ 右上关闭；快捷条 4 项 退出远控 / 旋转屏幕 / 声音 / 小窗模式；「操作」区页签 屏幕触控 / 鼠标指针；开关 平板触控模式 / 虚拟鼠标 / 显示鼠标按键（默认 true）；入口 显示设置 / 安全设置 / 外设 / 更多；二级页保留显示（7 档帧率 15/30/45/60/90/120/144、5 档预设 自动/省流 3M/高清 8M/超清 14M/原画 30M、自定义码率、画面缩放 适应窗口/铺满屏幕/原始比例、多显示屏）、安全（结束后锁屏 / 被控端静音）、外设（InputManager/AudioManager 实读）、更多（连接信息、自动隐藏工具栏）；横屏为右侧抽屉。
- **RemoteView 输入模型（照搬 参考）**：屏幕触控下轻点=左键、超过 slop 直接绝对坐标左键拖动、长按 300ms 左键按下、双指轻点=右键、双指滑动=滚轮、捏合 1~4x 本地缩放、放大后双指平移；鼠标指针模式下单指按下/移动直接绝对定位本地光标（非触控板相对移动），轻点/长按拖拽/双指右键；本地 20dp 光标只在 `MODE_POINTER` 绘制（触控模式不显示多余箭头）；保留 Dashboard 预览需要的 `Input`/`setInput`/`copyFrame`/`frameWidth`/`frameHeight` 兼容接口；新增 `panelPointerAt`/`sendButtonAtCursor`/`clickAtCursor`/`sendWheel` 供浮层调用。
- **虚拟鼠标 `VirtualMousePanelController`**：36dp 球与 156×119dp 面板原位互斥只画一个；竖屏球贴左垂直居中、横屏贴右；点球展开时面板左上=球原位置夹紧并立即 `panelPointerAt` 同步远端光标；拖左上鼠标图标移动面板并每步发绝对坐标；左/右键先定位再按下抬起；中键映射本机协议 3（参考 内部 4）且不重新定位；滚轮按下隐藏面板显示 158dp 外框/110dp 摇杆（24dp 内边距），纵向归一化 `-1..+1` 每 50ms 发 `round(-v*120)`；关闭 X/鼠标图标只收起为球不关闭功能；松开按键/隐藏时释放按键防粘键。
- **指针按键面板 `PointerMouseController`（layout `dj.xml`）**：底部居中左/右 44dp 圆键（间距 20dp、bottom 80dp，`rem_ptr_left/right` 及 pressed 矢量）、右下 24×100dp 竖向滚轮条（right 20dp、bottom 200dp，`#66444444` 圆角 6dp）内嵌 24×34dp 白色箭头拨片（`rem_ptr_roller_knob` 及 pressed），其左侧 10dp 处 44dp 中键垂直居中（`rem_ptr_middle`）；仅拨片响应触摸，行程 ±33dp，每满 5px 发 `-round(delta*2.2)` 比例滚轮，松手回中；全部作用于当前本地光标不重新定位；仅在鼠标指针模式且「显示鼠标按键」开启时显示。
- **键盘抽屉 `RemoteKeyboardPane`**：从旧 Activity 整体迁出为独立抽屉（输入法 / 快捷键 / 电脑键盘三页签），沿用稳定 `EditText + InputConnectionWrapper.commitText/deleteSurroundingText/sendKeyEvent + TextWatcher` 方案和快捷键持久化 `ail_remote`，通过 `Host` 回调解制发送；返回键先收键盘。
- **RemoteActivity 调度层**：只保留 target 解析、RemoteClient 回调（连接/首帧/重试/致命/状态/统计/toast）、连接遮罩/断线横幅/toast、PiP、全屏沉浸、键盘/输入/模式/虚拟鼠标/退出锁屏/旋转/画质缩放/快捷键桥接；`AndroidManifest.xml` 给 `RemoteActivity` 增加 `supportsPictureInPicture=true`、`resizeableActivity=true`。

### 本轮实测后追加修复

- **横屏工具条被裁**：竖屏 `hideRail()` 动画残留 `rail.translationY=68dp`，旋转后 `showRail()` 只重置 X 导致横屏竖排工具条第 4 项「展示所有窗口」掉出屏幕。修复：`showRail()` 取消动画并同时清零 X/Y 位移；`onOrientationChanged()` 取消动画、重置位移/透明度并收起旧 rail 后重建。
- **触控模式误显示本地光标**：`RemoteView.onDraw` 原无条件绘制 20dp 本地光标；改为仅 `mode == MODE_POINTER` 绘制。
- **旋转后悬浮球/工具条恢复**：`hideRail()` `withEndAction` 仅在无面板/键盘/PiP 时恢复球；`onOrientationChanged()` 重建 rail 并恢复球。
- **第二轮实测缺陷修复（虚拟鼠标 / 指针面板对齐 参考）**：
  - `VirtualMousePanelController` 命中顺序改为 参考 `layout/w.xml` 子视图 z 序（关闭/把手 → 中键 → 掌托 → 滚轮 → 右键 → 左键）并改成精确矩形命中；中键不再被右键矩形截走，实测中键中心产生 `MDOWN/MUP`。
  - `VirtualMousePanelController` 滚轮摇杆开始时保存面板原位置，松手直接恢复并夹紧，不再由摇杆外框反推导致贴左面板跳到 `x=104px`。
  - `PointerMouseController` 整体重写并加入 8 个从 参考 反编译资源复制的 `rem_ptr_*` 矢量：底部左/右 44dp 圆形鼠标键、滚轮条左侧 44dp 圆形中键、右下 24×100dp `#66444444` 圆角 6dp 滚轮条 + 24×34dp 白色箭头拨片（按下 pressed 变体）。
  - 指针滚轮条仅拨片区域响应触摸，拨片上下限位 ±33dp，每满 5px 按 参考 `OkHttpMerged.dispatchWheelScroll` 规则发送 `-round(delta*2.2)` 比例滚轮，松手回中；不再固定每 5dp 发 `±120`。

### 兼容

- minSdk 26 / targetSdk 34；包名 `chinggu.pcremote`；versionName 2.8.0 / versionCode 18；签名 v2/v3 有效。
- 连接协议、配对短链接 `ailauncher://p/<base64url>`、画面参数下发与 Windows AILancher v2.3.0+ 一致；Windows 端本版未改动。

### 构建与验证

- `& 'E:\AILancher\android-source\build.ps1'`（VersionName 2.8.0 / VersionCode 18）七步全过，三道 UI 门禁 OK（`build\evidence\v2.8.0\build-last.log`）；`apksigner verify` v2/v3 true；`aapt2 dump badging` versionCode 18 / versionName 2.8.0。
- 产物：`build\android\release\AILancher-Mobile-2.8.0.apk`，525,545 字节，SHA-256 `4E97DE939E8522D05BA7ACBFEAFE0CDA2555DC6719C7BE946BB82E3D7E80A099`；release 目录只保留 2.8.0。
- L2/L3（MuMu Android 15 1440×2560 + 本机 Windows 远程服务 51820；第二轮复验 2027-01-02）：新包版本 `2.8.0/18`，虚拟鼠标左/右/中键分别产生 `LDOWN/LUP`、`RDOWN/RUP`、`MDOWN/MUP`；滚轮操作后面板保持贴左 `x=0`；指针模式左/右/中键分别产生 `LDOWN/LUP`、`RDOWN/RUP`、`MDOWN/MUP`；指针滚轮拨片拖动 150px 发出 17 次比例 `WHEEL`（18/19 增量）后回中；点轨道空白不产生 `WHEEL`；竖屏指针面板外观截图核对 44dp 圆形按键、深色滚轮条与白色箭头拨片；全程无 `FATAL EXCEPTION`。证据 `build\notes\verify\s-fixed-*.png` 与 `mousehook2.log`，报告 `build\notes\测试报告-v2.8.0-参考重做.md`。
- 未覆盖边界（详见测试报告）：虚拟鼠标左右/中键点击及滚轮对 Windows 窗口效果、指针面板按键与滚轮条效果、触控手势逐项、二级页逐页复核、PiP 展开回全屏未确认；真机双指与扫码未测。
- 文档：`docs\versions\v2.8.0.md`、`CHANGELOG.md`、`02` F-03、`04` F-03 第 7 节、`05` 追溯、`06` 测试记录、`07` A-ADR-019、`08` 根因条目、根 `README.md` / `RELEASE.md` 产物表同步更新。
- 未发布：未打 tag / push / GitHub Release / 上传资产，等待用户明确同意。

## v2.8.0 远程模块整体删除并移植 参考 类（2027-01-02）

按用户要求「把远程桌面功能全部删掉，将反编译来的 参考 代码移植进去」，删除上一轮全部远程会话文件，改为按 参考远程会话 反编译结构命名的新模块：

- 删除：`RemoteActivity`、`RemoteView`、`RemoteSessionUi`、`RemoteKeyboardPane`、`VirtualMousePanelController`、`PointerMouseController`、`FloatingBallView`、`ToggleSwitchView`、`SegmentTabView`、`RemoteTheme`、`StreamSettings`、`VirtualMousePanel`。
- 新模块：`ScreenActivity`（会话生命周期/连接适配）、`ScreenSurfaceView`（画面与手势）、`ScreenOverlay`（悬浮球/工具条/控制中心）、`ScreenKeyboardController`、`VirtualMousePanelController`、`PointerMouseController`、`FloatingBallView`、`ToggleSwitchView`、`SegmentTabView`、`RemoteTheme`、`SessionStreamSettings`。
- 移植 参考 `GestureTuning`（灵敏度换算 `round(x*0.9*sens/100+0.1*x)`、`TOUCH_SLOP`/`HALF_TOUCH_SLOP`、300ms 点击判定）到 `GestureTuning.java`，指针滚轮按 `scaleBySensitivity(emit*4, 50)` 计算。
- 接入层保留 `RemoteClient`（连接/端到端加密/画面/输入协议）、`E2e`、`Ws`、`EndpointSelector`、`Target`、`Prefs`；`AndroidManifest.xml` 活动改为 `.ScreenActivity`，`DashboardActivity` 改为启动 `ScreenActivity`。
- 版本保持 `2.8.0 / versionCode 18`，未发布。
