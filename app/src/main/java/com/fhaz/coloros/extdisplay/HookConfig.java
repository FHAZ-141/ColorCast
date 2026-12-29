package com.fhaz.coloros.extdisplay;

import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedHelpers;

/**
 * Dual-layer SELinux-safe configuration & kill-switch reader for system_server.
 *
 * Priority:
 * 1. SystemProperties "debug.fhaz.ext_hook":
 *    - "disabled" or "0" -> immediate kill-switch (100% passthrough)
 *    - "dry_run" -> enabled=true, dryRun=true (log-only signature verification)
 *    - "<mode>:<hz>" (e.g. "extended:120", "mirror:144", "extended:auto") -> CLI override
 * 2. XSharedPreferences (LSPosed MODE_WORLD_READABLE bridge from MainActivity UI)
 * 3. Default -> enabled=false (100% passthrough)
 */
public final class HookConfig {
    public static final String PKG_NAME = "com.fhaz.coloros.extdisplay";
    public static final String PREF_NAME = "ext_hook";
    public static final String PROP_OVERRIDE = "debug.fhaz.ext_hook";

    public static final String MODE_MIRROR = "mirror";
    public static final String MODE_BLACKSCREEN = "blackscreen";
    public static final String MODE_EXTENDED = "extended";

    public final boolean enabled;
    public final boolean dryRun;
    public final String mode;      // "mirror" | "extended"
    public final int refreshRate;  // 0 (auto) | 60 | 120 | 144

    private static volatile XSharedPreferences sPrefs;

    public HookConfig(boolean enabled, boolean dryRun, String mode, int refreshRate) {
        this.enabled = enabled;
        this.dryRun = dryRun;
        this.mode = mode;
        this.refreshRate = refreshRate;
    }

    public boolean isExtended() {
        return MODE_EXTENDED.equalsIgnoreCase(mode);
    }

    private static String getSystemProperty(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object val = XposedHelpers.callStaticMethod(sp, "get", key, "");
            return val != null ? val.toString().trim() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private static XSharedPreferences getPrefs() {
        if (sPrefs == null) {
            synchronized (HookConfig.class) {
                if (sPrefs == null) {
                    XSharedPreferences p = new XSharedPreferences(PKG_NAME, PREF_NAME);
                    p.makeWorldReadable();
                    sPrefs = p;
                }
            }
        }
        return sPrefs;
    }

    public static HookConfig load() {
        String prop = getSystemProperty(PROP_OVERRIDE);
        if ("disabled".equalsIgnoreCase(prop) || "0".equals(prop) || "off".equalsIgnoreCase(prop)) {
            return new HookConfig(false, false, MODE_MIRROR, 0);
        }
        if ("dry_run".equalsIgnoreCase(prop) || "dryrun".equalsIgnoreCase(prop)) {
            return new HookConfig(true, true, MODE_MIRROR, 0);
        }
        if (!prop.isEmpty()) {
            // Format: "extended:120" or "mirror:144" or "extended:auto"
            String[] parts = prop.split(":");
            String m = parts.length >= 1 && MODE_EXTENDED.equalsIgnoreCase(parts[0].trim())
                    ? MODE_EXTENDED : MODE_MIRROR;
            int hz = 0;
            if (parts.length >= 2) {
                try {
                    hz = Integer.parseInt(parts[1].trim());
                } catch (NumberFormatException ignored) {
                    hz = 0;
                }
            }
            return new HookConfig(true, false, m, hz);
        }

        try {
            XSharedPreferences prefs = getPrefs();
            prefs.reload();
            boolean enabled = prefs.getBoolean("enabled", false);
            boolean dryRun = prefs.getBoolean("dry_run", true);
            String mode = prefs.getString("mode", MODE_MIRROR);
            int hz = prefs.getInt("refresh_rate", 0);
            return new HookConfig(enabled, dryRun, mode, hz);
        } catch (Throwable t) {
            return new HookConfig(false, false, MODE_MIRROR, 0);
        }
    }

    @Override
    public String toString() {
        return "HookConfig{enabled=" + enabled + ", dryRun=" + dryRun + ", mode=" + mode + ", hz=" + refreshRate + "}";
    }
}
