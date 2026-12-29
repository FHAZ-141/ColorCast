# ColorCast

面向 **ColorOS 16 / Android 16 高通骁龙平板** 的纯用户态有线外接屏增强工具。  
解决外接显示器强制镜像黑边、HDMI/DP 刷新率被系统锁死 60Hz、系统插线弹窗关闭后无法二次开关投屏，以及 16:9 覆盖下导航手势冲突等痛点。

> **安全边界**：全程仅运行在 `/data/adb/` 用户态与 `system_server` 内存 Hook，**绝不修改 `boot` / `init_boot` / `system` / `vendor` 分区**。

## 核心能力（v2.0.0）
1. **单 APK 开箱即用（内置后台守护一键部署）**：
   - APK 内置 `ext_display_16x9.sh` 与原生 ARM64 `touch_wake_grab`，打开 **ColorCast** 授权 Root 后，顶部横幅一键完成 `/data/adb/service.d/` 部署与升级，无需手动 `adb push`。
2. **应用内随时开关有线投屏（保留系统原生插线弹窗）**：
   - 完全保留 ColorOS 插线时的「投屏 / 不投屏」原生弹窗，选「不投屏」绝不误改平板比例。
   - 插线后随时可在顶部卡片一键 **「开启投屏 / 关闭投屏」**（`cmd display enable-display / disable-display`），无需反复拔插线，并支持 `DisplayListener` 自动刷新状态。
3. **动态读取外接屏可用刷新率 + 高通硬件秒切高刷**：
   - 开启投屏后自动解析当前显示器最高分辨率下**全部可用刷新率档位**并动态渲染为切换胶囊。
   - 通过高通 `vendor.qti.hardware.display.config.IDisplayConfig/default`（AIDL V14 `tx 6 setActiveConfig(EXTERNAL=2, hwcId)`）0.2s 硬件秒切，突破 SurfaceFlinger Follower Display 60Hz 限制。
4. **自适应投屏比例（按设备物理分辨率动态换算）**：
   - 支持 **`16:9`**、**`16:10`**、**`21:9`**、**`原生比例`** 四档实时切换，退出投屏自动还原原生比例。
5. **亮屏镜像 vs 黑屏投屏（防误触唤醒）**：
   - **黑屏投屏模式**：自动识别背光节点与触控设备，仅关闭内屏背光（外接高刷正常输出），通过内核 `EVIOCGRAB` 实现**轻触屏幕瞬间点亮并吞掉唤醒误触**，支持 `5s / 8s / 15s / 30s` 无操作自动熄屏，外接键鼠全程不受影响。
6. **ColorOS 16 导航模式与退出策略**：
   - 支持设置投屏时导航模式（`保持当前` / `虚拟三键` / `全面屏手势`）及「退出投屏后自动切换为另一种模式 / 保留当前模式」开关，实时高亮系统当前导航状态。

## 环境要求
- **Root**：KernelSU（LKM 模式）或 Magisk
- **Zygisk / Xposed**：Zygisk Next + LSPosed / JingMatrix Vector Canary（兼容 Android 16）
- **SoC**：高通骁龙平台（支持 `vendor.qti.hardware.display.config.IDisplayConfig/default`）

## 快速开始
1. 安装 `releases/ColorCast-v2.0.0-debug.apk`；
2. 在 LSPosed / Vector 中启用 **ColorCast**，作用域仅勾选 **`系统框架 (system)`**，重启设备生效；
3. 打开 **ColorCast**，在 Root 管理器中授予 Root 权限，点击顶部 **「一键部署」** 即可自动安装并启动后台守护。

## 目录结构
```text
├── app/                                      # ColorCast APK 源码 (内含 assets 一键部署资源)
├── scripts/ext_display_16x9.sh               # KernelSU service.d 投屏守护与高通 HWC 切档脚本
├── scripts/touch_wake_grab.c                 # 黑屏防误触唤醒原生 C 源码 (EVIOCGRAB)
├── scripts/touch_wake_grab                   # 静态编译 ARM64 可执行文件
├── docs/step2-hook-spec.md                   # ColorOS 16 services.jar 反编译与 Hook 点规格书
├── .github/workflows/build.yml               # GitHub Actions 自动编译工作流
└── releases/ColorCast-v2.0.0-debug.apk       # 预编译安装包
```

## 常用 CLI 命令
```sh
# 查看连接与投屏状态（active / standby / unplugged）
su -c "/data/adb/service.d/ext_display_16x9.sh --cast-status"

# 开启 / 关闭外接屏投屏（保持插线待机，无需拔插）
su -c "/data/adb/service.d/ext_display_16x9.sh --cast-enable"
su -c "/data/adb/service.d/ext_display_16x9.sh --cast-disable"

# 列出当前外接屏最高分辨率下支持的全部刷新率
su -c "/data/adb/service.d/ext_display_16x9.sh --list-hz"

# 立即切换外接屏硬件刷新率（如 60 / 120 / 144 / max）
su -c "/data/adb/service.d/ext_display_16x9.sh --apply-hz max"

# 切换投屏比例（16:9 / 16:10 / 21:9 / native）
su -c "/data/adb/service.d/ext_display_16x9.sh --apply-ratio 16:9"

# 查看高通 Composer3 外接屏实时硬件帧率
su -c "/data/adb/service.d/ext_display_16x9.sh --status"

# 手动切换虚拟三键 / 全面屏手势
su -c "/data/adb/service.d/ext_display_16x9.sh --nav-threebutton"
su -c "/data/adb/service.d/ext_display_16x9.sh --nav-gestural"

# 一键应急熔断（100% 放行系统原逻辑）
su -c "setprop debug.fhaz.ext_hook disabled"
```

## 关于外接显示器 DDC/CI 亮度调节说明
实测高通官方 ColorOS 16 内核未开启 `CONFIG_I2C_CHARDEV`（无 `/dev/i2c-*`）与 `CONFIG_DRM_DP_AUX_CHARDEV`（无 `/dev/drm_dp_aux*`），且高通闭源 `sde_dp` 驱动未向用户态暴露 DP AUX I²C 适配器。在不修改 `boot` / 内核分区的纯用户态前提下，系统无法直接发送硬件 DDC/CI（VCP `0x10`）指令。

## License
MIT License
