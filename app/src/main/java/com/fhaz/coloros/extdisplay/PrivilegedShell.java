package com.fhaz.coloros.extdisplay;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/**
 * Unified privileged command runner supporting both Root (su) and Shizuku (uid=2000 UserService).
 */
public final class PrivilegedShell {
    public enum Backend {
        ROOT,
        SHIZUKU,
        NONE
    }

    public static final String ROOT_SCRIPT = "/data/adb/service.d/ext_display_16x9.sh";
    public static final String SHIZUKU_SCRIPT = "/data/local/tmp/colorcast_ctl.sh";

    private static volatile Backend sBackend = Backend.NONE;
    private static volatile IShellService sShizukuService = null;
    private static volatile boolean sShizukuScriptReady = false;
    private static final Object sBindLock = new Object();

    private PrivilegedShell() {
    }

    public static Backend getBackend() {
        return sBackend;
    }

    public static boolean isShizukuBinderAlive() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isShizukuPermissionGranted() {
        try {
            if (!Shizuku.pingBinder()) return false;
            if (Shizuku.isPreV11()) return false;
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void requestShizukuPermission(int requestCode) {
        try {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                Shizuku.requestPermission(requestCode);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Detect best available backend (Root preferred; falls back to Shizuku).
     * Must be called on a background thread.
     */
    public static Backend detectBackend(Context ctx) {
        String idOut = execSu("id");
        if (idOut.contains("uid=0")) {
            sBackend = Backend.ROOT;
            return Backend.ROOT;
        }
        if (isShizukuPermissionGranted()) {
            if (ensureShizukuService(ctx)) {
                sBackend = Backend.SHIZUKU;
                ensureShizukuScript(ctx);
                return Backend.SHIZUKU;
            }
        }
        sBackend = Backend.NONE;
        return Backend.NONE;
    }

    private static boolean ensureShizukuService(Context ctx) {
        if (sShizukuService != null && sShizukuService.asBinder().pingBinder()) {
            return true;
        }
        synchronized (sBindLock) {
            if (sShizukuService != null && sShizukuService.asBinder().pingBinder()) {
                return true;
            }
            final CountDownLatch latch = new CountDownLatch(1);
            Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                    new ComponentName(ctx.getPackageName(), ShellUserService.class.getName()))
                    .daemon(false)
                    .processNameSuffix("shizuku_shell")
                    .debuggable(BuildConfig.DEBUG)
                    .version(BuildConfig.VERSION_CODE);
            ServiceConnection conn = new ServiceConnection() {
                @Override
                public void onServiceConnected(ComponentName name, IBinder binder) {
                    if (binder != null && binder.pingBinder()) {
                        sShizukuService = IShellService.Stub.asInterface(binder);
                    }
                    latch.countDown();
                }

                @Override
                public void onServiceDisconnected(ComponentName name) {
                    sShizukuService = null;
                    sShizukuScriptReady = false;
                }
            };
            try {
                Shizuku.bindUserService(args, conn);
                latch.await(4, TimeUnit.SECONDS);
            } catch (Throwable ignored) {
            }
            return sShizukuService != null && sShizukuService.asBinder().pingBinder();
        }
    }

    private static void ensureShizukuScript(Context ctx) {
        if (sShizukuScriptReady) {
            String ver = execViaShizuku("[ -x " + SHIZUKU_SCRIPT + " ] && " + SHIZUKU_SCRIPT + " --version 2>/dev/null");
            if (BuildConfig.VERSION_NAME.equals(ver.trim())) {
                return;
            }
        }
        try {
            IShellService svc = sShizukuService;
            if (svc == null) return;
            StringBuilder sb = new StringBuilder();
            try (InputStream in = ctx.getAssets().open("ext_display_16x9.sh");
                 BufferedReader br = new BufferedReader(new InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            if (svc.writeExecutable(SHIZUKU_SCRIPT, sb.toString())) {
                sShizukuScriptReady = true;
            }
        } catch (Throwable ignored) {
        }
    }

    public static String exec(Context ctx, String cmd) {
        if (sBackend == Backend.ROOT) {
            return execSu(cmd);
        }
        if (sBackend == Backend.SHIZUKU) {
            if (ensureShizukuService(ctx)) {
                return execViaShizuku(cmd);
            }
        }
        return "";
    }

    public static String execScript(Context ctx, String args) {
        if (sBackend == Backend.ROOT) {
            return execSu(ROOT_SCRIPT + " " + args);
        }
        if (sBackend == Backend.SHIZUKU) {
            if (ensureShizukuService(ctx)) {
                ensureShizukuScript(ctx);
                return execViaShizuku(SHIZUKU_SCRIPT + " " + args);
            }
        }
        return "";
    }

    public static String execSu(String cmd) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder out = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                if (out.length() > 0) out.append('\n');
                out.append(line);
            }
            p.waitFor();
            return out.toString().trim();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String execViaShizuku(String cmd) {
        try {
            IShellService svc = sShizukuService;
            if (svc == null) return "";
            String out = svc.exec(cmd);
            return out != null ? out.trim() : "";
        } catch (Throwable t) {
            sShizukuService = null;
            return "";
        }
    }
}
