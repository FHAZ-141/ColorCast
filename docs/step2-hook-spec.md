# Step 2: ColorOS 16 (Android 16) 有线投屏反编译与精准 Hook 点规格书

> 生成时间：2026-12-29
> 反编译目标：`services.jar`（38.37 MiB）与 `oplus-services.jar`（26.35 MiB）
> 结论：**ColorOS 16 未在 `DisplayManagerServiceExtImpl` / `LogicalDisplayMapperExtImpl` 对有线外接屏（`type == 2`）做额外私有封锁**，核心逻辑全部位于标准 Android 16 `services.jar` 内，Hook 面极小且干净。

---

## 一、定位点 A：外接屏刷新率控制（解锁 HDMI/DP 外接屏高刷）

### 1. 根因代码链（已源码核实）
1. **`LocalDisplayAdapter$LocalDisplayDevice.updateDisplayPropertiesLocked`**（`LocalDisplayAdapter.java:377-409`）：
   - 热插拔初始化时，`mDefaultModeId = activeRecord.mMode.getModeId()`，直接沿用 SurfaceFlinger 上报的 EDID 首选模式（多数 HDMI 扩展坞默认上报 60Hz）。
   - `getPreferredModeId()`（`LocalDisplayAdapter.java:422-427`）优先返回 `mUserPreferredModeId`，否则返回 `mDefaultModeId`。
   - `getDisplayDeviceInfoLocked()`（`LocalDisplayAdapter.java:592-593`）写入 `mInfo.defaultModeId = getPreferredModeId()` 和 `mInfo.userPreferredModeId = this.mUserPreferredModeId`。
2. **`DisplayModeDirector$DisplayObserver`**（`DisplayModeDirector.java:1116-1288`）：
   - **重要避坑点**：在 `DisplayManagerFlags.java:442-447` 中，`isUserPreferredModeVoteEnabled()` 直接 `return isExternalDisplayLimitModeEnabled();`！因此 **不能** 直接 Hook `DisplayManagerFlags.isExternalDisplayLimitModeEnabled()` 返回 `false`，否则会连带关闭用户首选模式投票。
   - 正确隔离点在 `DisplayModeDirector$DisplayObserver.isExternalDisplayLimitModeEnabled()`（`DisplayModeDirector.java:1116`）与 `isRefreshRateSynchronizationEnabled()`（`DisplayModeDirector.java:1120`）：前者控制优先级 13 的外接屏分辨率/刷新率上限票，后者若为 `true` 会全局锁 59–61Hz 并禁用外接屏用户刷新率投票（`DisplayModeDirector.java:1243`）。

### 2. 精准 Hook 点清单（A 组，与 `ExtDisplayHook.java` 一一对应）
| 编号 | 类名 | 方法签名 | Hook 行为（仅外接物理屏 `!mStaticDisplayInfo.isInternal`） |
|---|---|---|---|
| **A1** | `com.android.server.display.LocalDisplayAdapter$LocalDisplayDevice` | `getPreferredModeId()` | 在 `mSupportedModes` 中匹配最大分辨率下最接近目标刷新率的 `modeId`，写回 `mDefaultModeId` / `mUserPreferredModeId` 并作为返回值。 |
| **A2** | `com.android.server.display.LocalDisplayAdapter$LocalDisplayDevice` | `getDisplayDeviceInfoLocked()` | 同步将目标 `modeId` 写入 `DisplayDeviceInfo.defaultModeId` / `userPreferredModeId`，并按配置维护 `FLAG_OWN_CONTENT_ONLY` 标志位。 |
| **A3** | `com.android.server.display.mode.DisplayModeDirector$DisplayObserver` | `isExternalDisplayLimitModeEnabled()` | 强制返回 `false`，解除外接屏优先级 13 的峰值分辨率/刷新率硬上限，同时保留 `DisplayManagerFlags.isUserPreferredModeVoteEnabled()` 为 `true`。 |
| **A4** | `com.android.server.display.mode.DisplayModeDirector$DisplayObserver` | `isRefreshRateSynchronizationEnabled()` | 强制返回 `false`，杜绝外接屏接入时触发 59–61Hz 全局同步锁帧。 |
| **A5** | `com.android.server.display.LocalDisplayAdapter$LocalDisplayDevice` | `setDesiredDisplayModeSpecsAsync(IBinder, SurfaceControl.DesiredDisplayModeSpecs)` | 将 `primaryRanges` / `appRequestRanges` 的 `physical` 与 `render` 锁定到目标刷新率区间并置 `allowGroupSwitching=true`。 |

> **实测补充（高通硬件切档）**：尽管 A1–A5 已将目标刷新率完整下发至 SurfaceFlinger，原生 `/system/bin/surfaceflinger` 仍将外接屏视为 `Follower Display` 而不主动派发 `DisplayModeController::setDesiredMode`。因此实际硬件帧率切换由守护脚本直接调用高通 `vendor.qti.hardware.display.config.IDisplayConfig/default`（AIDL V14 `tx 6 setActiveConfig(DisplayType.EXTERNAL=2, hwcId)`）完成。

---

## 二、定位点 B：镜像模式 vs 独立扩展屏（底层实验能力）

> **说明**：ColorCast 主界面默认聚焦高频实用的「亮屏镜像」与「黑屏投屏（防误触唤醒）」；以下 B1–B3 独立扩展屏能力仍完整保留在底层，可通过 `su -c "setprop debug.fhaz.ext_hook extended:144"` 按需启用测试。

### 1. 根因代码链（已源码核实）
1. **`LocalDisplayAdapter$LocalDisplayDevice.getDisplayDeviceInfoLocked()`**（`LocalDisplayAdapter.java:646-649, 1261-1264`）：
   - 调用 `shouldOwnContentOnly()`（读取资源 `!res.getBoolean(R.bool.config_magnification_area)`，对应 AOSP `config_localDisplaysMirrorContent`）；若为 `true`，则设置 `mInfo.flags |= 128`（`FLAG_OWN_CONTENT_ONLY`）。
2. **`DisplayManagerService$LocalService.getDisplayIdToMirror(int displayId)`**（`DisplayManagerService.java:5086-5110`）：
   - 检查 `boolean ownContent = (displayDevice.getDisplayDeviceInfoLocked().flags & 128) != 0 || isRearDisplay;`。
   - 若 `ownContent == true`，直接返回 `-1` → `DisplayContent.setDisplayMirroring()`（`DisplayContent.java:5526`）立即返回 `false`，**彻底不创建 `MirrorRoot`**。
   - 若 `ownContent == false`，返回 `0`（默认屏），强制挂载 `MirrorRoot` 镜像平板内屏。
3. **`LogicalDisplay.validateCanHostTasksLocked(boolean canHostTasks)`**（`LogicalDisplay.java:597-609`）：
   - 若 `(mPrimaryDisplayDevice.getDisplayDeviceInfoLocked().flags & 128) != 0`，直接返回 `true` → `canHostTasks = true`。
4. **`DisplayContent.isSystemDecorationsSupported()` & `isHomeSupported()`**（`DisplayContent.java:4610-4636`）：
   - 当外接屏允许系统装饰时，`isHomeSupported()` 同步为 `true`，可在外接屏独立启动桌面（如 Taskbar）与自由窗口应用，平板内屏保持原生分辨率不受任何影响。
5. **`DesktopModeHelper.shouldEnforceDeviceRestrictions()`**（`DesktopModeHelper.java:18-20`）：
   - 受 `persist.wm.debug.desktop_mode_enforce_device_restrictions` 控制，解除后可让系统判定设备支持 Android 16 桌面模式。

### 2. 精准 Hook 点清单（B 组）
| 编号 | 类名 | 方法签名 | Hook 行为（仅外接物理屏） |
|---|---|---|---|
| **B1** | `com.android.server.display.LocalDisplayAdapter$LocalDisplayDevice` | `shouldOwnContentOnly()` | 检查 `!mIsFirstDisplay && !mStaticDisplayInfo.isInternal`：配置为 `extended`（独立扩展屏）时返回 `true`（注入 `FLAG_OWN_CONTENT_ONLY` → 自动关闭 `MirrorRoot` 且开启 `canHostTasks=true`）；配置为 `mirror` 时返回 `false`（放行原生镜像）。 |
| **B2** | `com.android.server.wm.DisplayContent` | `isSystemDecorationsSupported()` | 仅当 `!isDefaultDisplay && mDisplay.getType() == 2` 且配置为 `extended` 时返回 `true`，确保外接屏支持独立系统装饰与 Home/Taskbar 启动器。 |
| **B3** | `com.android.server.wm.DesktopModeHelper` | `shouldEnforceDeviceRestrictions()` | 配置为 `extended` 时返回 `false`，解除 Android 16 桌面体验的机型资源限制。 |

---

## 三、安全熔断与热配置设计（Step 3 实施约束）
- **作用域**：仅勾选 `系统框架 (android)`。
- **熔断开关**：模块在每次 Hook 回调前读取 `/data/local/tmp/ext_hook.cfg`（或共享偏好降级读取）：
  - 若文件不存在或 `enabled=0` → **100% 放行原逻辑，不做任何修改**（防 `system_server` 软重启）。
  - 首次部署先跑「只打日志的空 Hook（`dry_run=1`）」验证 A1–A3 / B1–B3 全部方法签名 100% 命中，确认无异常后再开启实际逻辑。
- **配置字段示例**（`/data/local/tmp/ext_hook.cfg`）：
  ```ini
  enabled=1
  dry_run=0
  mode=extended       # mirror | extended
  refresh_rate=120    # auto | 60 | 120 | 144
  ```
- **热切换提示**：修改配置后，重新插拔外接屏（或通过 `cmd display` 禁用/启用外接屏）即可触发 `LocalDisplayDevice` 重建并立即生效，无需重启平板。
