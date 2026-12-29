# ColorCast

面向 **ColorOS 16 / Android 16 高通骁龙设备** 的纯用户态有线外接屏增强工具（`v1.1.0`，**支持 Shizuku 免 Root + Root 双模自动切换**）。  
解决有线投屏强制镜像黑边、HDMI/DP 外接刷新率被系统锁死 60Hz、系统插线弹窗关闭后无法二次开关投屏，以及 16:9 覆盖下导航手势冲突等痛点。

> **安全边界**：全程仅运行在用户态，**绝不修改 `boot` / `init_boot` / `system` / `vendor` 分区**。未 Root 设备通过 **Shizuku（无线调试）** 即可解锁 144/180Hz 硬件高刷、应用内投屏开关、自适应比例与导航联动！

---

## 核心能力（v1.1.0）
1. **Shizuku 免 Root + Root 双模自动适配**：
   - **Shizuku 免 Root 模式**：无需解锁 Bootloader 或刷入 Root，授权 Shizuku 后自动释放控制脚本并启动轻量前台监听服务（零轮询），开箱即享 **144/180Hz 高通硬件秒切 + 应用内投屏开关 + 动态比例（16:9/16:10/21:9）+ ColorOS 16 导航联动**。
   - **Root 完整模式**：支持所有能力，并额外提供 **单 APK 一键部署 `/data/adb/service.d/` 开机守护** 与 **黑屏投屏（物理熄屏 + 内核 `EVIOCGRAB` 防误触唤醒）**。
2. **应用内随时开关有线投屏（保留系统原生插线弹窗）**：
   - 完全保留 ColorOS 插线时的「投屏 / 不投屏」原生弹窗；选「不投屏」绝不误改平板比例。
   - 插线后随时可在顶部卡片一键 **「开启投屏 / 关闭投屏」**（`cmd display enable-display / disable-display`），无需反复拔插线，并支持 `DisplayListener` 插拔自动刷新状态。
3. **动态读取外接屏可用刷新率 + 高通硬件秒切高刷**：
   - 开启投屏后自动解析当前显示器最高分辨率下**全部可用刷新率档位**并动态渲染为切换胶囊。
   - 通过高通 `vendor.qti.hardware.display.config.IDisplayConfig/default`（AIDL V14 `tx 6 setActiveConfig(EXTERNAL=2, hwcId)`）0.2s 硬件秒切，突破 SurfaceFlinger Follower Display 60Hz 限制。
4. **自适应投屏比例（按设备物理分辨率动态换算）**：
   - 支持 **`16:9`**、**`16:10`**、**`21:9`**、**`原生比例`** 四档实时切换，退出投屏自动还原原生比例。
5. **亮屏镜像 vs 黑屏投屏（防误触唤醒）**：
   - **黑屏投屏模式**：自动识别背光节点与触控设备，仅关闭内屏背光（外接高刷正常输出），通过内核 `EVIOCGRAB` 实现**轻触屏幕瞬间点亮并吞掉唤醒那一瞬的误触点击**，支持 `5s / 8s / 15s / 30s` 无操作自动熄屏，外接键鼠全程不受影响。
6. **ColorOS 16 导航模式与退出策略**：
   - 支持设置投屏时导航模式（`保持当前` / `虚拟三键` / `全面屏手势`）及「退出投屏后自动切换为另一种模式 / 保留当前模式」开关，并修复 ColorOS 16 下手势与三键叠层冲突问题。

---

## 设备兼容性说明

> **推荐环境**：**ColorOS 16（Android 16）+ 高通骁龙平板/手机**（需设备 Type-C 接口硬件支持 DP Alt Mode 视频输出，且已获取 Root 权限）。

| 设备 / 系统场景 | 投屏开关 | 动态比例 | 黑屏防误触唤醒 | 硬件高刷切档 | 导航自动联动 |
|---|:---:|:---:|:---:|:---:|:---:|
| **ColorOS 16 + 高通骁龙**（一加/OPPO/真我） | ✅ 完全支持 | ✅ 支持 | ✅ 支持 | ✅ 支持 | ✅ 完整支持 |
| **ColorOS 14/15 + 高通骁龙** | ✅ 基本支持 | ✅ 支持 | ✅ 支持 | ⚠️ 需高通 V14 HAL | ✅ 基本支持 |
| **其他高通 ROM**（HyperOS / 类原生 AOSP） | ✅ 支持 | ✅ 支持 | ✅ 支持 | ✅ 需高通 V14 HAL | ⚠️ 仅标准 overlay |
| **联发科天玑 / 其他非高通芯片** | ✅ 支持 | ✅ 支持 | ✅ 支持 | ❌ 仅支持高通 AIDL | ✅ ColorOS 支持 |

- **关于 Xposed / LSPosed**：核心功能（比例切换、应用内投屏开关、黑屏防误触、高通硬件高刷切档、导航联动）均由 Root 守护脚本完成，**不安装 Xposed 也可独立使用**；启用 Xposed 模块（仅勾选 `系统框架 (system)`）可进一步在 `system_server` 侧解除系统帧率上限票。

---

## 快速开始

### 方式一：免 Root（Shizuku 无线调试，推荐大多数用户）
1. 安装并启动 [Shizuku](https://shizuku.rikka.app/)（通过系统开发者选项「无线调试」激活）；
2. 从 [releases/ColorCast-v1.1.0-debug.apk](releases/ColorCast-v1.1.0-debug.apk) 安装 **ColorCast**；
3. 打开 **ColorCast**，点击顶部 **「点击授权 Shizuku」** 授权后即可直接使用 144/180Hz 硬件切档、投屏开关、比例切换与导航联动。

### 方式二：Root 完整模式（解锁黑屏物理熄屏防误触 + 开机自启）
1. 从 [releases/ColorCast-v1.1.0-debug.apk](releases/ColorCast-v1.1.0-debug.apk) 安装 **ColorCast**；
2. （可选）在 LSPosed / Vector Canary 中启用 **ColorCast**，作用域**仅勾选 `系统框架 (system)`**，重启设备生效；
3. 打开 **ColorCast**，在 Root 管理器（KernelSU / Magisk）中授予 Root 权限，点击顶部 **「一键部署」** 即可自动安装并启动后台守护。

---

## ⚠️ 注意事项与风险提示（使用前必读）

1. **硬件与系统前提**：
   - 请先确认你的设备 Type-C 接口**硬件支持 DP Alt Mode 视频输出**（USB 2.0 机型不支持有线视频输出）。
   - 本工具需要 **Root 权限**（KernelSU / Magisk）；高通硬件高刷切档仅适用于支持 `vendor.qti.hardware.display.config.IDisplayConfig/default`（AIDL V14）的高通骁龙平台。
2. **Xposed 作用域红线**：
   - 若启用 Xposed 模块，作用域**只勾选「系统框架 (`system`)」**，不要勾选无关应用。
   - 若系统升级大版本后出现异常，可通过熔断属性一键关闭 Hook：`su -c "setprop debug.fhaz.ext_hook disabled"`。
3. **黑屏投屏背光注意事项**：
   - 黑屏模式通过直接写入 `/sys/class/backlight/*/brightness` 为 `0` 关闭内屏背光，拔线或关闭投屏会自动恢复。
   - 若极端情况下拔线后内屏未亮，按一下电源键锁屏再亮屏，或通过 ADB 执行下方应急恢复命令即可。
4. **切比例时桌面会短暂重载**：
   - 在 ColorOS 上切换 `16:9 / 16:10 / 21:9` 时会自动重启 `com.android.launcher` 以防止图标错位，属正常现象。
5. **关于外接显示器 DDC/CI 亮度调节**：
   - 实测官方 ColorOS 16 高通内核未开启 `CONFIG_I2C_CHARDEV`（无 `/dev/i2c-*`）与 `CONFIG_DRM_DP_AUX_CHARDEV`（无 `/dev/drm_dp_aux*`），且高通闭源 `sde_dp` 驱动未向用户态暴露 DP AUX I²C 通道。在不刷自定义内核的纯用户态前提下，暂不支持通过 DDC/CI 调节显示器硬件背光。
6. **免责声明**：
   - 本项目按 MIT 协议开源，仅作技术研究与个人效率辅助，不对因不当操作或特殊系统环境导致的数据丢失或系统异常承担责任；建议在使用 Root/Xposed 工具前做好重要数据备份。

---

## 应急恢复与彻底卸载

若遇到分辨率未还原、导航栏异常或需要彻底卸载，可通过 ADB 或终端执行：

```sh
# 1. 一键熔断 Xposed Hook（立即放行系统原逻辑）
su -c "setprop debug.fhaz.ext_hook disabled"

# 2. 立即还原屏幕原生分辨率与 DPI
su -c "wm size reset; wm density reset"

# 3. 立即恢复内屏背光并停止黑屏守护
su -c "/data/adb/service.d/ext_display_16x9.sh --blackscreen-stop"
# 若脚本已删除，可直接写背光节点：
# su -c "echo 400 > /sys/class/backlight/panel0-backlight/brightness"

# 4. 恢复全面屏手势 / 虚拟三键
su -c "/data/adb/service.d/ext_display_16x9.sh --nav-gestural"
# 或虚拟三键：
# su -c "/data/adb/service.d/ext_display_16x9.sh --nav-threebutton"

# 5. 彻底卸载后台守护（之后正常卸载 App 即可）
su -c "kill -9 \$(cat /dev/.ext_display_16x9.pid 2>/dev/null) 2>/dev/null; pkill -f touch_wake_grab 2>/dev/null; rm -f /data/adb/service.d/ext_display_16x9.sh /data/adb/service.d/touch_wake_grab /dev/.ext_display_16x9.pid /dev/.ext_blackscreen.pid"
```

---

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
```

## 目录结构
```text
├── app/                                      # ColorCast APK 源码 (内含 assets 一键部署资源)
├── scripts/ext_display_16x9.sh               # KernelSU service.d 投屏守护与高通 HWC 切档脚本
├── scripts/touch_wake_grab.c                 # 黑屏防误触唤醒原生 C 源码 (EVIOCGRAB)
├── scripts/touch_wake_grab                   # 静态编译 ARM64 可执行文件
├── docs/step2-hook-spec.md                   # ColorOS 16 services.jar 反编译与 Hook 点规格书
├── .github/workflows/build.yml               # GitHub Actions 自动编译工作流
└── releases/ColorCast-v1.1.0-debug.apk       # 预编译安装包
```

## License
MIT License
