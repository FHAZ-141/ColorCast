package com.fhaz.coloros.extdisplay;

import android.util.SparseArray;
import android.view.Display;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * ColorOS 16 / Android 16 External Display Controller.
 * Scope: system (system_server) ONLY.
 *
 * Verified Hook points (aligned with docs/step2-hook-spec.md):
 *  A1. LocalDisplayAdapter$LocalDisplayDevice#getPreferredModeId()
 *  A2. LocalDisplayAdapter$LocalDisplayDevice#getDisplayDeviceInfoLocked()
 *  A3. DisplayModeDirector$DisplayObserver#isExternalDisplayLimitModeEnabled()
 *  A4. DisplayModeDirector$DisplayObserver#isRefreshRateSynchronizationEnabled()
 *  A5. LocalDisplayAdapter$LocalDisplayDevice#setDesiredDisplayModeSpecsAsync(IBinder, DesiredDisplayModeSpecs)
 *  B1. LocalDisplayAdapter$LocalDisplayDevice#shouldOwnContentOnly()
 *  B2. DisplayContent#isSystemDecorationsSupported()
 *  B3. DesktopModeHelper#shouldEnforceDeviceRestrictions()
 */
public class ExtDisplayHook implements IXposedHookLoadPackage {
    private static final String TAG = "[ColorOSExtDisplay] ";
    private static final int FLAG_OWN_CONTENT_ONLY = 128; // DisplayDeviceInfo.FLAG_OWN_CONTENT_ONLY
    private static final int TYPE_EXTERNAL = 2;           // Display.TYPE_EXTERNAL
    private static volatile int sLastLoggedDecorDisplayId = -1;

    private static void log(String msg) {
        XposedBridge.log(TAG + msg);
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"android".equals(lpparam.packageName) && !"system".equals(lpparam.packageName)) {
            return;
        }
        log("Loaded into system_server (" + lpparam.packageName + "). Current config: " + HookConfig.load());

        ClassLoader cl = lpparam.classLoader;
        hookLocalDisplayDevice(cl);
        hookDisplayModeDirector(cl);
        hookDisplayContent(cl);
        hookDesktopModeHelper(cl);
    }

    private static boolean isExternalLocalDisplay(Object localDisplayDevice) {
        try {
            boolean isFirst = XposedHelpers.getBooleanField(localDisplayDevice, "mIsFirstDisplay");
            if (isFirst) return false;
            Object staticInfo = XposedHelpers.getObjectField(localDisplayDevice, "mStaticDisplayInfo");
            if (staticInfo == null) return false;
            boolean isInternal = XposedHelpers.getBooleanField(staticInfo, "isInternal");
            return !isInternal;
        } catch (Throwable t) {
            return false;
        }
    }

    private static float resolveTargetFps(Object localDisplayDevice, int targetHz) {
        if (targetHz <= 0) return 0f;
        if (targetHz < 900) return (float) targetHz;
        try {
            @SuppressWarnings("unchecked")
            SparseArray<Object> supportedModes =
                    (SparseArray<Object>) XposedHelpers.getObjectField(localDisplayDevice, "mSupportedModes");
            if (supportedModes == null || supportedModes.size() == 0) return 0f;
            long maxPixels = 0;
            for (int i = 0; i < supportedModes.size(); i++) {
                Display.Mode m = (Display.Mode) XposedHelpers.getObjectField(supportedModes.valueAt(i), "mMode");
                if (m != null) {
                    long px = (long) m.getPhysicalWidth() * m.getPhysicalHeight();
                    if (px > maxPixels) maxPixels = px;
                }
            }
            float bestFps = 0f;
            for (int i = 0; i < supportedModes.size(); i++) {
                Display.Mode m = (Display.Mode) XposedHelpers.getObjectField(supportedModes.valueAt(i), "mMode");
                if (m == null) continue;
                if ((long) m.getPhysicalWidth() * m.getPhysicalHeight() != maxPixels) continue;
                if (m.getRefreshRate() > bestFps) bestFps = m.getRefreshRate();
            }
            return bestFps;
        } catch (Throwable t) {
            return 0f;
        }
    }

    /**
     * Find the Display.Mode with max physical resolution whose refresh rate is closest to targetHz.
     */
    private static int findBestModeId(Object localDisplayDevice, int targetHz) {
        if (targetHz <= 0) return -1;
        try {
            @SuppressWarnings("unchecked")
            SparseArray<Object> supportedModes =
                    (SparseArray<Object>) XposedHelpers.getObjectField(localDisplayDevice, "mSupportedModes");
            if (supportedModes == null || supportedModes.size() == 0) return -1;

            long maxPixels = 0;
            for (int i = 0; i < supportedModes.size(); i++) {
                Object rec = supportedModes.valueAt(i);
                Display.Mode m = (Display.Mode) XposedHelpers.getObjectField(rec, "mMode");
                if (m != null) {
                    long px = (long) m.getPhysicalWidth() * m.getPhysicalHeight();
                    if (px > maxPixels) maxPixels = px;
                }
            }

            int bestModeId = -1;
            if (targetHz >= 900) {
                float bestFps = 0f;
                for (int i = 0; i < supportedModes.size(); i++) {
                    Object rec = supportedModes.valueAt(i);
                    Display.Mode m = (Display.Mode) XposedHelpers.getObjectField(rec, "mMode");
                    if (m == null) continue;
                    long px = (long) m.getPhysicalWidth() * m.getPhysicalHeight();
                    if (px != maxPixels) continue;
                    if (m.getRefreshRate() > bestFps) {
                        bestFps = m.getRefreshRate();
                        bestModeId = m.getModeId();
                    }
                }
                return bestModeId;
            }

            float bestDiff = Float.MAX_VALUE;
            for (int i = 0; i < supportedModes.size(); i++) {
                Object rec = supportedModes.valueAt(i);
                Display.Mode m = (Display.Mode) XposedHelpers.getObjectField(rec, "mMode");
                if (m == null) continue;
                long px = (long) m.getPhysicalWidth() * m.getPhysicalHeight();
                if (px != maxPixels) continue;
                float diff = Math.abs(m.getRefreshRate() - targetHz);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    bestModeId = m.getModeId();
                }
            }
            if (bestDiff <= 3.0f) {
                return bestModeId;
            }
        } catch (Throwable t) {
            log("findBestModeId error: " + t);
        }
        return -1;
    }

    private void hookLocalDisplayDevice(ClassLoader cl) {
        final String clsName = "com.android.server.display.LocalDisplayAdapter$LocalDisplayDevice";
        try {
            // A1: getPreferredModeId()
            XposedHelpers.findAndHookMethod(clsName, cl, "getPreferredModeId", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    HookConfig cfg = HookConfig.load();
                    if (!cfg.enabled) return;
                    if (!isExternalLocalDisplay(param.thisObject)) return;

                    int origId = (Integer) param.getResult();
                    int bestId = findBestModeId(param.thisObject, cfg.refreshRate);
                    if (cfg.dryRun) {
                        log("[DRY-RUN] A1 getPreferredModeId: orig=" + origId + ", targetHz=" + cfg.refreshRate + ", matched=" + bestId);
                        return;
                    }
                    if (bestId != -1 && bestId != origId) {
                        XposedHelpers.setIntField(param.thisObject, "mDefaultModeId", bestId);
                        XposedHelpers.setIntField(param.thisObject, "mUserPreferredModeId", bestId);
                        param.setResult(bestId);
                        log("A1 getPreferredModeId overridden: " + origId + " -> " + bestId + " (" + cfg.refreshRate + "Hz)");
                    }
                }
            });
            log("Hooked A1: " + clsName + "#getPreferredModeId()");

            // A2: getDisplayDeviceInfoLocked()
            XposedHelpers.findAndHookMethod(clsName, cl, "getDisplayDeviceInfoLocked", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    HookConfig cfg = HookConfig.load();
                    if (!cfg.enabled) return;
                    if (!isExternalLocalDisplay(param.thisObject)) return;

                    Object info = param.getResult();
                    if (info == null) return;

                    if (cfg.dryRun) {
                        int defId = XposedHelpers.getIntField(info, "defaultModeId");
                        int flags = XposedHelpers.getIntField(info, "flags");
                        log("[DRY-RUN] A2 getDisplayDeviceInfoLocked: defaultModeId=" + defId + ", flags=0x" + Integer.toHexString(flags));
                        return;
                    }

                    if (cfg.refreshRate > 0) {
                        int bestId = findBestModeId(param.thisObject, cfg.refreshRate);
                        if (bestId != -1) {
                            XposedHelpers.setIntField(info, "defaultModeId", bestId);
                            XposedHelpers.setIntField(info, "userPreferredModeId", bestId);
                        }
                    }

                    int flags = XposedHelpers.getIntField(info, "flags");
                    if (cfg.isExtended()) {
                        if ((flags & FLAG_OWN_CONTENT_ONLY) == 0) {
                            XposedHelpers.setIntField(info, "flags", flags | FLAG_OWN_CONTENT_ONLY);
                        }
                    } else {
                        if ((flags & FLAG_OWN_CONTENT_ONLY) != 0) {
                            XposedHelpers.setIntField(info, "flags", flags & ~FLAG_OWN_CONTENT_ONLY);
                        }
                    }
                }
            });
            log("Hooked A2: " + clsName + "#getDisplayDeviceInfoLocked()");

            // B1: shouldOwnContentOnly()
            XposedHelpers.findAndHookMethod(clsName, cl, "shouldOwnContentOnly", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    HookConfig cfg = HookConfig.load();
                    if (!cfg.enabled) return;
                    if (!isExternalLocalDisplay(param.thisObject)) return;

                    boolean orig = (Boolean) param.getResult();
                    if (cfg.dryRun) {
                        log("[DRY-RUN] B1 shouldOwnContentOnly: orig=" + orig + ", cfg.mode=" + cfg.mode);
                        return;
                    }
                    boolean want = cfg.isExtended();
                    if (orig != want) {
                        param.setResult(want);
                        log("B1 shouldOwnContentOnly overridden: " + orig + " -> " + want);
                    }
                }
            });
            log("Hooked B1: " + clsName + "#shouldOwnContentOnly()");

            // A5: setDesiredDisplayModeSpecsAsync(IBinder, SurfaceControl.DesiredDisplayModeSpecs)
            Class<?> sfSpecsCls = XposedHelpers.findClass("android.view.SurfaceControl$DesiredDisplayModeSpecs", cl);
            XposedHelpers.findAndHookMethod(clsName, cl, "setDesiredDisplayModeSpecsAsync",
                    android.os.IBinder.class, sfSpecsCls, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    HookConfig cfg = HookConfig.load();
                    if (!cfg.enabled || cfg.dryRun || cfg.refreshRate <= 0) return;
                    if (!isExternalLocalDisplay(param.thisObject)) return;
                    Object specs = param.args[1];
                    if (specs == null) return;
                    try {
                        float resolvedFps = resolveTargetFps(param.thisObject, cfg.refreshRate);
                        if (resolvedFps <= 0f) return;
                        float minFps = resolvedFps - 1.0f;
                        float maxFps = resolvedFps + 1.0f;
                        XposedHelpers.setBooleanField(specs, "allowGroupSwitching", false);
                        for (String rangeField : new String[]{"primaryRanges", "appRequestRanges"}) {
                            Object ranges = XposedHelpers.getObjectField(specs, rangeField);
                            if (ranges == null) continue;
                            for (String sub : new String[]{"physical", "render"}) {
                                Object r = XposedHelpers.getObjectField(ranges, sub);
                                if (r != null) {
                                    XposedHelpers.setFloatField(r, "min", minFps);
                                    XposedHelpers.setFloatField(r, "max", maxFps);
                                }
                            }
                        }
                        log("A5 setDesiredDisplayModeSpecsAsync locked to [" + minFps + ", " + maxFps + "] Hz (allowGroupSwitching=false)");
                    } catch (Throwable t) {
                        log("A5 setDesiredDisplayModeSpecsAsync error: " + t);
                    }
                }
            });
            log("Hooked A5: " + clsName + "#setDesiredDisplayModeSpecsAsync()");
        } catch (Throwable t) {
            log("Failed hooking LocalDisplayDevice: " + t);
        }
    }

    private void hookDisplayModeDirector(ClassLoader cl) {
        final String clsName = "com.android.server.display.mode.DisplayModeDirector$DisplayObserver";
        try {
            // A3: isExternalDisplayLimitModeEnabled()
            XposedHelpers.findAndHookMethod(clsName, cl, "isExternalDisplayLimitModeEnabled", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    HookConfig cfg = HookConfig.load();
                    if (!cfg.enabled) return;
                    boolean orig = (Boolean) param.getResult();
                    if (cfg.dryRun) {
                        log("[DRY-RUN] A3 isExternalDisplayLimitModeEnabled: orig=" + orig);
                        return;
                    }
                    if (orig) {
                        param.setResult(false);
                        log("A3 isExternalDisplayLimitModeEnabled overridden: true -> false");
                    }
                }
            });
            log("Hooked A3: " + clsName + "#isExternalDisplayLimitModeEnabled()");

            // A4: isRefreshRateSynchronizationEnabled()
            XposedHelpers.findAndHookMethod(clsName, cl, "isRefreshRateSynchronizationEnabled", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    HookConfig cfg = HookConfig.load();
                    if (!cfg.enabled) return;
                    boolean orig = (Boolean) param.getResult();
                    if (cfg.dryRun) {
                        log("[DRY-RUN] A4 isRefreshRateSynchronizationEnabled: orig=" + orig);
                        return;
                    }
                    if (orig) {
                        param.setResult(false);
                        log("A4 isRefreshRateSynchronizationEnabled overridden: true -> false");
                    }
                }
            });
            log("Hooked A4: " + clsName + "#isRefreshRateSynchronizationEnabled()");
        } catch (Throwable t) {
            log("Failed hooking DisplayModeDirector$DisplayObserver: " + t);
        }
    }

    private void hookDisplayContent(ClassLoader cl) {
        final String clsName = "com.android.server.wm.DisplayContent";
        try {
            // B2: isSystemDecorationsSupported()
            XposedHelpers.findAndHookMethod(clsName, cl, "isSystemDecorationsSupported", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    HookConfig cfg = HookConfig.load();
                    if (!cfg.enabled) return;
                    boolean isDefault = XposedHelpers.getBooleanField(param.thisObject, "isDefaultDisplay");
                    if (isDefault) return;
                    Display display = (Display) XposedHelpers.getObjectField(param.thisObject, "mDisplay");
                    if (display == null) return;
                    int type = (Integer) XposedHelpers.callMethod(display, "getType");
                    if (type != TYPE_EXTERNAL) return;

                    boolean orig = (Boolean) param.getResult();
                    if (cfg.dryRun) {
                        log("[DRY-RUN] B2 isSystemDecorationsSupported(displayId=" + display.getDisplayId() + "): orig=" + orig);
                        return;
                    }
                    if (cfg.isExtended() && !orig) {
                        param.setResult(true);
                        int did = display.getDisplayId();
                        if (sLastLoggedDecorDisplayId != did) {
                            sLastLoggedDecorDisplayId = did;
                            log("B2 isSystemDecorationsSupported(displayId=" + did + ") overridden: false -> true");
                        }
                    }
                }
            });
            log("Hooked B2: " + clsName + "#isSystemDecorationsSupported()");
        } catch (Throwable t) {
            log("Failed hooking DisplayContent: " + t);
        }
    }

    private void hookDesktopModeHelper(ClassLoader cl) {
        final String clsName = "com.android.server.wm.DesktopModeHelper";
        try {
            // B3: shouldEnforceDeviceRestrictions()
            XposedHelpers.findAndHookMethod(clsName, cl, "shouldEnforceDeviceRestrictions", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    HookConfig cfg = HookConfig.load();
                    if (!cfg.enabled) return;
                    boolean orig = (Boolean) param.getResult();
                    if (cfg.dryRun) {
                        log("[DRY-RUN] B3 DesktopModeHelper.shouldEnforceDeviceRestrictions: orig=" + orig);
                        return;
                    }
                    if (cfg.isExtended() && orig) {
                        param.setResult(false);
                    }
                }
            });
            log("Hooked B3: " + clsName + "#shouldEnforceDeviceRestrictions()");
        } catch (Throwable t) {
            log("Failed hooking DesktopModeHelper: " + t);
        }
    }
}
