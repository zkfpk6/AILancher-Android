package chinggu.pcremote;

import android.content.Context;

import java.util.HashMap;
import java.util.Map;

/** 轻量中英国际化：默认中文，可在设置中切换 English。 */
final class I18n {
    private static final Map<String, String> EN = new HashMap<String, String>();

    static {
        put("概览", "Overview");
        put("服务", "Services");
        put("资源", "Resources");
        put("远程", "Remote");
        put("设置", "Settings");
        put("设备", "Devices");
        put("点一下进入这台设备的控制台", "Tap a device to open its console");
        put("添加设备", "Add device");
        put("台设备", "device(s)");
        put("界面语言", "Language");
        put("自动检查更新", "Automatic update check");
        put("检查更新", "Check");
        put("检查中…", "Checking…");
        put("已是最新版本", "You're on the latest version");
        put("发现新版本", "New version available");
        put("GitHub Token", "GitHub Token");
        put("使用镜像站", "Use mirror");
        put("镜像站", "Mirrors");
        put("同步 Windows 配置", "Sync Windows settings");
        put("从 Windows 读取设置", "From Windows");
        put("同步成功", "Synced");
        put("同步失败", "Sync failed");
        put("只读：已同步自 Windows，关闭同步后可本地编辑", "Read-only: synced from Windows. Turn off sync to edit locally.");
        put("保存", "Save");
        put("已保存", "Saved");
        put("取消", "Cancel");
        put("返回", "Back");
        put("开始", "Start");
        put("停止", "Stop");
        put("重启", "Restart");
        put("日志", "Logs");
        put("更新", "Update");
        put("立即更新", "Update now");
        put("检查到新版本", "Update available");
        put("参数", "Parameters");
        put("模板", "Template");
        put("使用模板", "Use template");
        put("官方模板", "Official");
        put("自定义模板", "Custom");
        put("正在读取 Windows…", "Reading Windows…");
        put("连接中…", "Connecting…");
        put("已连接", "Connected");
        put("连接已断开", "Disconnected");
        put("画面", "Display");
        put("快捷键", "Key chords");
        put("台设备", "device(s)");
        put("个地址", "addresses");
        put("还没有设备", "No devices yet");
        put("扫描 Windows 二维码，或粘贴配对链接", "Scan the QR code on Windows or paste a pairing link");
        put("扫描二维码", "Scan QR code");
        put("粘贴配对链接", "Paste pairing link");
        put("连接", "Connect");
        put("链接无效", "Invalid link");
        put("二维码不是有效的配对链接", "Not a valid pairing link");
        put("地址无效", "Invalid address");
        put("删除这台设备", "Remove device");
        put("当前地址", "Current address");
        put("连接中断，重连中…", "Disconnected, reconnecting…");
        put("直连地址", "Direct address");
        put("当前", "Current");
        put("切换", "Switch");
        put("测速", "Test");
        put("测速中…", "Testing…");
        put("从 Windows 读取设置", "From Windows");
        put("链接里没有可用地址", "No usable address in link");
        put("没有有效的配对链接", "Invalid pairing link");
        put("远程画面", "Remote display");
        put("自适应", "Adaptive");
        put("按实时帧率自动升降档", "Adjusts with live frame rate");
        put("分辨率（16:9）", "Resolution (16:9)");
        put("帧率", "Frame rate");
        put("Windows 配置", "Windows settings");
        put("同步 Windows 配置", "Sync Windows settings");
        put("只读，来自 Windows", "Read-only, from Windows");
        put("Android 独立设置", "Android settings");
        put("使用镜像站", "Use mirror");
        put("已同步自 Windows", "Synced from Windows");
        put("镜像站列表", "Mirrors");
        put("关于", "About");
        put("版本", "Version");
        put("检查更新", "Check");
        put("正在检查更新", "Checking for updates");
        put("正在检查更新…", "Checking for updates…");
        put("正在安装更新…", "Installing update…");
        put("立即更新", "Update now");
        put("安装中…", "Installing…");
        put("发现新版本", "Update available");
        put("已是最新版本", "You're on the latest version");
        put("尚未检查更新", "Not checked yet");
        put("检查失败", "Check failed");
        put("同步成功", "Synced");
        put("同步失败", "Sync failed");
        put("尚未连接 Windows", "Not connected to Windows");
        put("概览", "Overview");
        put("当前连接", "Current connection");
        put("刷新", "Refresh");
        put("处理器", "CPU");
        put("核心", "cores");
        put("内存", "Memory");
        put("网络", "Network");
        put("显卡", "GPU");
        put("未检测到 GPU", "No GPU detected");
        put("运行中", "Running");
        put("查看服务", "View services");
        put("个服务有更新", "services have updates");
        put("占用最高的进程", "Top processes");
        put("正在读取 Windows…", "Reading Windows…");
        put("搜索服务", "Search services");
        put("全部", "All");
        put("已停止", "Stopped");
        put("有更新", "Update");
        put("没有服务", "No services");
        put("没有找到匹配的服务", "No matching services");
        put("停止服务", "Stop service");
        put("停止", "Stop");
        put("重启", "Restart");
        put("启动", "Start");
        put("详情", "Details");
        put("清空", "Clear");
        put("暂无日志", "No logs");
        put("参数", "Parameters");
        put("配置文件", "Config files");
        put("常用", "Common");
        put("附加参数与环境变量", "Extra args & environment");
        put("高级", "Advanced");
        put("保存参数", "Save parameters");
        put("附加参数，空格分隔", "Extra arguments, space separated");
        put("环境变量，每行 KEY=VALUE", "Extra env, one KEY=VALUE per line");
        put("没有可编辑的参数", "No editable parameters");
        put("更新", "Update");
        put("当前版本", "Current version");
        put("已是最新", "up to date");
        put("暂无版本信息", "No version info");
        put("打开网页", "Web UI");
        put("已启动", "Started");
        put("已重启", "Restarted");
        put("操作失败", "Failed");
        put("未知错误", "Unknown error");
        put("服务不存在", "Service not found");
        put("系统关键进程，已拒绝", "Protected system process");
        put("该进程受保护", "Protected process");
        put("进程已退出", "Process exited");
        put("Windows 未开启远程控制", "Remote control is off on Windows");
        put("配对已失效，请重新配对", "Pairing expired, pair again");
        put("服务信息无效", "Invalid service");
        put("读取详情失败", "Failed to load details");
        put("连接失败", "Connection failed");
        put("更换 Windows", "Change Windows");
        put("关闭", "Close");
        put("轻度释放", "Light release");
        put("深度释放", "Deep release");
        put("深度释放内存", "Deep memory release");
        put("将结束可回收的后台进程", "Close reclaimable background processes");
        put("释放", "Release");
        put("轻度释放完成", "Light release done");
        put("深度释放完成", "Deep release done");
        put("等待采样…", "Waiting for sample…");
        put("累计", "Total");
        put("下载", "Down");
        put("上传", "Up");
        put("磁盘", "Disks");
        put("进程", "Processes");
        put("名称", "Name");
        put("结束进程", "End process");
        put("已结束", "Ended");
        put("没有进程数据", "No process data");
        put("无法打开浏览器", "Cannot open browser");
        put("已保存", "Saved");
        put("保存失败", "Save failed");
        put("端口未就绪", "Port not ready");
        put("正在读取…", "Loading…");
        put("正在安装更新", "Installing update");
        put("已停止", "Stopped");

        // ---- v2.2.0：资源 / 服务全部功能
        put("已复制", "Copied");
        put("硬件信息", "Hardware info");
        put("采样历史", "Sample history");
        put("停止全部", "Stop all");
        put("停止全部服务", "Stop all services");
        put("所有正在运行的服务都会被停止", "All running services will be stopped");
        put("已停止全部服务", "All services stopped");
        put("没有可更新的服务", "Nothing to update");
        put("正在更新", "Updating");
        put("检查完成", "Check finished");
        put("正在检查", "Checking");
        put("等待中", "Waiting");
        put("已取消", "Cancelled");
        put("没有配置更新源的服务", "No service has an update source");
        put("个服务有更新", "service(s) with updates");
        put("个服务", "service(s)");
        put("共", "Total");
        put("个进程", "processes");
        put("匹配", "matched");
        put("显示更多", "Show more");
        put("没有匹配的进程", "No matching processes");
        put("搜索进程名 / PID / 服务…", "Search name / PID / service…");
        put("显存", "VRAM");

        put("按天", "By day");
        put("清空全部", "Clear all");
        put("清空当天", "Clear this day");
        put("清空当天采样历史", "Clear sample history for this day");
        put("全部日期", "All dates");
        put("不可恢复", "Cannot be undone");
        put("已清空", "Cleared");
        put("暂无采样历史", "No sample history");
        put("这天没有采样记录", "No samples on this day");
        put("服务明细", "Service details");
        put("日期格式无效", "Invalid date");
        put("读取失败", "Read failed");

        put("采集失败", "Failed to collect");
        put("已重新采集", "Collected");
        put("正在采集硬件信息…", "Collecting hardware info…");
        put("复制概要", "Copy summary");
        put("重新采集", "Re-collect");
        put("系统", "System");
        put("操作系统", "OS");
        put("架构", "Architecture");
        put("设备", "Device");
        put("安装内存", "Installed memory");
        put("型号", "Model");
        put("厂商", "Vendor");
        put("核", "cores");
        put("线程", "threads");
        put("最高频率", "Max clock");
        put("L3 缓存", "L3 cache");
        put("插槽", "Socket");
        put("核心代号", "Codename");
        put("制程", "Process");
        put("显存类型", "Memory type");
        put("位宽", "Bus width");
        put("流处理器", "Shaders");
        put("功耗上限", "Power limit");
        put("驱动版本", "Driver");
        put("计算能力", "Compute capability");
        put("主板", "Motherboard");
        put("芯片组", "Chipset");
        put("BIOS 厂商", "BIOS vendor");
        put("BIOS 版本", "BIOS version");
        put("总容量", "Total capacity");
        put("频率", "Speed");
        put("代际", "Generation");
        put("通道", "Channel");
        put("显示器", "Monitors");
        put("存储设备", "Storage");

        put("版本与更新", "Versions & updates");
        put("版本列表", "Versions");
        put("最新版本", "Latest");
        put("最新", "Latest");
        put("预发布", "Pre-release");
        put("收起", "Collapse");
        put("展开全部", "Expand");
        put("安装", "Install");
        put("安装此版本", "Install this version");
        put("更新到最新", "Update to latest");
        put("暂无版本列表，点右上角刷新", "No versions yet — tap refresh at top right");
        put("找不到该版本", "Release not found");
        put("将把该服务切换到", "Switch this service to");

        put("路径（只读）", "Path (read-only)");
        put("内容", "Content");
        put("正在校验并保存…", "Validating and saving…");
        put("找不到这个配置文件", "Config file not found");

        put("运行信息", "Runtime info");
        put("生效命令行", "Effective command");
        put("复制", "Copy");
        put("程序", "Program");
        put("工作目录", "Working directory");
        put("网页地址", "Web URL");
        put("只读", "read-only");
        put("Windows 本机路径 · Android 只读", "Path on Windows · read-only on Android");
        put("当前配置", "Active config");
        put("编辑", "Edit");
        put("危险操作", "Danger zone");
        put("停止并删除这个服务实例", "Stops and removes this service instance");
        put("删除服务", "Delete service");
        put("删除", "Delete");
        put("已删除", "Deleted");
        put("删除失败", "Delete failed");
        put("确定删除", "Delete");
        put("此操作不可恢复，会停止并移除服务实例。", "This cannot be undone; the service instance will be stopped and removed.");
        put("安装更新", "Install update");
        put("将把", "Update");
        put("更新到", "to");
        put("重启服务", "Restart service");
        put("配置 key", "Config key");
        put("停止并移除服务实例", "Stops and removes the service instance");

        // 主题与配色
        put("外观", "Appearance");
        put("主题", "Theme");
        put("配色", "Accent color");
        put("跟随系统", "Follow system");
        put("浅色", "Light");
        put("深色", "Dark");
        put("紫", "Purple");
        put("蓝", "Blue");
        put("绿", "Green");
        put("橙", "Orange");

        // 补齐历史遗漏（英文界面不再掉回中文）
        put("不支持的操作", "Unsupported action");
        put("参数无效", "Invalid parameter");
        put("服务日志", "Service log");
        put("实时输出", "Live output");
        put("实时输出 · 独立画面", "Live output · separate screen");
        put("更新到最新版本", "Update to the latest version");
        put("回到底部", "Back to bottom");
        put("回到底部即可继续自动跟随最新输出", "Go back to the bottom to keep following live output");
        put("连接断开，重连中…", "Disconnected, reconnecting…");
        put("配对链接无效", "Invalid pairing link");
        put("启动中", "Starting");
        put("停止中", "Stopping");
        put("异常", "Error");
        put("清空全部采样历史", "Clear all sampling history");
        put("行", "lines");
        put("已断开 · 正在重连", "Disconnected · reconnecting");
        put("已切换到 ", "Switched to ");
        put("已暂停跟随", "Follow paused");
        put("直连", "Direct");
        put("语言", "Language");
        put("CPU", "CPU");
        put("外观已更新", "Appearance updated");
        put("去更新", "Update");
        put("稍后", "Later");
        put("3D", "3D");
        put("专用", "Dedicated");
        put("共享内存", "Shared memory");
        put("活动", "Active");
        put("活动时间", "Active time");
        put("核", "cores");
        put("端口", "Port");
        put("读取设置", "Read settings");
        put("天", "d");
        put("小时", "h");
        put("分", "m");
        put("分钟", "min");
    }

    private static boolean en;

    private static void put(String zh, String en) { EN.put(zh, en); }

    private I18n() {}

    static void apply(Context c) {
        en = "en".equals(Prefs.language(c));
        Theme.apply(c);
    }

    static String lang(Context c) {
        return Prefs.language(c);
    }

    static boolean isEn(Context c) {
        return "en".equals(Prefs.language(c));
    }

    static String t(Context c, String zh) {
        if (!isEn(c)) return zh;
        String e = EN.get(zh);
        return e == null ? zh : e;
    }

    static String t(String zh) {
        if (!en) return zh;
        String e = EN.get(zh);
        return e == null ? zh : e;
    }
}
