package com.fhaz.coloros.extdisplay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Display;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight foreground monitor service for Shizuku (non-Root) mode.
 * Uses DisplayManager.DisplayListener (zero polling) to automatically apply
 * ratio, hardware refresh rate, and navigation policy when casting starts/stops.
 */
public class CastMonitorService extends Service {
    private static final String CHANNEL_ID = "colorcast_shizuku_monitor";
    private static final int NOTIF_ID = 1042;

    private DisplayManager mDisplayManager;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService mExec = Executors.newSingleThreadExecutor();
    private boolean mWasCasting = false;

    private final DisplayManager.DisplayListener mListener = new DisplayManager.DisplayListener() {
        @Override
        public void onDisplayAdded(int displayId) {
            if (displayId != Display.DEFAULT_DISPLAY) {
                mHandler.postDelayed(() -> onCastStateChanged(true), 1200);
            }
        }

        @Override
        public void onDisplayRemoved(int displayId) {
            if (displayId != Display.DEFAULT_DISPLAY) {
                mHandler.postDelayed(() -> onCastStateChanged(false), 400);
            }
        }

        @Override
        public void onDisplayChanged(int displayId) {
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        Notification notif = buildNotification("正在后台监听有线投屏（Shizuku 免 Root 模式）");
        startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);

        mDisplayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        if (mDisplayManager != null) {
            mWasCasting = hasActiveExternalDisplay();
            mDisplayManager.registerDisplayListener(mListener, mHandler);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (mDisplayManager != null) {
            mDisplayManager.unregisterDisplayListener(mListener);
        }
        mHandler.removeCallbacksAndMessages(null);
        mExec.shutdownNow();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @SuppressWarnings("deprecation")
    private SharedPreferences openPrefs() {
        try {
            return getSharedPreferences(HookConfig.PREF_NAME, Context.MODE_WORLD_READABLE);
        } catch (SecurityException e) {
            return getSharedPreferences(HookConfig.PREF_NAME, Context.MODE_PRIVATE);
        }
    }

    private boolean hasActiveExternalDisplay() {
        if (mDisplayManager == null) return false;
        for (Display d : mDisplayManager.getDisplays()) {
            if (d.getDisplayId() != Display.DEFAULT_DISPLAY) {
                return true;
            }
        }
        return false;
    }

    private void onCastStateChanged(boolean added) {
        boolean nowCasting = hasActiveExternalDisplay();
        if (nowCasting == mWasCasting) return;
        mWasCasting = nowCasting;

        SharedPreferences prefs = openPrefs();
        if (!prefs.getBoolean("enabled", true)) return;

        final String ratio = prefs.getString("aspect_ratio", "16:9");
        final int hz = prefs.getInt("refresh_rate", 999);
        final String navMode = prefs.getString("nav_mode", "threebutton");
        final boolean navSwitchOnExit = prefs.getBoolean("nav_switch_on_exit", true);

        mExec.execute(() -> {
            if (PrivilegedShell.detectBackend(this) != PrivilegedShell.Backend.SHIZUKU) {
                return;
            }
            if (nowCasting) {
                PrivilegedShell.execScript(this, "--apply-ratio " + ratio);
                if ("threebutton".equals(navMode)) {
                    PrivilegedShell.execScript(this, "--nav-threebutton");
                } else if ("gestural".equals(navMode)) {
                    PrivilegedShell.execScript(this, "--nav-gestural");
                }
                if (hz > 0) {
                    try {
                        Thread.sleep(400);
                    } catch (InterruptedException ignored) {
                    }
                    PrivilegedShell.execScript(this, "--apply-hz " + hz);
                }
            } else {
                PrivilegedShell.execScript(this, "--apply-ratio native");
                if (navSwitchOnExit) {
                    try {
                        Thread.sleep(400);
                    } catch (InterruptedException ignored) {
                    }
                    if ("threebutton".equals(navMode)) {
                        PrivilegedShell.execScript(this, "--nav-gestural");
                    } else if ("gestural".equals(navMode)) {
                        PrivilegedShell.execScript(this, "--nav-threebutton");
                    }
                }
            }
        });
    }

    private void createChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "ColorCast Shizuku 投屏监听", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("免 Root 模式下监听有线投屏状态并自动应用比例与刷新率");
            nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String text) {
        Intent launch = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, launch,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("ColorCast")
                .setContentText(text)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }
}
