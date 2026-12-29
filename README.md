# ColorOS 16 有线外接屏控制模块（OnePlus Pad 2 Pro / Android 16）

面向 **一加平板 2 Pro（OPD2413 / erhai）+ ColorOS 16（Android 16）** 的纯用户态有线投屏增强工具，解决 ColorOS 16 外接显示器强制镜像黑边、HDMI 2.0 扩展坞锁死 60Hz 以及 16:9 覆盖导致底部手势失效三大痛点。

> **安全边界**：全程仅运行在 `/data/adb/` 用户态与 `system_server` 内存 Hook，**绝不修改 `boot_a` / `init_boot_a` / `system` / `vendor` 分区**，兼容双系统 UniXNU 引导。

## 核心能力（v1.4.0）
1. **亮屏镜像 vs 黑屏投屏（触控点亮）实时切换**：
   - **黑屏投屏模式（Black Screen Mirror）**：仅关闭平板内屏背光（`/sys/class/backlight/panel0-backlight/brightness -> 0`），外接 2K 144Hz 画面保持完整输出；内核零耗电 `getevent` 监听触控，**轻触平板屏幕瞬间点亮**，无触控操作（可选 `5s / 8s / 15s / 30s`）自动重新熄屏，拔线自动还原。
   - **亮屏镜像模式**：双屏同步常亮 + 自动 16:9 无黑边自适应（`1908×3392` / `400 dpi`）。
2. **解锁 HDMI 2.0 扩展坞 60Hz 锁死 → 最高 2560×1440 @ 144Hz（DP 1.4 最高 180Hz）**：
   - 通过高通 `vendor.qti.hardware.display.config.IDisplayConfig/default`（AIDL V14 `tx 6 setActiveConfig(EXTERNAL=2, hwcId)`）动态匹配并切换高通 HWC/SDM 硬件 CRTC 档位，突破 SurfaceFlinger Follower Display 限制。
   - 实测 ULT-unite HDMI 2.0 扩展坞 + SKYWORTH F27G30Q Pro 稳定输出 **2560×1440 @ 144Hz**（`LM_Split: true`）。
3. **全面屏手势自动联动修复**：
   - 镜像 16:9 模式下自动切换三键导航（`com.android.internal.systemui.navbar.threebutton`），解决底部上滑手势热区被折叠的问题；拔线或切至独立扩展屏时自动恢复全面屏手势（`gestural`）。
4. **平板横屏双栏控制台 UI + 自适应图标 + 应急熔断开关**：
   - 顶部卡片直读高通 Composer3 实时硬件帧率（区分硬件真实帧率与 SurfaceFlinger 逻辑缓存）；
   - 点击刷新率胶囊 0.2s 硬件秒切（无需重插）；
   - 支持一键熔断：`su -c "setprop debug.fhaz.ext_hook disabled"`。

## 环境要求
- **Root**：KernelSU v3.3.2（LKM 模式）
- **Zygisk / Xposed**：Zygisk Next 1.5.3 + JingMatrix Vector Canary（≥ v2.0-3043，实测 `v2.2-3120` 完美兼容 Android 16）

## 目录结构
```text
├── app/                                      # LSPosed 模块 APK 源码 (com.fhaz.coloros.extdisplay)
├── scripts/ext_display_16x9.sh               # KernelSU service.d 热插拔协同 + 高通 IDisplayConfig 硬件切档脚本
├── docs/step2-hook-spec.md                   # ColorOS 16 services.jar 反编译与精准 Hook 点规格书
└── releases/ColorOS16-ExtDisplay-v1.3.0-debug.apk  # 预编译安装包
```

## 快速部署
1. 安装 `releases/ColorOS16-ExtDisplay-v1.3.0-debug.apk`；
2. 在 Vector（LSPosed）中启用 `com.fhaz.coloros.extdisplay`，作用域仅勾选 **`系统框架 (system)`**，重启一次平板生效；
3. 将 `scripts/ext_display_16x9.sh` 放入 `/data/adb/service.d/ext_display_16x9.sh`（LF 换行、`chmod 0755`）；
4. 在 KernelSU 管理器中授予 **「ColorOS 外接屏控制」** Root 权限，即可在平板 App 内一键切换硬件刷新率与导航模式。

## 常用 CLI 命令
```sh
# 立即切换外接屏硬件刷新率（无需重插，支持 60 / 120 / 144 / max）
su -c "/data/adb/service.d/ext_display_16x9.sh --apply-hz 144"

# 查看高通 Composer3 外接屏实时硬件帧率
su -c "/data/adb/service.d/ext_display_16x9.sh --status"

# 手动切换三键导航 / 恢复全面屏手势
su -c "/data/adb/service.d/ext_display_16x9.sh --nav-threebutton"
su -c "/data/adb/service.d/ext_display_16x9.sh --nav-gestural"

# 一键应急熔断（100% 放行系统原逻辑）
su -c "setprop debug.fhaz.ext_hook disabled"
```
