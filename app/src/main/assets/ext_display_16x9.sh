#!/system/bin/sh
# ColorCast - ColorOS 16 / Android 16 External Display Controller Daemon (Qualcomm Snapdragon)
# Location: /data/adb/service.d/ext_display_16x9.sh (chmod 755, LF line endings)
# Safety: Pure userspace runtime control; never modifies boot/system/vendor partitions.

SCRIPT_VERSION="1.1.0"
RELOAD_LAUNCHER=1
POLL_INTERVAL=2
PID_FILE="/dev/.ext_display_16x9.pid"
BL_PID_FILE="/dev/.ext_blackscreen.pid"
BL_SAVED_FILE="/dev/.ext_saved_bl"
GRAB_BIN="/data/adb/service.d/touch_wake_grab"
if [ "$(id -u 2>/dev/null)" = "0" ]; then
    LOG_FILE="/data/local/tmp/ext_display_16x9.log"
else
    LOG_FILE="/data/local/tmp/colorcast_shizuku.log"
fi
QTI_SVC="vendor.qti.hardware.display.config.IDisplayConfig/default"

find_drm_status_node() {
    if [ -r "/sys/class/drm/card0-DP-1/status" ]; then
        echo "/sys/class/drm/card0-DP-1/status"
        return 0
    fi
    for p in /sys/class/drm/card*-DP-*/status /sys/class/drm/card*-HDMI-*/status; do
        if [ -r "$p" ]; then
            echo "$p"
            return 0
        fi
    done
    echo ""
}

find_backlight_node() {
    if [ -w "/sys/class/backlight/panel0-backlight/brightness" ]; then
        echo "/sys/class/backlight/panel0-backlight/brightness"
        return 0
    fi
    for p in /sys/class/backlight/*/brightness; do
        if [ -w "$p" ]; then
            echo "$p"
            return 0
        fi
    done
    echo "/sys/class/backlight/panel0-backlight/brightness"
}

DRM_STATUS="$(find_drm_status_node)"
BL_NODE="$(find_backlight_node)"

log() {
    printf '%s %s\n' "$(date '+%m-%d %H:%M:%S')" "$1" >> "$LOG_FILE" 2>/dev/null
    if [ -f "$LOG_FILE" ] && [ "$(wc -l < "$LOG_FILE" 2>/dev/null)" -gt 200 ]; then
        tail -n 100 "$LOG_FILE" > "${LOG_FILE}.tmp" 2>/dev/null && mv "${LOG_FILE}.tmp" "$LOG_FILE" 2>/dev/null
    fi
}

find_touch_device() {
    fallback=""
    for d in /sys/class/input/event*; do
        [ -r "$d/device/name" ] || continue
        IFS= read -r nm < "$d/device/name" 2>/dev/null
        case "$nm" in
            touchpanel)
                echo "/dev/input/$(basename "$d")"
                return 0
                ;;
            *touch*|*Touch*|*fts_ts*|*goodix*|*synaptics*|*sec_ts*|*gt9*)
                [ -z "$fallback" ] && fallback="/dev/input/$(basename "$d")"
                ;;
        esac
    done
    if [ -n "$fallback" ]; then
        echo "$fallback"
        return 0
    fi
    echo "/dev/input/event4"
}

get_fallback_backlight() {
    max_node="${BL_NODE%/*}/max_brightness"
    max_bl=""
    [ -r "$max_node" ] && IFS= read -r max_bl < "$max_node" 2>/dev/null
    if [ -n "$max_bl" ] && [ "$max_bl" -gt 0 ] 2>/dev/null; then
        fb=$(( max_bl * 35 / 100 ))
        [ "$fb" -lt 1 ] && fb=1
        echo "$fb"
    else
        echo "128"
    fi
}

restore_backlight() {
    [ -w "$BL_NODE" ] || return 0
    saved=""
    [ -r "$BL_SAVED_FILE" ] && IFS= read -r saved < "$BL_SAVED_FILE" 2>/dev/null
    cur=""
    IFS= read -r cur < "$BL_NODE" 2>/dev/null
    if [ -z "$saved" ] || [ "$saved" -le 0 ] 2>/dev/null; then
        saved="$(get_fallback_backlight)"
    fi
    max_node="${BL_NODE%/*}/max_brightness"
    max_bl=""
    [ -r "$max_node" ] && IFS= read -r max_bl < "$max_node" 2>/dev/null
    if [ -n "$max_bl" ] && [ "$max_bl" -gt 0 ] 2>/dev/null && [ "$saved" -gt "$max_bl" ] 2>/dev/null; then
        saved="$max_bl"
    fi
    if [ "$cur" = "0" ] || [ -z "$cur" ]; then
        echo "$saved" > "$BL_NODE" 2>/dev/null
    fi
}

save_and_blank_backlight() {
    [ -w "$BL_NODE" ] || return 0
    cur=""
    IFS= read -r cur < "$BL_NODE" 2>/dev/null
    if [ -n "$cur" ] && [ "$cur" -gt 0 ] 2>/dev/null; then
        echo "$cur" > "$BL_SAVED_FILE"
    fi
    echo 0 > "$BL_NODE" 2>/dev/null
}

stop_blackscreen() {
    # Kill any running EVIOCGRAB helper or legacy shell watcher (except current PID)
    if [ -f "$BL_PID_FILE" ]; then
        bpid="$(cat "$BL_PID_FILE" 2>/dev/null)"
        if [ -n "$bpid" ] && [ "$bpid" != "$$" ] && [ -d "/proc/$bpid" ]; then
            kill "$bpid" 2>/dev/null
            pkill -P "$bpid" 2>/dev/null
        fi
        rm -f "$BL_PID_FILE"
    fi
    pkill -f "touch_wake_grab" 2>/dev/null
    for p in $(pgrep -f "ext_display_16x9.sh --blackscreen-start" 2>/dev/null); do
        [ "$p" != "$$" ] && kill "$p" 2>/dev/null
    done
    restore_backlight
    log "BLACKSCREEN -> stopped & restored tablet backlight"
}

run_blackscreen_watcher() {
    idle_sec="$1"
    [ -z "$idle_sec" ] && idle_sec=8
    [ "$idle_sec" -lt 3 ] 2>/dev/null && idle_sec=3

    stop_blackscreen
    touch_dev="$(find_touch_device)"

    if [ -x "$GRAB_BIN" ]; then
        log "BLACKSCREEN -> EVIOCGRAB helper starting (idle=${idle_sec}s, touch=$touch_dev)"
        "$GRAB_BIN" "$touch_dev" "$BL_NODE" "$BL_SAVED_FILE" "$idle_sec" </dev/null >/dev/null 2>&1 &
        echo "$!" > "$BL_PID_FILE"
        return 0
    fi

    log "BLACKSCREEN -> fallback shell watcher starting (idle=${idle_sec}s, touch=$touch_dev)"
    (
        trap 'restore_backlight; rm -f "$BL_PID_FILE"; exit 0' INT TERM EXIT
        save_and_blank_backlight
        is_blank=1
        while true; do
            if [ "$is_blank" = "1" ]; then
                if timeout 2 getevent -c 1 "$touch_dev" >/dev/null 2>&1; then
                    restore_backlight
                    is_blank=0
                else
                    cur=""
                    IFS= read -r cur < "$BL_NODE" 2>/dev/null
                    if [ -n "$cur" ] && [ "$cur" != "0" ]; then
                        echo "$cur" > "$BL_SAVED_FILE"
                        echo 0 > "$BL_NODE" 2>/dev/null
                    fi
                fi
            else
                if timeout "$idle_sec" getevent -c 1 "$touch_dev" >/dev/null 2>&1; then
                    :
                else
                    save_and_blank_backlight
                    is_blank=1
                fi
            fi
        done
    ) </dev/null >/dev/null 2>&1 &
    echo "$!" > "$BL_PID_FILE"
}

find_ext_hwc_id() {
    want_hz="$1"
    [ -z "$want_hz" ] && return 1
    [ "$want_hz" = "max" ] && want_hz=999

    dumpsys SurfaceFlinger --scheduler 2>/dev/null | awk -v want="$want_hz" '
        /^Follower Display / { in_ext=1; next }
        in_ext && /^    displayManagerPolicy=/ { in_ext=0 }
        in_ext && /hwcId=/ {
            hwc=-1; w=0; h=0; fps=0;
            if (match($0, /hwcId=[0-9]+/)) {
                hwc = substr($0, RSTART+6, RLENGTH-6) + 0;
            }
            if (match($0, /resolution=[0-9]+x[0-9]+/)) {
                res = substr($0, RSTART+11, RLENGTH-11);
                split(res, wh, "x");
                w = wh[1] + 0; h = wh[2] + 0;
            }
            if (match($0, /vsyncRate=[0-9.]+/)) {
                fps = substr($0, RSTART+10, RLENGTH-10) + 0;
            }
            if (hwc >= 0 && w > 0 && h > 0 && fps > 0) {
                px = w * h;
                ids[n] = hwc; pxs[n] = px; fpss[n] = fps;
                if (px > max_px) max_px = px;
                n++;
            }
        }
        END {
            best_id = -1;
            if (want >= 900) {
                best_fps = 0;
                for (i = 0; i < n; i++) {
                    if (pxs[i] == max_px && fpss[i] > best_fps) {
                        best_fps = fpss[i];
                        best_id = ids[i];
                    }
                }
            } else {
                best_diff = 9999;
                for (i = 0; i < n; i++) {
                    if (pxs[i] != max_px) continue;
                    diff = fpss[i] - want;
                    if (diff < 0) diff = -diff;
                    if (diff < best_diff && diff <= 3.0) {
                        best_diff = diff;
                        best_id = ids[i];
                    }
                }
            }
            if (best_id >= 0) print best_id;
        }
    '
}

get_active_ext_hwc_id() {
    out="$(service call "$QTI_SVC" 5 i32 2 2>/dev/null)"
    # Parcel(00000000 00000002 '........') -> second 32-bit hex word is active hwcId
    hex="$(echo "$out" | sed -n 's/.*Parcel([[:space:]]*00000000[[:space:]]*\([0-9a-fA-F]\{8\}\).*/\1/p' | head -n 1)"
    if [ -n "$hex" ]; then
        printf '%d\n' "0x$hex" 2>/dev/null
    fi
}

apply_hwc_hz() {
    req_hz="$1"
    if [ -z "$req_hz" ] || [ "$req_hz" = "0" ] || [ "$req_hz" = "auto" ]; then
        return 0
    fi
    hwc_id="$(find_ext_hwc_id "$req_hz")"
    if [ -z "$hwc_id" ]; then
        log "HWC Hz skip: no matching hwcId for target=$req_hz"
        echo "ERR: no matching hwcId for target=${req_hz}Hz"
        return 1
    fi
    cur_hwc="$(get_active_ext_hwc_id)"
    if [ -n "$cur_hwc" ] && [ "$cur_hwc" = "$hwc_id" ]; then
        log "HWC Hz skip: already active (hwcId=$hwc_id, target=${req_hz})"
        echo "OK: 已处于目标刷新率 (hwcId=$hwc_id)"
        return 0
    fi
    sc_out="$(service call "$QTI_SVC" 6 i32 2 i32 "$hwc_id" 2>&1)"
    rc=$?
    if [ "$rc" = "0" ] && echo "$sc_out" | grep -q "00000000"; then
        log "HWC Hz applied: target=${req_hz} -> setActiveConfig(2, hwcId=$hwc_id) ok"
        echo "OK: hwcId=$hwc_id (target=${req_hz}Hz)"
        return 0
    else
        log "HWC Hz failed: target=${req_hz} hwcId=$hwc_id rc=$rc out=$sc_out"
        echo "ERR: 高通 HWC 硬件切档失败（当前设备或 HAL 可能不支持 IDisplayConfig V14）"
        return 1
    fi
}

set_dp_color_lock() {
    val="$1"
    [ "$(id -u 2>/dev/null)" = "0" ] || return 0
    if [ "$val" = "1" ]; then
        service call SurfaceFlinger 1023 i32 1 >/dev/null 2>&1
        log "DP COLOR LOCK -> enabled (SurfaceFlinger native color mode 1023=1)"
        echo "OK: 已开启 DP 防色域切换闪黑"
    else
        service call SurfaceFlinger 1023 i32 0 >/dev/null 2>&1
        log "DP COLOR LOCK -> restored normal color management (1023=0)"
        echo "OK: 已恢复系统默认色彩管理"
    fi
}

print_hwc_status() {
    dumpsys android.hardware.graphics.composer3.IComposer/default 2>/dev/null | awk '
        /num configs: / { cfg=$0 }
        /Primary:false/ { in_ext=1; print cfg; print $0; next }
        in_ext && (/FPS min:/ || /Display WxH:/) { print $0 }
        in_ext && /Display WxH:/ { in_ext=0 }
    '
}

list_ext_hz() {
    dumpsys SurfaceFlinger --scheduler 2>/dev/null | awk '
        /^Follower Display / { in_ext=1; next }
        in_ext && /^    displayManagerPolicy=/ { in_ext=0 }
        in_ext && /hwcId=/ {
            w=0; h=0; fps=0;
            if (match($0, /resolution=[0-9]+x[0-9]+/)) {
                res = substr($0, RSTART+11, RLENGTH-11);
                split(res, wh, "x");
                w = wh[1] + 0; h = wh[2] + 0;
            }
            if (match($0, /vsyncRate=[0-9.]+/)) {
                fps = int(substr($0, RSTART+10, RLENGTH-10) + 0.5);
            }
            if (w > 0 && h > 0 && fps > 0) {
                px = w * h;
                pxs[n] = px; fpss[n] = fps;
                if (px > max_px) { max_px = px; max_res = res; }
                n++;
            }
        }
        END {
            m = 0;
            for (i = 0; i < n; i++) {
                if (pxs[i] != max_px) continue;
                if (!seen[fpss[i]]++) {
                    vals[m++] = fpss[i];
                }
            }
            for (i = 0; i < m; i++) {
                for (j = i + 1; j < m; j++) {
                    if (vals[i] > vals[j]) {
                        t = vals[i]; vals[i] = vals[j]; vals[j] = t;
                    }
                }
            }
            out = "";
            for (i = 0; i < m; i++) {
                out = (out == "" ? vals[i] : out "," vals[i]);
            }
            if (out != "") {
                print "MAX_RES=" max_res;
                print "AVAILABLE_HZ=" out;
            }
        }
    '
}

set_nav_threebutton() {
    settings put --user 0 secure hide_navigationbar_enable 0 >/dev/null 2>&1
    settings put --user 0 secure navigation_mode 0 >/dev/null 2>&1
    cmd overlay disable --user 0 com.android.internal.systemui.navbar.gestural >/dev/null 2>&1
    cmd overlay enable-exclusive --user 0 --category com.android.internal.systemui.navbar.threebutton >/dev/null 2>&1 || \
        cmd overlay enable --user 0 com.android.internal.systemui.navbar.threebutton >/dev/null 2>&1
    if cmd overlay list --user 0 2>/dev/null | grep -q '\[x\] com.android.internal.systemui.navbar.threebutton'; then
        log "NAV -> switched to three-button bar (hide_nav=0, nav_mode=0)"
        echo "OK: 已切换为虚拟三键导航"
        return 0
    else
        log "NAV -> FAILED switching to three-button bar"
        echo "ERR: 切换虚拟三键失败"
        return 1
    fi
}

set_nav_gestural() {
    # ColorOS 16: writing 2 to hide_navigationbar_enable triggers the system observer
    # to switch NavigationModeController + Launcher Taskbar to NO_BUTTON (and normalizes to 3).
    settings put --user 0 secure hide_navigationbar_enable 2 >/dev/null 2>&1
    settings put --user 0 secure navigation_mode 2 >/dev/null 2>&1
    cmd overlay disable --user 0 com.android.internal.systemui.navbar.threebutton >/dev/null 2>&1
    cmd overlay enable-exclusive --user 0 --category com.android.internal.systemui.navbar.gestural >/dev/null 2>&1 || \
        cmd overlay enable --user 0 com.android.internal.systemui.navbar.gestural >/dev/null 2>&1
    if cmd overlay list --user 0 2>/dev/null | grep -q '\[x\] com.android.internal.systemui.navbar.gestural'; then
        log "NAV -> switched to full-screen gestural (hide_nav=2->3, nav_mode=2)"
        echo "OK: 已切换为全面屏手势"
        return 0
    else
        log "NAV -> FAILED switching to full-screen gestural"
        echo "ERR: 切换全面屏手势失败"
        return 1
    fi
}

compute_ratio_size() {
    num="$1"
    den="$2"
    phys="$(wm size 2>/dev/null | sed -n 's/^Physical size:[[:space:]]*\([0-9]*x[0-9]*\).*/\1/p' | head -n 1)"
    pw="${phys%x*}"
    ph="${phys#*x}"
    if [ -z "$pw" ] || [ -z "$ph" ] || [ "$pw" -le 0 ] 2>/dev/null || [ "$ph" -le 0 ] 2>/dev/null; then
        return 1
    fi
    if [ "$pw" -le "$ph" ]; then
        # Portrait-native panel: keep height (long edge), crop width to den/num
        nw=$(( (ph * den / num) / 2 * 2 ))
        [ "$nw" -gt "$pw" ] && nw="$pw"
        echo "${nw}x${ph}"
    else
        # Landscape-native panel: keep width (long edge), crop height to den/num
        nh=$(( (pw * den / num) / 2 * 2 ))
        [ "$nh" -gt "$ph" ] && nh="$ph"
        echo "${pw}x${nh}"
    fi
}

compute_scaled_density() {
    pct="$1"
    pdpi="$(wm density 2>/dev/null | sed -n 's/^Physical density:[[:space:]]*\([0-9]*\).*/\1/p' | head -n 1)"
    if [ -z "$pdpi" ] || [ "$pdpi" -le 0 ] 2>/dev/null; then
        return 1
    fi
    echo $(( pdpi * pct / 100 ))
}

apply_size_if_changed() {
    target_sz="$1"
    target_dpi="$2"
    cur_ov="$(wm size 2>/dev/null | sed -n 's/^Override size:[[:space:]]*\([0-9]*x[0-9]*\).*/\1/p' | head -n 1)"
    if [ -n "$target_sz" ] && [ "$cur_ov" = "$target_sz" ]; then
        return 0
    fi
    [ -n "$target_sz" ] && wm size "$target_sz" >/dev/null 2>&1
    [ -n "$target_dpi" ] && wm density "$target_dpi" >/dev/null 2>&1
    [ "$RELOAD_LAUNCHER" = "1" ] && am force-stop com.android.launcher >/dev/null 2>&1
}

apply_aspect_ratio() {
    ratio="$1"
    [ -z "$ratio" ] && ratio="16:9"
    case "$ratio" in
        16:9)
            sz="$(compute_ratio_size 16 9)"
            dpi="$(compute_scaled_density 95)"
            apply_size_if_changed "$sz" "$dpi"
            log "RATIO -> applied 16:9 ($sz, dpi $dpi)"
            echo "OK: 已切换为 16:9（${sz}）"
            ;;
        16:10)
            sz="$(compute_ratio_size 16 10)"
            dpi="$(compute_scaled_density 95)"
            apply_size_if_changed "$sz" "$dpi"
            log "RATIO -> applied 16:10 ($sz, dpi $dpi)"
            echo "OK: 已切换为 16:10（${sz}）"
            ;;
        21:9)
            sz="$(compute_ratio_size 21 9)"
            dpi="$(compute_scaled_density 85)"
            apply_size_if_changed "$sz" "$dpi"
            log "RATIO -> applied 21:9 ($sz, dpi $dpi)"
            echo "OK: 已切换为 21:9（${sz}）"
            ;;
        native|reset)
            if wm size 2>/dev/null | grep -q "Override size"; then
                wm size reset >/dev/null 2>&1
                wm density reset >/dev/null 2>&1
            fi
            log "RATIO -> restored native display ratio"
            echo "OK: 已恢复屏幕原生比例"
            ;;
        *)
            sz="$(compute_ratio_size 16 9)"
            apply_size_if_changed "$sz" ""
            log "RATIO -> fallback 16:9 ($sz)"
            echo "OK: 已切换为 16:9"
            ;;
    esac
}

get_ext_display_id_any() {
    cmd display get-displays -c android.hardware.display.category.ALL_INCLUDING_DISABLED -i -t external 2>/dev/null | head -n 1 | tr -d ' \t\r\n'
}

get_ext_display_id_active() {
    cmd display get-displays -i -t external 2>/dev/null | head -n 1 | tr -d ' \t\r\n'
}

print_cast_status() {
    any_id="$(get_ext_display_id_any)"
    act_id="$(get_ext_display_id_active)"
    if [ -n "$act_id" ]; then
        echo "CAST_STATE=active"
        echo "EXT_ID=$act_id"
    elif [ -n "$any_id" ]; then
        echo "CAST_STATE=standby"
        echo "EXT_ID=$any_id"
    else
        echo "CAST_STATE=unplugged"
        echo "EXT_ID="
    fi
}

cast_enable() {
    id="$(get_ext_display_id_any)"
    if [ -z "$id" ]; then
        echo "ERR: 未检测到外接显示器物理连接，请先插线"
        return 1
    fi
    cmd display enable-display "$id" >/dev/null 2>&1
    rc=$?
    log "CAST -> enable-display $id rc=$rc"
    if [ "$rc" = "0" ]; then
        echo "OK: 已开启外接屏投屏（Display #$id）"
        return 0
    else
        echo "ERR: 开启投屏失败 (rc=$rc)"
        return 1
    fi
}

cast_disable() {
    id="$(get_ext_display_id_any)"
    if [ -z "$id" ]; then
        echo "ERR: 未检测到外接显示器"
        return 1
    fi
    cmd display disable-display "$id" >/dev/null 2>&1
    rc=$?
    log "CAST -> disable-display $id rc=$rc"
    if [ "$rc" = "0" ]; then
        echo "OK: 已关闭外接屏投屏（插线待机，可随时重开）"
        return 0
    else
        echo "ERR: 关闭投屏失败 (rc=$rc)"
        return 1
    fi
}

print_nav_status() {
    if cmd overlay list --user 0 2>/dev/null | grep -q '\[x\] com.android.internal.systemui.navbar.threebutton'; then
        echo "NAV_STATE=threebutton"
    elif cmd overlay list --user 0 2>/dev/null | grep -q '\[x\] com.android.internal.systemui.navbar.gestural'; then
        echo "NAV_STATE=gestural"
    else
        nm="$(settings get --user 0 secure navigation_mode 2>/dev/null)"
        if [ "$nm" = "0" ]; then
            echo "NAV_STATE=threebutton"
        else
            echo "NAV_STATE=gestural"
        fi
    fi
}

case "$1" in
    --version)
        echo "$SCRIPT_VERSION"
        exit 0
        ;;
    --nav-status)
        print_nav_status
        exit 0
        ;;
    --cast-status)
        print_cast_status
        exit 0
        ;;
    --cast-enable)
        cast_enable
        exit $?
        ;;
    --cast-disable)
        cast_disable
        exit $?
        ;;
    --apply-hz)
        apply_hwc_hz "$2"
        exit $?
        ;;
    --list-hz)
        list_ext_hz
        exit 0
        ;;
    --apply-ratio)
        apply_aspect_ratio "$2"
        exit 0
        ;;
    --status)
        print_hwc_status
        exit 0
        ;;
    --nav-threebutton)
        set_nav_threebutton
        exit 0
        ;;
    --nav-gestural)
        set_nav_gestural
        exit 0
        ;;
    --blackscreen-start)
        run_blackscreen_watcher "${2:-8}"
        echo "OK: 黑屏投屏已开启（防误触唤醒，${2:-8}秒无操作自动息屏）"
        exit 0
        ;;
    --blackscreen-stop)
        stop_blackscreen
        echo "OK: 已恢复平板内屏常亮"
        exit 0
        ;;
    --color-lock-on)
        set_dp_color_lock 1
        exit 0
        ;;
    --color-lock-off)
        set_dp_color_lock 0
        exit 0
        ;;
    --daemon)
        ;;
    *)
        "$0" --daemon </dev/null >/dev/null 2>&1 &
        exit 0
        ;;
esac

read_hook_config() {
    CFG_ENABLED=0
    CFG_DRYRUN=0
    CFG_MODE="mirror"
    CFG_HZ=0
    CFG_RATIO="16:9"
    CFG_NAV_MODE="threebutton"
    CFG_NAV_SWITCH_ON_EXIT=1
    CFG_DP_COLOR_LOCK=1
    CFG_BLACK_SEC=8

    prop="$(getprop debug.fhaz.ext_hook 2>/dev/null)"
    if [ "$prop" = "disabled" ] || [ "$prop" = "0" ] || [ "$prop" = "off" ]; then
        return
    elif [ "$prop" = "dry_run" ] || [ "$prop" = "dryrun" ]; then
        CFG_ENABLED=1
        CFG_DRYRUN=1
        return
    elif [ -n "$prop" ]; then
        CFG_ENABLED=1
        CFG_DRYRUN=0
        CFG_MODE="${prop%%:*}"
        hz_part="${prop#*:}"
        [ "$hz_part" != "$prop" ] && [ "$hz_part" != "auto" ] && CFG_HZ="$hz_part"
        return
    fi

    xml="$(ls /data/misc/*/prefs/com.fhaz.coloros.extdisplay/ext_hook.xml 2>/dev/null | head -n 1)"
    if [ -z "$xml" ] || [ ! -r "$xml" ]; then
        if [ -r "/data/user/0/com.fhaz.coloros.extdisplay/shared_prefs/ext_hook.xml" ]; then
            xml="/data/user/0/com.fhaz.coloros.extdisplay/shared_prefs/ext_hook.xml"
        elif [ -r "/data/data/com.fhaz.coloros.extdisplay/shared_prefs/ext_hook.xml" ]; then
            xml="/data/data/com.fhaz.coloros.extdisplay/shared_prefs/ext_hook.xml"
        fi
    fi
    if [ -n "$xml" ] && [ -r "$xml" ]; then
        grep -q 'name="enabled" value="true"' "$xml" && CFG_ENABLED=1
        grep -q 'name="dry_run" value="true"' "$xml" && CFG_DRYRUN=1

        # Aspect ratio
        ratio_val="$(sed -n 's/.*name="aspect_ratio">\([^<]*\)<.*/\1/p' "$xml" | head -n 1)"
        [ -n "$ratio_val" ] && CFG_RATIO="$ratio_val"

        # Navigation mode on cast: threebutton | gestural | keep
        nav_val="$(sed -n 's/.*name="nav_mode">\([^<]*\)<.*/\1/p' "$xml" | head -n 1)"
        if [ -n "$nav_val" ]; then
            CFG_NAV_MODE="$nav_val"
        elif grep -q 'name="auto_nav_fix" value="false"' "$xml"; then
            CFG_NAV_MODE="keep"
        fi

        # Navigation exit policy: true = switch to the other mode; false = keep current mode
        if grep -q 'name="nav_switch_on_exit" value="false"' "$xml"; then
            CFG_NAV_SWITCH_ON_EXIT=0
        else
            CFG_NAV_SWITCH_ON_EXIT=1
        fi

        # DP anti-flicker native color lock (default on)
        if grep -q 'name="dp_color_lock" value="false"' "$xml"; then
            CFG_DP_COLOR_LOCK=0
        else
            CFG_DP_COLOR_LOCK=1
        fi

        if grep -q 'name="mode">blackscreen<' "$xml"; then
            CFG_MODE="blackscreen"
        elif grep -q 'name="mode">extended<' "$xml"; then
            CFG_MODE="extended"
        else
            CFG_MODE="mirror"
        fi
        hz_val="$(sed -n 's/.*name="refresh_rate" value="\([0-9]*\)".*/\1/p' "$xml" | head -n 1)"
        [ -n "$hz_val" ] && CFG_HZ="$hz_val"
        bs_val="$(sed -n 's/.*name="black_timeout" value="\([0-9]*\)".*/\1/p' "$xml" | head -n 1)"
        [ -n "$bs_val" ] && CFG_BLACK_SEC="$bs_val"
    fi
}

is_external_connected() {
    # Fast-path: when physical DP/HDMI cable is unplugged, exit immediately with zero Binder overhead.
    if [ -r "$DRM_STATUS" ]; then
        IFS= read -r st < "$DRM_STATUS" 2>/dev/null
        [ "$st" = "connected" ] || return 1
    fi
    # Cable is physically plugged in: only treat as active when ColorOS has enabled the
    # external LogicalDisplay (i.e. user tapped "投屏", NOT waiting for consent or "不投屏").
    # `cmd display get-displays -i -t external` omits disabled displays by default
    # (LogicalDisplayMapper.getDisplayIdsLocked with includeDisabled=false).
    ext_ids="$(cmd display get-displays -i -t external 2>/dev/null | tr -d ' \t\r\n')"
    case "$ext_ids" in
        *[0-9]*) return 0 ;;
        *) return 1 ;;
    esac
}

apply_16x9() {
    apply_aspect_ratio "$CFG_RATIO" >/dev/null 2>&1
    log "EXT CONNECTED ($CFG_MODE, ratio=$CFG_RATIO)"
}

restore_native() {
    stop_blackscreen
    set_dp_color_lock 0 >/dev/null 2>&1
    if wm size 2>/dev/null | grep -q "Override size"; then
        wm size reset >/dev/null 2>&1
        wm density reset >/dev/null 2>&1
        log "Restored native wm size & density"
    fi
    if [ "$CFG_NAV_SWITCH_ON_EXIT" = "1" ]; then
        sleep 0.5
        if [ "$CFG_NAV_MODE" = "threebutton" ]; then
            set_nav_gestural >/dev/null 2>&1
        elif [ "$CFG_NAV_MODE" = "gestural" ]; then
            set_nav_threebutton >/dev/null 2>&1
        fi
    else
        log "NAV -> kept current navigation mode on exit"
    fi
}

on_ext_connected() {
    read_hook_config
    if [ "$CFG_DP_COLOR_LOCK" = "1" ]; then
        set_dp_color_lock 1 >/dev/null 2>&1
    else
        set_dp_color_lock 0 >/dev/null 2>&1
    fi
    if [ "$CFG_ENABLED" = "1" ] && [ "$CFG_DRYRUN" = "0" ] && [ "$CFG_MODE" = "extended" ]; then
        restore_native
        log "EXT CONNECTED (extended) -> kept tablet native ratio"
    else
        apply_16x9
        if [ "$CFG_NAV_MODE" = "threebutton" ]; then
            set_nav_threebutton >/dev/null 2>&1
        elif [ "$CFG_NAV_MODE" = "gestural" ]; then
            set_nav_gestural >/dev/null 2>&1
        fi
        if [ "$CFG_ENABLED" = "1" ] && [ "$CFG_DRYRUN" = "0" ] && [ "$CFG_MODE" = "blackscreen" ]; then
            run_blackscreen_watcher "$CFG_BLACK_SEC"
        else
            stop_blackscreen
        fi
    fi
    if [ "$CFG_ENABLED" = "1" ] && [ "$CFG_DRYRUN" = "0" ] && [ "$CFG_HZ" -gt 0 ] 2>/dev/null; then
        sleep 0.5
        apply_hwc_hz "$CFG_HZ" >/dev/null 2>&1
    fi
}

while [ "$(getprop sys.boot_completed)" != "1" ]; do
    sleep 2
done
sleep 3

if [ -f "$PID_FILE" ]; then
    old_pid="$(cat "$PID_FILE" 2>/dev/null)"
    if [ -n "$old_pid" ] && [ "$old_pid" != "$$" ] && [ -d "/proc/$old_pid" ]; then
        exit 0
    fi
fi
echo "$$" > "$PID_FILE"
trap 'stop_blackscreen; rm -f "$PID_FILE"; exit 0' INT TERM EXIT

log "Daemon started (pid=$$, drm_node=$DRM_STATUS)"

if is_external_connected; then
    state="connected"
    on_ext_connected
else
    state="disconnected"
    read_hook_config
    restore_native
fi

while true; do
    sleep "$POLL_INTERVAL"
    if is_external_connected; then
        if [ "$state" != "connected" ]; then
            sleep 1.5
            if is_external_connected; then
                state="connected"
                on_ext_connected
            fi
        fi
    else
        if [ "$state" != "disconnected" ]; then
            state="disconnected"
            read_hook_config
            restore_native
        fi
    fi
done
