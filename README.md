# ColorOS 16 有线外接屏控制模块（Android 16 / 高通骁龙平板通用）

面向 **ColorOS 16（Android 16）高通骁龙平台平板** 的纯用户态有线投屏增强工具，解决外接显示器强制镜像黑边、HDMI/DP 外接刷新率被系统锁死 60Hz、插线弹窗关闭后无法二次开关投屏，以及 16:9 覆盖下导航手势冲突等痛点。

> **安全边界**：全程仅运行在 `/data/adb/` 用户态与 `system_server` 内存 Hook，**绝不修改 `boot` / `init_boot` / `system` / `vendor` 分区**。

## 核心能力（v1.7.0）
1. **应用内随时开关有线投屏（保留系统原生插线弹窗）**：
   - 插线时完全保留 ColorOS 原生「投屏 / 不投屏」确认弹窗；仅在确认开启投屏后才触发画面比例、刷新率与导航联动，选「不投屏」绝不误改平板比例。
   - 插线后随时可在 App 顶部卡片一键 **「开启投屏 / 关闭投屏」**（基于 `cmd display enable-display / disable-display`），无需反复拔插线。
2. **动态读取外接屏可用刷新率 + 硬件秒切高刷**：
   - 开启投屏后自动解析 `SurfaceFlinger --scheduler` 上报的当前外接显示器最高分辨率下**全部可用刷新率档位**（如 `60 / 75 / 100 / 120 / 144 / 165 / 180Hz`）并动态渲染为切换胶囊。
   - 通过高通 `vendor.qti.hardware.display.config.IDisplayConfig/default`（AIDL V14 `tx 6 setActiveConfig(EXTERNAL=2, hwcId)`）0.2s 硬件秒切 HWC/SDM 档位，突破 SurfaceFlinger Follower Display 60Hz 限制。
3. **自适应投屏画面比例（按物理分辨率动态计算）**：
   - 支持 **`16:9`**、**`16:10`**、**`21:9`**、**`原生比例`** 四档实时切换，根据设备 `wm size` 物理尺寸自动计算适配分辨率，退出投屏自动还原原生比例。
4. **亮屏镜像 vs 黑屏投屏（防误触唤醒）**：
   - **黑屏投屏模式**：仅关闭平板内屏背光（外接高刷画面保持正常输出），配合原生 ARM64 `touch_wake_grab`（内核 `EVIOCGRAB`）实现**轻触屏幕瞬间点亮并吞掉唤醒那一瞬的误触点击**，无操作（`5s / 8s / 15s / 30s`）自动重新熄屏，外接键鼠全程不受影响。
5. **ColorOS 16 导航模式与退出策略**：
   - 支持设置投屏时导航模式（`保持当前` / `虚拟三键` / `全面屏手势`），以及「退出投屏后自动切换为另一种模式 / 保留当前模式」开关，并彻底修复 ColorOS 16 下手势与三键叠层冲突问题。

## 环境要求
- **Root**：KernelSU（LKM 模式）或 Magisk
- **Zygisk / Xposed**：Zygisk Next + LSPosed / JingMatrix Vector Canary（兼容 Android 16）
- **SoC**：高通骁龙平台（支持 `vendor.qti.hardware.display.config.IDisplayConfig/default`）

## 目录结构
```text
├── app/                                             # LSPosed 模块 APK 源码 (com.fhaz.coloros.extdisplay)
├── scripts/ext_display_16x9.sh                      # KernelSU service.d 投屏守护 + 比例/导航/高通 HWC 切档脚本
├── scripts/touch_wake_grab.c                        # 黑屏防误触唤醒原生 C 源码 (EVIOCGRAB)
├── scripts/touch_wake_grab                          # 静态编译 ARM64 可执行文件
├── docs/step2-hook-spec.md                          # ColorOS 16 services.jar 反编译与 Hook 点规格书
└── releases/ColorOS16-ExtDisplay-v1.7.0-debug.apk   # 预编译安装包
```

## 快速部署
1. 安装 `releases/ColorOS16-ExtDisplay-v1.7.0-debug.apk`；
2. 在 LSPosed / Vector 中启用 `com.fhaz.coloros.extdisplay`，作用域仅勾选 **`系统框架 (system)`**，重启一次设备生效；
3. 将 `scripts/ext_display_16x9.sh` 与 `scripts/touch_wake_grab` 放入 `/data/adb/service.d/`（脚本保持 LF 换行，均 `chmod 0755`）；
4. 在 Root 管理器中授予 **「ColorOS 外接屏控制」** Root 权限，即可在 App 内一键控制。

## 常用 CLI 命令
```sh
# 查看当前外接屏连接与投屏状态（active / standby / unplugged）
su -c "/data/adb/service.d/ext_display_16x9.sh --cast-status"

# 开启 / 关闭外接屏投屏（保持插线待机，无需拔插）
su -c "/data/adb/service.d/ext_display_16x9.sh --cast-enable"
su -c "/data/adb/service.d/ext_display_16x9.sh --cast-disable"

# 列出当前外接屏最高分辨率下支持的全部刷新率
su -c "/data/adb/service.d/ext_display_16x9.sh --list-hz"

# 立即切换外接屏硬件刷新率（无需重插，如 60 / 120 / 144 / max）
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
