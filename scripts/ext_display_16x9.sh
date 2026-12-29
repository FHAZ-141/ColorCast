#!/system/bin/sh
# OnePlus Pad 2 Pro (OPD2413 / ColorOS 16) External Display Controller Daemon
# Location: /data/adb/service.d/ext_display_16x9.sh (chmod 755, LF line endings)
# Safety: Pure userspace runtime control; never touches boot_a/init_boot_a/system/vendor.
#
# Modes:
#   --apply-hz <hz|max>  : Immediately switch external display HWC config via QTI IDisplayConfig
#   --status             : Print external display Qualcomm Composer3 hardware FPS & active config
#   --daemon             : Background hotplug monitor (auto-coordinates 16:9 mirror vs extended + HWC Hz)

TARGET_SIZE="1908x3392"
TARGET_DENSITY="400"
RELOAD_LAUNCHER=1
POLL_INTERVAL=2
DRM_STATUS="/sys/class/drm/card0-DP-1/status"
PID_FILE="/dev/.ext_display_16x9.pid"
LOG_FILE="/data/local/tmp/ext_display_16x9.log"
QTI_SVC="vendor.qti.hardware.display.config.IDisplayConfig/default"

log() {
    printf '%s %s\n' "$(date '+%m-%d %H:%M:%S')" "$1" >> "$LOG_FILE"
    if [ -f "$LOG_FILE" ] && [ "$(wc -l < "$LOG_FILE" 2>/dev/null)" -gt 200 ]; then
        tail -n 100 "$LOG_FILE" > "${LOG_FILE}.tmp" && mv "${LOG_FILE}.tmp" "$LOG_FILE"
    fi
}

# Parse Follower Display (external) modes from SurfaceFlinger scheduler and pick matching hwcId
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
    service call "$QTI_SVC" 6 i32 2 i32 "$hwc_id" >/dev/null 2>&1
    rc=$?
    log "HWC Hz applied: target=${req_hz} -> setActiveConfig(2, hwcId=$hwc_id) rc=$rc"
    echo "OK: hwcId=$hwc_id (target=${req_hz}Hz)"
    return $rc
}

print_hwc_status() {
    dumpsys android.hardware.graphics.composer3.IComposer/default 2>/dev/null | awk '
        /num configs: / { cfg=$0 }
        /Primary:false/ { in_ext=1; print cfg; print $0; next }
        in_ext && (/FPS min:/ || /Display WxH:/) { print $0 }
        in_ext && /Display WxH:/ { in_ext=0 }
    '
}

set_nav_threebutton() {
    cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton >/dev/null 2>&1 || \
        cmd overlay enable com.android.internal.systemui.navbar.threebutton >/dev/null 2>&1
    settings put secure hide_navigationbar_enable 0 >/dev/null 2>&1
    log "NAV -> switched to three-button bar (for 16:9 mirror bottom gesture compatibility)"
    echo "OK: 宸插垏鎹负涓夐敭瀵艰埅"
}

set_nav_gestural() {
    cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural >/dev/null 2>&1 || \
        cmd overlay enable com.android.internal.systemui.navbar.gestural >/dev/null 2>&1
    settings put secure hide_navigationbar_enable 1 >/dev/null 2>&1
    log "NAV -> restored full-screen gestural navigation"
    echo "OK: 宸叉仮澶嶅叏闈㈠睆鎵嬪娍"
}

# Handle one-shot CLI invocations before daemonizing
case "$1" in
    --apply-hz)
        apply_hwc_hz "$2"
        exit $?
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
    --daemon)
        ;;
    *)
        "$0" --daemon </dev/null >/dev/null 2>&1 &
        exit 0
        ;;
esac

# Read live config from SystemProperties override or LSPosed XSharedPreferences XML
read_hook_config() {
    CFG_ENABLED=0
    CFG_DRYRUN=0
    CFG_MODE="mirror"
    CFG_HZ=0
    CFG_AUTO_NAV=1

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
    if [ -n "$xml" ] && [ -r "$xml" ]; then
        grep -q 'name="enabled" value="true"' "$xml" && CFG_ENABLED=1
        grep -q 'name="dry_run" value="true"' "$xml" && CFG_DRYRUN=1
        grep -q 'name="auto_nav_fix" value="false"' "$xml" && CFG_AUTO_NAV=0
        if grep -q 'name="mode">extended<' "$xml"; then
            CFG_MODE="extended"
        else
            CFG_MODE="mirror"
        fi
        hz_val="$(sed -n 's/.*name="refresh_rate" value="\([0-9]*\)".*/\1/p' "$xml" | head -n 1)"
        [ -n "$hz_val" ] && CFG_HZ="$hz_val"
    fi
}

is_external_connected() {
    if [ -r "$DRM_STATUS" ]; then
        IFS= read -r st < "$DRM_STATUS" 2>/dev/null
        [ "$st" = "connected" ] && return 0 || return 1
    fi
    ext_ids="$(cmd display get-displays -i -t external 2>/dev/null)"
    [ -n "$ext_ids" ] && return 0 || return 1
}

apply_16x9() {
    wm size "$TARGET_SIZE" >/dev/null 2>&1
    wm density "$TARGET_DENSITY" >/dev/null 2>&1
    if [ "$RELOAD_LAUNCHER" = "1" ]; then
        am force-stop com.android.launcher >/dev/null 2>&1
    fi
    log "EXT CONNECTED (mirror) -> applied wm size $TARGET_SIZE, density $TARGET_DENSITY"
}

restore_native() {
    if wm size 2>/dev/null | grep -q "Override size"; then
        wm size reset >/dev/null 2>&1
        wm density reset >/dev/null 2>&1
        log "Restored native wm size & density (7:5)"
    fi
    if [ "$CFG_AUTO_NAV" = "1" ]; then
        set_nav_gestural >/dev/null 2>&1
    fi
}

on_ext_connected() {
    read_hook_config
    if [ "$CFG_ENABLED" = "1" ] && [ "$CFG_DRYRUN" = "0" ] && [ "$CFG_MODE" = "extended" ]; then
        restore_native
        log "EXT CONNECTED (extended) -> kept tablet native 7:5 & full-screen gestures"
    else
        apply_16x9
        if [ "$CFG_AUTO_NAV" = "1" ]; then
            set_nav_threebutton >/dev/null 2>&1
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
trap 'rm -f "$PID_FILE"; exit 0' INT TERM EXIT

log "Daemon started (pid=$$, drm_node=$DRM_STATUS)"

if is_external_connected; then
    state="connected"
    on_ext_connected
else
    state="disconnected"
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
            restore_native
        fi
    fi
done
