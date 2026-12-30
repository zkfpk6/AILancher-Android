# AILancher-Android 更新日志

> 规则：本地只保留最新版本的更新日志与发布说明（当前 v2.0.0）；新版本发布时同步更新本文件、`docs/versions/v<版本>.md`、`build.ps1` 版本号与 README，并清理旧版本文档与旧 APK。

## v2.0.0（2026-12-30）

- Android 原生客户端作为独立仓库 `AILancher-Android` 发布（包名 `chinggu.pcremote`，应用名与图标同 PC 版，versionCode 9，Android 6.0+），不依赖 WebView/AndroidX/Gradle。
- 整屏配对门（扫描二维码 / 粘贴配对链接 / 图片识别 / 分享与 `ailauncher://` 深链）；正式短链接 `ailauncher://p/<base64url>`（`[version][key:16][port?][IPv4×N]`，非明文 IP，自包含端点），兼容旧配对格式。
- 设备身份按 key 合并（同一台电脑不重复）；设备列表显示电脑名、地址数与延迟；连接/重试同网段优先 + 700ms 并行 TCP 探测最低延迟；连接后静默同步 `addrs` 并重写持久化短链接；设置页端点列表可手动切换（仅本次会话）。
- 五页控制台：概览 / 服务 / 资源 / 远程 / 设置，`ctl` 通道支持快照、服务启停/详情日志、释放内存、结束进程保护。
- 全屏远程页（把手工具条、左下键盘键、底部按键页、指针模式、适应/铺满/1:1、旋转、手势与系统输入法）。
- 画面参数由手机侧配置：自适应（默认）/固定、360p–1080p（16:9）、15/30/45/60fps；自适应按帧率/RTT 在 9 档阶梯升降；PC 不设画质档位。
- 仅直连 `ws://<IP>:<port>/ws` + E2E（P-256 ECDH/HKDF-SHA256/AES-256-GCM）；不内置中继，跨网使用 EasyTier/Tailscale。
- 建立阶段化文档 `docs/`（索引/要件/基本设计/详细设计/追溯/测试验收/决策记录/版本说明）与独立 Git 仓库；详见 `docs/versions/v2.0.0.md`。
