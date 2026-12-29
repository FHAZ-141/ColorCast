package com.fhaz.coloros.extdisplay;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    private static final String APP_VERSION = "1.1.0";
    private static final int REQ_SHIZUKU = 1001;
    private static final String DAEMON_DIR = "/data/adb/service.d";
    private static final String DAEMON_SCRIPT = DAEMON_DIR + "/ext_display_16x9.sh";
    private static final String GRAB_BIN = DAEMON_DIR + "/touch_wake_grab";

    private SharedPreferences mPrefs;
    private boolean mWorldReadableOk = false;
    private boolean mIsDark = false;
    private PrivilegedShell.Backend mBackend = PrivilegedShell.Backend.NONE;
    private final ExecutorService mRootExec = Executors.newSingleThreadExecutor();
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private DisplayManager mDisplayManager;
    private final Runnable mDebouncedRefresh = this::refreshDisplayStatus;

    private final Shizuku.OnRequestPermissionResultListener mShizukuPermListener = (requestCode, grantResult) -> {
        if (requestCode == REQ_SHIZUKU) {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Shizuku 授权成功，正在初始化免 Root 模式...", Toast.LENGTH_SHORT).show();
                refreshDisplayStatus();
            } else {
                Toast.makeText(this, "Shizuku 授权被拒绝", Toast.LENGTH_SHORT).show();
            }
        }
    };

    private final DisplayManager.DisplayListener mDisplayListener = new DisplayManager.DisplayListener() {
        @Override
        public void onDisplayAdded(int displayId) {
            scheduleRefresh(500);
        }

        @Override
        public void onDisplayRemoved(int displayId) {
            scheduleRefresh(500);
        }

        @Override
        public void onDisplayChanged(int displayId) {
            if (displayId != Display.DEFAULT_DISPLAY) {
                scheduleRefresh(500);
            }
        }
    };

    // Theme palette
    private int cBg;
    private int cCard;
    private int cCardBorder;
    private int cSurfaceAlt;
    private int cTextPrimary;
    private int cTextSecondary;
    private int cAccent;
    private int cAccentSoft;
    private int cGreen;
    private int cGreenSoft;
    private int cAmber;
    private int cAmberSoft;

    // State
    private String mSelectedMode = HookConfig.MODE_MIRROR;
    private int mSelectedHz = 999;
    private int mBlackTimeoutSec = 8;
    private String mSelectedRatio = "16:9";
    private String mSelectedNavMode = "threebutton";
    private boolean mExtConnectedNow = false;
    private String mCastState = "unplugged";
    private String mLiveNavState = "";
    private String mLastDiagRaw = "";

    // Views
    private LinearLayout mDeployBanner;
    private TextView mDeployBannerText;
    private TextView mDeployBannerBtn;
    private TextView mHeroFpsView;
    private TextView mHeroSubView;
    private TextView mHeroTopoBadge;
    private TextView mBadgeModule;
    private TextView mBadgeRoot;
    private TextView mBtnCastEnable;
    private TextView mBtnCastDisable;
    private TextView mModeMirrorCard;
    private TextView mModeBlackCard;
    private LinearLayout mTimeoutSection;
    private TextView mHzDescView;
    private LinearLayout mHzChipContainer;
    private final List<Integer> mDynamicHzValues = new ArrayList<>();
    private final List<TextView> mDynamicHzChips = new ArrayList<>();
    private String mLastHzSignature = "";
    private final String[] mRatioValues = {"16:9", "16:10", "21:9", "native"};
    private final String[] mRatioLabels = {"16:9\n主流宽屏", "16:10\n便携/办公屏", "21:9\n带鱼屏", "原生比例\n不修改比例"};
    private TextView[] mRatioChips;
    private final String[] mNavValues = {"keep", "threebutton", "gestural"};
    private final String[] mNavLabels = {"保持当前", "虚拟三键", "全面屏手势"};
    private TextView[] mNavChips;
    private TextView mBtnNavThree;
    private TextView mBtnNavGest;
    private final int[] mTimeoutValues = {5, 8, 15, 30};
    private final String[] mTimeoutLabels = {"5秒", "8秒", "15秒", "30秒"};
    private TextView[] mTimeoutChips;
    private Switch mSwitchEnabled;
    private Switch mSwitchDpColorLock;
    private Switch mSwitchNavExitToggle;
    private TextView mNavExitDesc;
    private Switch mSwitchDryRun;
    private TextView mDiagText;

    @SuppressWarnings("deprecation")
    private SharedPreferences openPrefs() {
        try {
            SharedPreferences p = getSharedPreferences(HookConfig.PREF_NAME, Context.MODE_WORLD_READABLE);
            mWorldReadableOk = true;
            return p;
        } catch (SecurityException e) {
            mWorldReadableOk = false;
            return getSharedPreferences(HookConfig.PREF_NAME, Context.MODE_PRIVATE);
        }
    }

    private void initPalette() {
        int night = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        mIsDark = (night == Configuration.UI_MODE_NIGHT_YES);
        if (mIsDark) {
            cBg = Color.parseColor("#0B1120");
            cCard = Color.parseColor("#141E33");
            cCardBorder = Color.parseColor("#24324D");
            cSurfaceAlt = Color.parseColor("#1B2842");
            cTextPrimary = Color.parseColor("#F8FAFC");
            cTextSecondary = Color.parseColor("#94A3B8");
            cAccent = Color.parseColor("#38BDF8");
            cAccentSoft = Color.parseColor("#1E3A5F");
            cGreen = Color.parseColor("#34D399");
            cGreenSoft = Color.parseColor("#113A2F");
            cAmber = Color.parseColor("#FBBF24");
            cAmberSoft = Color.parseColor("#3B2D12");
        } else {
            cBg = Color.parseColor("#F1F5F9");
            cCard = Color.parseColor("#FFFFFF");
            cCardBorder = Color.parseColor("#E2E8F0");
            cSurfaceAlt = Color.parseColor("#F8FAFC");
            cTextPrimary = Color.parseColor("#0F172A");
            cTextSecondary = Color.parseColor("#64748B");
            cAccent = Color.parseColor("#0284C7");
            cAccentSoft = Color.parseColor("#E0F2FE");
            cGreen = Color.parseColor("#059669");
            cGreenSoft = Color.parseColor("#D1FAE5");
            cAmber = Color.parseColor("#D97706");
            cAmberSoft = Color.parseColor("#FEF3C7");
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        initPalette();
        try {
            Shizuku.addRequestPermissionResultListener(mShizukuPermListener);
        } catch (Throwable ignored) {
        }
        mDisplayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        mPrefs = openPrefs();
        String saved = mPrefs.getString("mode", HookConfig.MODE_MIRROR);
        // UI intentionally focuses on mirror / blackscreen; MODE_EXTENDED remains a CLI-only experimental capability.
        mSelectedMode = HookConfig.MODE_BLACKSCREEN.equals(saved) ? HookConfig.MODE_BLACKSCREEN : HookConfig.MODE_MIRROR;
        mSelectedHz = mPrefs.getInt("refresh_rate", 999);
        mBlackTimeoutSec = mPrefs.getInt("black_timeout", 8);
        mSelectedRatio = mPrefs.getString("aspect_ratio", "16:9");
        String defaultNav = mPrefs.getBoolean("auto_nav_fix", true) ? "threebutton" : "keep";
        mSelectedNavMode = mPrefs.getString("nav_mode", defaultNav);

        Window win = getWindow();
        win.setStatusBarColor(cBg);
        win.setNavigationBarColor(cBg);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(cBg);
        scroll.setFillViewport(true);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int hPad = dp(24);
        page.setPadding(hPad, dp(32), hPad, dp(28));
        scroll.addView(page, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));

        // Top Bar
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("ColorCast");
        title.setTextSize(26);
        title.setTextColor(cTextPrimary);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        TextView subtitle = new TextView(this);
        subtitle.setText("v" + APP_VERSION + " · ColorOS 16 / Android 16 有线外接屏控制台");
        subtitle.setTextSize(12);
        subtitle.setTextColor(cTextSecondary);
        titleCol.addView(title);
        titleCol.addView(subtitle);
        header.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnRefreshTop = new TextView(this);
        btnRefreshTop.setText("刷新状态");
        btnRefreshTop.setTextSize(13);
        btnRefreshTop.setTextColor(cAccent);
        btnRefreshTop.setTypeface(Typeface.DEFAULT_BOLD);
        btnRefreshTop.setPadding(dp(16), dp(9), dp(16), dp(9));
        btnRefreshTop.setBackground(roundedBox(cAccentSoft, cAccent, dp(20)));
        btnRefreshTop.setOnClickListener(v -> {
            haptic(v);
            refreshDisplayStatus();
        });
        header.addView(btnRefreshTop);
        page.addView(header);
        addSpacer(page, 14);

        // One-click daemon deployment banner (hidden when daemon is up to date)
        mDeployBanner = buildDeployBanner();
        mDeployBanner.setVisibility(View.GONE);
        page.addView(mDeployBanner);

        LinearLayout heroCard = buildHeroCard();
        LinearLayout navCard = buildNavCard();
        LinearLayout hzCard = buildHzCard();
        LinearLayout ratioCard = buildRatioCard();
        LinearLayout modeCard = buildModeCard();
        LinearLayout advCard = buildAdvancedCollapsibleCard();
        LinearLayout diagCard = buildDiagCollapsibleCard();

        int screenWidthDp = getResources().getConfiguration().screenWidthDp;
        if (screenWidthDp >= 600) {
            LinearLayout columns = new LinearLayout(this);
            columns.setOrientation(LinearLayout.HORIZONTAL);
            columns.setBaselineAligned(false);

            LinearLayout leftCol = new LinearLayout(this);
            leftCol.setOrientation(LinearLayout.VERTICAL);
            leftCol.addView(heroCard);
            addSpacer(leftCol, 14);
            leftCol.addView(navCard);
            addSpacer(leftCol, 14);
            leftCol.addView(advCard);

            LinearLayout rightCol = new LinearLayout(this);
            rightCol.setOrientation(LinearLayout.VERTICAL);
            rightCol.addView(hzCard);
            addSpacer(rightCol, 14);
            rightCol.addView(ratioCard);
            addSpacer(rightCol, 14);
            rightCol.addView(modeCard);
            addSpacer(rightCol, 14);
            rightCol.addView(diagCard);

            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 4.5f);
            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 5.5f);
            rightLp.leftMargin = dp(16);
            columns.addView(leftCol, leftLp);
            columns.addView(rightCol, rightLp);
            page.addView(columns);
        } else {
            page.addView(heroCard);
            addSpacer(page, 12);
            page.addView(hzCard);
            addSpacer(page, 12);
            page.addView(ratioCard);
            addSpacer(page, 12);
            page.addView(modeCard);
            addSpacer(page, 12);
            page.addView(navCard);
            addSpacer(page, 12);
            page.addView(advCard);
            addSpacer(page, 12);
            page.addView(diagCard);
        }

        setContentView(scroll);
        refreshDisplayStatus();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (mDisplayManager != null) {
            mDisplayManager.registerDisplayListener(mDisplayListener, mMainHandler);
        }
        refreshDisplayStatus();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (mDisplayManager != null) {
            mDisplayManager.unregisterDisplayListener(mDisplayListener);
        }
        mMainHandler.removeCallbacks(mDebouncedRefresh);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            Shizuku.removeRequestPermissionResultListener(mShizukuPermListener);
        } catch (Throwable ignored) {
        }
        mRootExec.shutdownNow();
    }

    private void scheduleRefresh(long delayMs) {
        mMainHandler.removeCallbacks(mDebouncedRefresh);
        mMainHandler.postDelayed(mDebouncedRefresh, delayMs);
    }

    private LinearLayout buildDeployBanner() {
        LinearLayout banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setPadding(dp(16), dp(12), dp(16), dp(12));
        banner.setBackground(roundedBox(cAmberSoft, cAmber, dp(14)));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.bottomMargin = dp(14);
        banner.setLayoutParams(blp);

        mDeployBannerText = new TextView(this);
        mDeployBannerText.setText("检测到后台守护脚本未部署或有新版本（v" + APP_VERSION + "）");
        mDeployBannerText.setTextSize(13);
        mDeployBannerText.setTextColor(cAmber);
        mDeployBannerText.setTypeface(Typeface.DEFAULT_BOLD);
        banner.addView(mDeployBannerText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        mDeployBannerBtn = new TextView(this);
        mDeployBannerBtn.setText("一键部署");
        mDeployBannerBtn.setTextSize(12);
        mDeployBannerBtn.setTextColor(Color.WHITE);
        mDeployBannerBtn.setTypeface(Typeface.DEFAULT_BOLD);
        mDeployBannerBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        mDeployBannerBtn.setBackground(roundedBox(cAmber, 0, dp(16)));
        mDeployBannerBtn.setOnClickListener(v -> {
            haptic(v);
            deployBundledDaemon();
        });
        banner.addView(mDeployBannerBtn);
        return banner;
    }

    private LinearLayout buildHeroCard() {
        LinearLayout heroCard = makeCard();
        TextView heroLabel = new TextView(this);
        heroLabel.setText("外接屏实时硬件输出（高通 Composer3）");
        heroLabel.setTextSize(12);
        heroLabel.setTextColor(cTextSecondary);
        heroCard.addView(heroLabel);

        mHeroFpsView = new TextView(this);
        mHeroFpsView.setText("正在读取硬件状态...");
        mHeroFpsView.setTextSize(28);
        mHeroFpsView.setTypeface(Typeface.DEFAULT_BOLD);
        mHeroFpsView.setTextColor(cTextPrimary);
        mHeroFpsView.setPadding(0, dp(6), 0, dp(4));
        heroCard.addView(mHeroFpsView);

        mHeroSubView = new TextView(this);
        mHeroSubView.setText("自动区分硬件真实输出与系统逻辑缓存");
        mHeroSubView.setTextSize(12);
        mHeroSubView.setTextColor(cTextSecondary);
        heroCard.addView(mHeroSubView);

        addSpacer(heroCard, 10);
        mHeroTopoBadge = makeBadge("平板内屏 ⇄ 外接显示器（检测中）", cTextSecondary, cSurfaceAlt);
        heroCard.addView(mHeroTopoBadge);

        addSpacer(heroCard, 10);
        LinearLayout badges = new LinearLayout(this);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        mBadgeModule = makeBadge(
                mWorldReadableOk ? "● Xposed 已激活" : "● 模块未激活",
                mWorldReadableOk ? cGreen : cAmber,
                mWorldReadableOk ? cGreenSoft : cAmberSoft);
        mBadgeRoot = makeBadge("● 检测权限...", cTextSecondary, cSurfaceAlt);
        mBadgeRoot.setOnClickListener(v -> {
            if (mBackend == PrivilegedShell.Backend.NONE) {
                haptic(v);
                if (PrivilegedShell.isShizukuBinderAlive()) {
                    PrivilegedShell.requestShizukuPermission(REQ_SHIZUKU);
                } else {
                    Toast.makeText(this, "请授予 Root 权限，或先启动 Shizuku 后点击此标签授权", Toast.LENGTH_LONG).show();
                }
            }
        });
        badges.addView(mBadgeModule);
        badges.addView(new View(this), new LinearLayout.LayoutParams(dp(8), 1));
        badges.addView(mBadgeRoot);
        heroCard.addView(badges);

        addSpacer(heroCard, 14);
        TextView castLabel = new TextView(this);
        castLabel.setText("有线投屏开关（保留系统插线弹窗，插线后随时可在此开关）");
        castLabel.setTextSize(12);
        castLabel.setTextColor(cTextSecondary);
        castLabel.setPadding(0, 0, 0, dp(8));
        heroCard.addView(castLabel);

        LinearLayout castBtns = new LinearLayout(this);
        castBtns.setOrientation(LinearLayout.HORIZONTAL);
        mBtnCastEnable = makeActionPill("开启投屏", Color.WHITE, cAccent);
        mBtnCastEnable.setPadding(dp(12), dp(11), dp(12), dp(11));
        mBtnCastEnable.setOnClickListener(v -> {
            haptic(v);
            runCastToggle(true);
        });
        mBtnCastDisable = makeActionPill("关闭投屏", cTextPrimary, cSurfaceAlt);
        mBtnCastDisable.setPadding(dp(12), dp(11), dp(12), dp(11));
        mBtnCastDisable.setOnClickListener(v -> {
            haptic(v);
            runCastToggle(false);
        });
        LinearLayout.LayoutParams cLp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams cLp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cLp2.leftMargin = dp(10);
        castBtns.addView(mBtnCastEnable, cLp1);
        castBtns.addView(mBtnCastDisable, cLp2);
        heroCard.addView(castBtns);
        updateCastButtonStyles();
        return heroCard;
    }

    private LinearLayout buildNavCard() {
        LinearLayout card = makeCard();
        TextView t = new TextView(this);
        t.setText("导航方式与退出策略");
        t.setTextSize(15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(cTextPrimary);
        card.addView(t);

        TextView hint = new TextView(this);
        hint.setText("选择开始投屏时自动使用的导航方式");
        hint.setTextSize(12);
        hint.setTextColor(cTextSecondary);
        hint.setPadding(0, dp(3), 0, dp(10));
        card.addView(hint);

        LinearLayout navModeRow = new LinearLayout(this);
        navModeRow.setOrientation(LinearLayout.HORIZONTAL);
        mNavChips = new TextView[mNavValues.length];
        for (int i = 0; i < mNavValues.length; i++) {
            final String navVal = mNavValues[i];
            TextView chip = new TextView(this);
            chip.setText(mNavLabels[i]);
            chip.setTextSize(13);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(6), dp(10), dp(6), dp(10));
            chip.setOnClickListener(v -> {
                haptic(v);
                mSelectedNavMode = navVal;
                updateNavChipStyles();
                updateNavExitDesc();
                saveConfig(false, false, false, true);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(8);
            navModeRow.addView(chip, lp);
            mNavChips[i] = chip;
        }
        card.addView(navModeRow);
        updateNavChipStyles();
        addSpacer(card, 10);

        mSwitchNavExitToggle = new Switch(this);
        mSwitchNavExitToggle.setText("退出投屏后自动切换为另一种导航模式");
        mSwitchNavExitToggle.setTextColor(cTextPrimary);
        mSwitchNavExitToggle.setTextSize(13);
        mSwitchNavExitToggle.setChecked(mPrefs.getBoolean("nav_switch_on_exit", true));
        mSwitchNavExitToggle.setPadding(0, dp(4), 0, dp(4));
        mSwitchNavExitToggle.setOnCheckedChangeListener((b, c) -> {
            updateNavExitDesc();
            saveConfig(false, false, false, false);
        });
        card.addView(mSwitchNavExitToggle);

        mNavExitDesc = new TextView(this);
        mNavExitDesc.setTextSize(11);
        mNavExitDesc.setTextColor(cTextSecondary);
        mNavExitDesc.setPadding(0, 0, 0, dp(10));
        updateNavExitDesc();
        card.addView(mNavExitDesc);

        LinearLayout navBtns = new LinearLayout(this);
        navBtns.setOrientation(LinearLayout.HORIZONTAL);
        mBtnNavThree = makeActionPill("立即切虚拟三键", cTextPrimary, cSurfaceAlt);
        mBtnNavThree.setOnClickListener(v -> {
            haptic(v);
            runScriptAction("--nav-threebutton", true);
        });
        mBtnNavGest = makeActionPill("立即切全面屏手势", cTextPrimary, cSurfaceAlt);
        mBtnNavGest.setOnClickListener(v -> {
            haptic(v);
            runScriptAction("--nav-gestural", true);
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp2.leftMargin = dp(8);
        navBtns.addView(mBtnNavThree, lp1);
        navBtns.addView(mBtnNavGest, lp2);
        card.addView(navBtns);
        updateLiveNavButtons();
        return card;
    }

    private LinearLayout buildRatioCard() {
        LinearLayout card = makeCard();
        TextView title = new TextView(this);
        title.setText("投屏画面比例（退出投屏自动还原原生比例）");
        title.setTextSize(15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(cTextPrimary);
        card.addView(title);

        TextView desc = new TextView(this);
        desc.setText("按设备物理分辨率动态换算；仅在确认「投屏」后生效");
        desc.setTextSize(12);
        desc.setTextColor(cTextSecondary);
        desc.setPadding(0, dp(3), 0, dp(12));
        card.addView(desc);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        mRatioChips = new TextView[mRatioValues.length];
        for (int i = 0; i < mRatioValues.length; i++) {
            final String ratioVal = mRatioValues[i];
            TextView chip = new TextView(this);
            chip.setText(mRatioLabels[i]);
            chip.setTextSize(12);
            chip.setLineSpacing(dp(3), 1f);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(4), dp(11), dp(4), dp(11));
            chip.setOnClickListener(v -> {
                haptic(v);
                mSelectedRatio = ratioVal;
                updateRatioChipStyles();
                saveConfig(false, false, true, false);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(8);
            row.addView(chip, lp);
            mRatioChips[i] = chip;
        }
        card.addView(row);
        updateRatioChipStyles();
        return card;
    }

    private LinearLayout buildHzCard() {
        LinearLayout hzCard = makeCard();
        TextView hzTitle = new TextView(this);
        hzTitle.setText("外接屏刷新率（自动读取当前显示器支持档位）");
        hzTitle.setTextSize(15);
        hzTitle.setTypeface(Typeface.DEFAULT_BOLD);
        hzTitle.setTextColor(cTextPrimary);
        hzCard.addView(hzTitle);

        mHzDescView = new TextView(this);
        mHzDescView.setText("接入显示器并开启投屏后，将自动读取当前显示器支持的所有刷新率档位");
        mHzDescView.setTextSize(12);
        mHzDescView.setTextColor(cTextSecondary);
        mHzDescView.setPadding(0, dp(3), 0, dp(12));
        hzCard.addView(mHzDescView);

        mHzChipContainer = new LinearLayout(this);
        mHzChipContainer.setOrientation(LinearLayout.VERTICAL);
        hzCard.addView(mHzChipContainer);
        rebuildHzChips(new int[0], "");
        return hzCard;
    }

    private void rebuildHzChips(int[] availableHz, String maxRes) {
        StringBuilder sig = new StringBuilder();
        sig.append(maxRes).append('|');
        for (int h : availableHz) sig.append(h).append(',');
        String newSig = sig.toString();
        if (newSig.equals(mLastHzSignature) && !mDynamicHzChips.isEmpty()) {
            updateHzChipStyles();
            return;
        }
        mLastHzSignature = newSig;

        if (availableHz.length > 0) {
            mHzDescView.setText("当前外接屏" + (maxRes.isEmpty() ? "" : "（" + maxRes + "）")
                    + "实测支持以下档位，点击 0.2s 硬件秒切（无需重插）");
        } else {
            mHzDescView.setText("接入显示器并开启投屏后，将自动读取当前显示器支持的所有刷新率档位");
        }

        mHzChipContainer.removeAllViews();
        mDynamicHzValues.clear();
        mDynamicHzChips.clear();

        List<Integer> vals = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        vals.add(0);
        labels.add("自动");
        for (int h : availableHz) {
            vals.add(h);
            labels.add(h + "Hz");
        }
        vals.add(999);
        labels.add("最高");

        int total = vals.size();
        int perRow = (total <= 5) ? total : 4;
        for (int start = 0; start < total; start += perRow) {
            int end = Math.min(start + perRow, total);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (start > 0) rlp.topMargin = dp(8);
            mHzChipContainer.addView(row, rlp);

            for (int i = start; i < end; i++) {
                final int hzVal = vals.get(i);
                TextView chip = new TextView(this);
                chip.setText(labels.get(i));
                chip.setTextSize(14);
                chip.setTypeface(Typeface.DEFAULT_BOLD);
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(dp(6), dp(12), dp(6), dp(12));
                chip.setOnClickListener(v -> {
                    haptic(v);
                    mSelectedHz = hzVal;
                    updateHzChipStyles();
                    saveConfig(true, false, false, false);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (i > start) lp.leftMargin = dp(8);
                row.addView(chip, lp);
                mDynamicHzValues.add(hzVal);
                mDynamicHzChips.add(chip);
            }
        }
        updateHzChipStyles();
    }

    private LinearLayout buildModeCard() {
        LinearLayout modeCard = makeCard();
        TextView modeTitle = new TextView(this);
        modeTitle.setText("平板内屏投屏模式（实时生效，无需重插）");
        modeTitle.setTextSize(15);
        modeTitle.setTypeface(Typeface.DEFAULT_BOLD);
        modeTitle.setTextColor(cTextPrimary);
        modeCard.addView(modeTitle);

        TextView modeDesc = new TextView(this);
        modeDesc.setText("黑屏投屏仅关闭内屏背光，轻触屏幕瞬间点亮并自动拦截唤醒误触");
        modeDesc.setTextSize(12);
        modeDesc.setTextColor(cTextSecondary);
        modeDesc.setPadding(0, dp(3), 0, dp(12));
        modeCard.addView(modeDesc);

        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);

        mModeMirrorCard = new TextView(this);
        mModeMirrorCard.setText("亮屏镜像模式\n双屏同步常亮");
        mModeMirrorCard.setTextSize(13);
        mModeMirrorCard.setLineSpacing(dp(4), 1f);
        mModeMirrorCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        mModeMirrorCard.setOnClickListener(v -> {
            haptic(v);
            mSelectedMode = HookConfig.MODE_MIRROR;
            updateModeCardStyles();
            saveConfig(false, true, false, false);
        });

        mModeBlackCard = new TextView(this);
        mModeBlackCard.setText("黑屏投屏（防误触唤醒）\n熄灭内屏省电 · 摸屏即亮");
        mModeBlackCard.setTextSize(13);
        mModeBlackCard.setLineSpacing(dp(4), 1f);
        mModeBlackCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        mModeBlackCard.setOnClickListener(v -> {
            haptic(v);
            if (mBackend == PrivilegedShell.Backend.SHIZUKU) {
                Toast.makeText(this, "物理熄屏与防误触唤醒需要 Root 权限（Shizuku 模式下不可写入背光节点）", Toast.LENGTH_LONG).show();
                return;
            }
            mSelectedMode = HookConfig.MODE_BLACKSCREEN;
            updateModeCardStyles();
            saveConfig(false, true, false, false);
        });

        LinearLayout.LayoutParams mLp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams mLp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        mLp2.leftMargin = dp(10);
        modeRow.addView(mModeMirrorCard, mLp1);
        modeRow.addView(mModeBlackCard, mLp2);
        modeCard.addView(modeRow);

        // Conditional auto-blank timeout section (visible only in blackscreen mode)
        mTimeoutSection = new LinearLayout(this);
        mTimeoutSection.setOrientation(LinearLayout.VERTICAL);
        addSpacer(mTimeoutSection, 12);
        TextView toLabel = new TextView(this);
        toLabel.setText("点亮后无触控自动重新熄屏时间");
        toLabel.setTextSize(12);
        toLabel.setTextColor(cTextSecondary);
        toLabel.setPadding(0, 0, 0, dp(8));
        mTimeoutSection.addView(toLabel);

        LinearLayout toRow = new LinearLayout(this);
        toRow.setOrientation(LinearLayout.HORIZONTAL);
        mTimeoutChips = new TextView[mTimeoutValues.length];
        for (int i = 0; i < mTimeoutValues.length; i++) {
            final int sec = mTimeoutValues[i];
            TextView chip = new TextView(this);
            chip.setText(mTimeoutLabels[i]);
            chip.setTextSize(12);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(6), dp(9), dp(6), dp(9));
            chip.setOnClickListener(v -> {
                haptic(v);
                mBlackTimeoutSec = sec;
                updateTimeoutChipStyles();
                saveConfig(false, HookConfig.MODE_BLACKSCREEN.equals(mSelectedMode), false, false);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(8);
            toRow.addView(chip, lp);
            mTimeoutChips[i] = chip;
        }
        mTimeoutSection.addView(toRow);
        modeCard.addView(mTimeoutSection);

        updateModeCardStyles();
        updateTimeoutChipStyles();
        return modeCard;
    }

    private LinearLayout buildAdvancedCollapsibleCard() {
        LinearLayout card = makeCard();
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("高级与安全熔断设置");
        title.setTextSize(14);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(cTextPrimary);
        header.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView arrow = new TextView(this);
        arrow.setText("展开 ▾");
        arrow.setTextSize(12);
        arrow.setTextColor(cAccent);
        header.addView(arrow);
        card.addView(header);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(View.GONE);
        addSpacer(body, 10);

        mSwitchDpColorLock = new Switch(this);
        mSwitchDpColorLock.setText("DP 防色域切换闪黑（投屏时锁定 Native 色域，需 Root）");
        mSwitchDpColorLock.setTextColor(cTextPrimary);
        mSwitchDpColorLock.setTextSize(13);
        mSwitchDpColorLock.setChecked(mPrefs.getBoolean("dp_color_lock", true));
        mSwitchDpColorLock.setPadding(0, dp(4), 0, dp(6));
        mSwitchDpColorLock.setOnCheckedChangeListener((b, c) -> {
            mPrefs.edit().putBoolean("dp_color_lock", c).apply();
            if (mBackend == PrivilegedShell.Backend.ROOT && mExtConnectedNow) {
                runScriptAction(c ? "--color-lock-on" : "--color-lock-off", false);
            }
        });
        body.addView(mSwitchDpColorLock);

        mSwitchEnabled = new Switch(this);
        mSwitchEnabled.setText("启用模块（关闭即熔断放行系统原逻辑）");
        mSwitchEnabled.setTextColor(cTextPrimary);
        mSwitchEnabled.setTextSize(13);
        mSwitchEnabled.setChecked(mPrefs.getBoolean("enabled", true));
        mSwitchEnabled.setPadding(0, dp(4), 0, dp(6));
        mSwitchEnabled.setOnCheckedChangeListener((b, c) -> saveConfig(false, true, false, false));
        body.addView(mSwitchEnabled);

        mSwitchDryRun = new Switch(this);
        mSwitchDryRun.setText("Dry-Run 仅打日志模式（排查 Hook 用）");
        mSwitchDryRun.setTextColor(cTextSecondary);
        mSwitchDryRun.setTextSize(12);
        mSwitchDryRun.setChecked(mPrefs.getBoolean("dry_run", false));
        mSwitchDryRun.setPadding(0, dp(4), 0, dp(10));
        mSwitchDryRun.setOnCheckedChangeListener((b, c) -> saveConfig(false, false, false, false));
        body.addView(mSwitchDryRun);

        TextView btnRedeploy = makeActionPill("重新部署/修复后台守护（v" + APP_VERSION + "）", cAccent, cAccentSoft);
        btnRedeploy.setOnClickListener(v -> {
            haptic(v);
            deployBundledDaemon();
        });
        body.addView(btnRedeploy);

        card.addView(body);
        header.setOnClickListener(v -> {
            haptic(v);
            boolean show = body.getVisibility() != View.VISIBLE;
            body.setVisibility(show ? View.VISIBLE : View.GONE);
            arrow.setText(show ? "收起 ▴" : "展开 ▾");
        });
        return card;
    }

    private LinearLayout buildDiagCollapsibleCard() {
        LinearLayout card = makeCard();
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("实时硬件与逻辑诊断");
        title.setTextSize(14);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(cTextPrimary);
        header.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView arrow = new TextView(this);
        arrow.setText("展开 ▾");
        arrow.setTextSize(12);
        arrow.setTextColor(cAccent);
        header.addView(arrow);
        card.addView(header);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(View.GONE);
        addSpacer(body, 10);

        mDiagText = new TextView(this);
        mDiagText.setTextSize(11);
        mDiagText.setTextColor(cTextSecondary);
        mDiagText.setBackground(roundedBox(cSurfaceAlt, cCardBorder, dp(10)));
        mDiagText.setPadding(dp(12), dp(10), dp(12), dp(10));
        mDiagText.setTypeface(Typeface.MONOSPACE);
        body.addView(mDiagText);
        addSpacer(body, 8);

        TextView btnCopy = makeActionPill("一键复制诊断信息（便于反馈问题）", cTextPrimary, cSurfaceAlt);
        btnCopy.setOnClickListener(v -> {
            haptic(v);
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("ColorCast Diagnostics", mLastDiagRaw));
                Toast.makeText(this, "已复制诊断信息到剪贴板", Toast.LENGTH_SHORT).show();
            }
        });
        body.addView(btnCopy);

        card.addView(body);
        header.setOnClickListener(v -> {
            haptic(v);
            boolean show = body.getVisibility() != View.VISIBLE;
            body.setVisibility(show ? View.VISIBLE : View.GONE);
            arrow.setText(show ? "收起 ▴" : "展开 ▾");
        });
        return card;
    }

    private void deployBundledDaemon() {
        Toast.makeText(this, "正在部署 ColorCast v" + APP_VERSION + " 后台守护...", Toast.LENGTH_SHORT).show();
        mRootExec.execute(() -> {
            try {
                File tmpSh = copyAssetToCache("ext_display_16x9.sh");
                File tmpBin = copyAssetToCache("touch_wake_grab");
                String cmd = "mkdir -p " + DAEMON_DIR
                        + " && pkill -f touch_wake_grab 2>/dev/null; rm -f " + GRAB_BIN
                        + " && cp '" + tmpSh.getAbsolutePath() + "' " + DAEMON_SCRIPT + ".tmp"
                        + " && mv -f " + DAEMON_SCRIPT + ".tmp " + DAEMON_SCRIPT
                        + " && cp '" + tmpBin.getAbsolutePath() + "' " + GRAB_BIN + ".tmp"
                        + " && mv -f " + GRAB_BIN + ".tmp " + GRAB_BIN
                        + " && chmod 755 " + DAEMON_SCRIPT + " " + GRAB_BIN
                        + " && sh -n " + DAEMON_SCRIPT
                        + " && if [ -f /dev/.ext_display_16x9.pid ]; then kill -9 $(cat /dev/.ext_display_16x9.pid 2>/dev/null) 2>/dev/null; rm -f /dev/.ext_display_16x9.pid; fi"
                        + " && " + DAEMON_SCRIPT
                        + " && echo DEPLOY_OK";
                String out = runSu(cmd);
                boolean ok = out.contains("DEPLOY_OK");
                runOnUiThread(() -> {
                    Toast.makeText(this,
                            ok ? "后台守护 v" + APP_VERSION + " 部署成功！" : "部署失败，请检查 Root 权限",
                            Toast.LENGTH_SHORT).show();
                    refreshDisplayStatus();
                });
            } catch (Throwable t) {
                runOnUiThread(() -> Toast.makeText(this, "部署异常: " + t.getMessage(), Toast.LENGTH_SHORT).show());
            }
        });
    }

    private File copyAssetToCache(String name) throws Exception {
        File out = new File(getCacheDir(), name);
        try (InputStream in = getAssets().open(name);
             FileOutputStream fos = new FileOutputStream(out)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                fos.write(buf, 0, n);
            }
        }
        return out;
    }

    private void runCastToggle(boolean enable) {
        mRootExec.execute(() -> {
            String out = PrivilegedShell.execScript(this, enable ? "--cast-enable" : "--cast-disable");
            runOnUiThread(() -> Toast.makeText(this,
                    out.isEmpty() ? "请先授予 Root 或 Shizuku 权限" : out,
                    Toast.LENGTH_SHORT).show());
            try {
                Thread.sleep(enable ? 1800 : 1000);
            } catch (InterruptedException ignored) {
            }
            runOnUiThread(this::refreshDisplayStatus);
        });
    }

    private void runScriptAction(String args, boolean refreshAfter) {
        mRootExec.execute(() -> {
            String out = PrivilegedShell.execScript(this, args);
            runOnUiThread(() -> {
                Toast.makeText(this,
                        out.isEmpty() ? "请先授予 Root 或 Shizuku 权限" : out,
                        Toast.LENGTH_SHORT).show();
                if (refreshAfter) {
                    scheduleRefresh(400);
                }
            });
        });
    }

    private void updateCastButtonStyles() {
        if (mBtnCastEnable == null || mBtnCastDisable == null) return;
        if ("active".equals(mCastState)) {
            mBtnCastEnable.setText("● 正在投屏");
            mBtnCastEnable.setTextColor(cGreen);
            mBtnCastEnable.setBackground(roundedBox(cGreenSoft, cGreen, dp(12)));
            mBtnCastDisable.setText("关闭投屏");
            mBtnCastDisable.setTextColor(cTextPrimary);
            mBtnCastDisable.setBackground(roundedBox(cSurfaceAlt, cCardBorder, dp(12)));
        } else if ("standby".equals(mCastState)) {
            mBtnCastEnable.setText("开启投屏");
            mBtnCastEnable.setTextColor(Color.WHITE);
            mBtnCastEnable.setBackground(roundedBox(cAccent, cAccent, dp(12)));
            mBtnCastDisable.setText("● 已关闭（待机）");
            mBtnCastDisable.setTextColor(cTextSecondary);
            mBtnCastDisable.setBackground(roundedBox(cSurfaceAlt, cCardBorder, dp(12)));
        } else {
            mBtnCastEnable.setText("开启投屏（未插线）");
            mBtnCastEnable.setTextColor(cTextSecondary);
            mBtnCastEnable.setBackground(roundedBox(cSurfaceAlt, cCardBorder, dp(12)));
            mBtnCastDisable.setText("关闭投屏");
            mBtnCastDisable.setTextColor(cTextSecondary);
            mBtnCastDisable.setBackground(roundedBox(cSurfaceAlt, cCardBorder, dp(12)));
        }
    }

    private void updateHzChipStyles() {
        for (int i = 0; i < mDynamicHzValues.size(); i++) {
            boolean active = (mDynamicHzValues.get(i) == mSelectedHz);
            TextView chip = mDynamicHzChips.get(i);
            chip.setTextColor(active ? Color.WHITE : cTextPrimary);
            chip.setBackground(roundedBox(active ? cAccent : cSurfaceAlt, active ? cAccent : cCardBorder, dp(11)));
        }
    }

    private void updateRatioChipStyles() {
        for (int i = 0; i < mRatioValues.length; i++) {
            boolean active = mRatioValues[i].equals(mSelectedRatio);
            mRatioChips[i].setTextColor(active ? Color.WHITE : cTextPrimary);
            mRatioChips[i].setBackground(roundedBox(active ? cAccent : cSurfaceAlt, active ? cAccent : cCardBorder, dp(11)));
        }
    }

    private void updateNavChipStyles() {
        for (int i = 0; i < mNavValues.length; i++) {
            boolean active = mNavValues[i].equals(mSelectedNavMode);
            mNavChips[i].setTextColor(active ? Color.WHITE : cTextPrimary);
            mNavChips[i].setBackground(roundedBox(active ? cAccent : cSurfaceAlt, active ? cAccent : cCardBorder, dp(11)));
        }
    }

    private void updateLiveNavButtons() {
        if (mBtnNavThree == null || mBtnNavGest == null) return;
        boolean isThree = "threebutton".equals(mLiveNavState);
        boolean isGest = "gestural".equals(mLiveNavState);

        mBtnNavThree.setText(isThree ? "● 当前：虚拟三键" : "立即切虚拟三键");
        mBtnNavThree.setTextColor(isThree ? cAccent : cTextPrimary);
        mBtnNavThree.setBackground(roundedBox(isThree ? cAccentSoft : cSurfaceAlt, isThree ? cAccent : cCardBorder, dp(11)));

        mBtnNavGest.setText(isGest ? "● 当前：全面屏手势" : "立即切全面屏手势");
        mBtnNavGest.setTextColor(isGest ? cAccent : cTextPrimary);
        mBtnNavGest.setBackground(roundedBox(isGest ? cAccentSoft : cSurfaceAlt, isGest ? cAccent : cCardBorder, dp(11)));
    }

    private void updateNavExitDesc() {
        if (mNavExitDesc == null || mSwitchNavExitToggle == null) return;
        boolean switchOnExit = mSwitchNavExitToggle.isChecked();
        if ("keep".equals(mSelectedNavMode)) {
            mNavExitDesc.setText("当前为「保持当前」：投屏与退出投屏均不改动系统导航方式");
        } else if (switchOnExit) {
            String exitTarget = "threebutton".equals(mSelectedNavMode) ? "全面屏手势" : "虚拟三键";
            mNavExitDesc.setText("已开启：退出投屏后自动切换为「" + exitTarget + "」");
        } else {
            String stayTarget = "threebutton".equals(mSelectedNavMode) ? "虚拟三键" : "全面屏手势";
            mNavExitDesc.setText("已关闭：退出投屏后继续保留「" + stayTarget + "」，不自动改回");
        }
    }

    private void updateTimeoutChipStyles() {
        for (int i = 0; i < mTimeoutValues.length; i++) {
            boolean active = (mTimeoutValues[i] == mBlackTimeoutSec);
            mTimeoutChips[i].setTextColor(active ? cAccent : cTextSecondary);
            mTimeoutChips[i].setBackground(roundedBox(active ? cAccentSoft : cSurfaceAlt, active ? cAccent : cCardBorder, dp(10)));
        }
    }

    private void updateModeCardStyles() {
        boolean isBlack = HookConfig.MODE_BLACKSCREEN.equals(mSelectedMode);
        mModeMirrorCard.setTextColor(!isBlack ? cAccent : cTextPrimary);
        mModeMirrorCard.setTypeface(!isBlack ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        mModeMirrorCard.setBackground(roundedBox(!isBlack ? cAccentSoft : cSurfaceAlt, !isBlack ? cAccent : cCardBorder, dp(12)));

        mModeBlackCard.setTextColor(isBlack ? cAccent : cTextPrimary);
        mModeBlackCard.setTypeface(isBlack ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        mModeBlackCard.setBackground(roundedBox(isBlack ? cAccentSoft : cSurfaceAlt, isBlack ? cAccent : cCardBorder, dp(12)));

        if (mTimeoutSection != null) {
            mTimeoutSection.setVisibility(isBlack ? View.VISIBLE : View.GONE);
        }
    }

    private void saveConfig(boolean applyHwcNow, boolean applyBlackscreenNow, boolean applyRatioNow, boolean applyNavNow) {
        boolean enabled = mSwitchEnabled.isChecked();
        boolean dryRun = mSwitchDryRun.isChecked();
        boolean navSwitchOnExit = mSwitchNavExitToggle.isChecked();

        mPrefs.edit()
                .putBoolean("enabled", enabled)
                .putBoolean("dry_run", dryRun)
                .putString("aspect_ratio", mSelectedRatio)
                .putString("nav_mode", mSelectedNavMode)
                .putBoolean("nav_switch_on_exit", navSwitchOnExit)
                .putBoolean("auto_nav_fix", !"keep".equals(mSelectedNavMode))
                .putString("mode", mSelectedMode)
                .putInt("refresh_rate", mSelectedHz)
                .putInt("black_timeout", mBlackTimeoutSec)
                .apply();

        final boolean extLive = mExtConnectedNow;
        mRootExec.execute(() -> {
            if (mBackend == PrivilegedShell.Backend.ROOT) {
                PrivilegedShell.execSu("setprop debug.fhaz.ext_hook ''");
            }
            String msg = null;
            if (applyHwcNow && enabled && !dryRun && mSelectedHz > 0) {
                String out = PrivilegedShell.execScript(this, "--apply-hz " + mSelectedHz);
                if (out.startsWith("OK:")) {
                    msg = "硬件已切换至 " + (mSelectedHz >= 900 ? "最高刷新率" : (mSelectedHz + " Hz"));
                } else {
                    msg = out.isEmpty() ? "已保存；请先授权 Root 或 Shizuku" : out;
                }
            }
            if (applyRatioNow) {
                if (extLive) {
                    String out = PrivilegedShell.execScript(this, "--apply-ratio " + mSelectedRatio);
                    msg = out.isEmpty() ? "已保存比例（需 Root/Shizuku 实时生效）" : out;
                } else {
                    msg = "已保存投屏比例：" + ("native".equals(mSelectedRatio) ? "原生比例" : mSelectedRatio) + "（投屏时生效）";
                }
            }
            if (applyNavNow) {
                if (extLive) {
                    if ("threebutton".equals(mSelectedNavMode)) {
                        String out = PrivilegedShell.execScript(this, "--nav-threebutton");
                        if (!out.isEmpty()) msg = out;
                    } else if ("gestural".equals(mSelectedNavMode)) {
                        String out = PrivilegedShell.execScript(this, "--nav-gestural");
                        if (!out.isEmpty()) msg = out;
                    }
                } else {
                    String navName = "keep".equals(mSelectedNavMode) ? "保持当前"
                            : ("threebutton".equals(mSelectedNavMode) ? "虚拟三键" : "全面屏手势");
                    msg = "已保存投屏时导航模式：" + navName + "（投屏时生效；现在切换请点下方按钮）";
                }
            }
            if (applyBlackscreenNow && mBackend == PrivilegedShell.Backend.ROOT) {
                if (enabled && !dryRun && HookConfig.MODE_BLACKSCREEN.equals(mSelectedMode)) {
                    String out = PrivilegedShell.execScript(this, "--blackscreen-start " + mBlackTimeoutSec);
                    msg = out.isEmpty() ? "已保存；请授权 Root 以启用黑屏投屏" : out;
                } else {
                    String out = PrivilegedShell.execScript(this, "--blackscreen-stop");
                    if (!out.isEmpty()) msg = out;
                }
            }
            final String finalMsg = msg != null ? msg
                    : ("已保存：" + (HookConfig.MODE_BLACKSCREEN.equals(mSelectedMode) ? "黑屏投屏" : "亮屏镜像")
                    + " / " + ("native".equals(mSelectedRatio) ? "原生比例" : mSelectedRatio)
                    + " / " + (mSelectedHz == 0 ? "自动" : (mSelectedHz >= 900 ? "最高" : mSelectedHz + "Hz")));
            runOnUiThread(() -> {
                Toast.makeText(this, finalMsg, Toast.LENGTH_SHORT).show();
                refreshDisplayStatus();
            });
        });
    }

    private void refreshDisplayStatus() {
        StringBuilder logicalSb = new StringBuilder();
        boolean hasLogicalExt = false;
        if (mDisplayManager != null) {
            for (Display d : mDisplayManager.getDisplays()) {
                Display.Mode m = d.getMode();
                boolean isExt = d.getDisplayId() != Display.DEFAULT_DISPLAY;
                if (isExt) hasLogicalExt = true;
                logicalSb.append(isExt ? "外接逻辑屏 " : "平板内屏 ")
                        .append("#").append(d.getDisplayId()).append(": ")
                        .append(m.getPhysicalWidth()).append("x").append(m.getPhysicalHeight())
                        .append(" @ ").append(String.format("%.0f", m.getRefreshRate())).append("Hz")
                        .append(isExt ? " (SF缓存)\n" : "\n");
            }
        }
        final String logicalInfo = logicalSb.toString().trim();
        final boolean extPresent = hasLogicalExt;

        mRootExec.execute(() -> {
            final PrivilegedShell.Backend backend = PrivilegedShell.detectBackend(this);
            final boolean hasRoot = (backend == PrivilegedShell.Backend.ROOT);
            final boolean hasShizuku = (backend == PrivilegedShell.Backend.SHIZUKU);
            final boolean hasPriv = hasRoot || hasShizuku;
            final boolean shizukuAlive = !hasPriv && PrivilegedShell.isShizukuBinderAlive();

            String daemonVer = hasRoot ? PrivilegedShell.execSu("[ -x " + DAEMON_SCRIPT + " ] && " + DAEMON_SCRIPT + " --version 2>/dev/null")
                    : (hasShizuku ? PrivilegedShell.execScript(this, "--version") : "");
            boolean grabReady = hasRoot && !PrivilegedShell.execSu("[ -x " + GRAB_BIN + " ] && echo OK").isEmpty();
            boolean needDeploy = hasRoot && (!APP_VERSION.equals(daemonVer.trim()) || !grabReady);

            String hwc = hasPriv ? PrivilegedShell.execScript(this, "--status") : "";
            String castRaw = hasPriv ? PrivilegedShell.execScript(this, "--cast-status") : "";
            String hzRaw = hasPriv ? PrivilegedShell.execScript(this, "--list-hz") : "";
            String navRaw = hasPriv ? PrivilegedShell.execScript(this, "--nav-status") : "";

            String parsedCastState = extractGroup(castRaw, "CAST_STATE=([a-z]+)");
            if (parsedCastState.isEmpty()) {
                parsedCastState = extPresent ? "active" : "unplugged";
            }
            final String castState = parsedCastState;
            final String maxRes = extractGroup(hzRaw, "MAX_RES=([0-9]+x[0-9]+)");
            final String availStr = extractGroup(hzRaw, "AVAILABLE_HZ=([0-9,]+)");
            final int[] availHz = parseIntList(availStr);
            final String liveNav = extractGroup(navRaw, "NAV_STATE=([a-z]+)");

            runOnUiThread(() -> {
                mBackend = backend;
                mCastState = castState;
                mExtConnectedNow = "active".equals(castState) || extPresent;
                mLiveNavState = liveNav;
                updateCastButtonStyles();
                updateLiveNavButtons();

                if (hasShizuku) {
                    try {
                        startForegroundService(new Intent(this, CastMonitorService.class));
                    } catch (Throwable ignored) {
                    }
                    if (HookConfig.MODE_BLACKSCREEN.equals(mSelectedMode)) {
                        mSelectedMode = HookConfig.MODE_MIRROR;
                        updateModeCardStyles();
                    }
                    mModeBlackCard.setText("黑屏投屏（需 Root 权限）\n免 Root 模式下不支持物理熄灭背光");
                } else {
                    mModeBlackCard.setText("黑屏投屏（防误触唤醒）\n熄灭内屏省电 · 摸屏即亮");
                }

                mDeployBanner.setVisibility(needDeploy ? View.VISIBLE : View.GONE);
                if (needDeploy) {
                    mDeployBannerText.setText(daemonVer.isEmpty()
                            ? "检测到后台守护脚本未部署，点击右侧一键安装（v" + APP_VERSION + "）"
                            : "后台守护有新版本（当前 " + daemonVer + " → v" + APP_VERSION + "）");
                }

                if ("active".equals(castState)) {
                    rebuildHzChips(availHz, maxRes);
                } else {
                    rebuildHzChips(new int[0], "");
                }

                if (hasRoot) {
                    mBadgeRoot.setText("● Root 完整模式");
                    mBadgeRoot.setTextColor(cGreen);
                    mBadgeRoot.setBackground(roundedBox(cGreenSoft, 0, dp(20)));
                } else if (hasShizuku) {
                    mBadgeRoot.setText("● Shizuku 免 Root 模式");
                    mBadgeRoot.setTextColor(cAccent);
                    mBadgeRoot.setBackground(roundedBox(cAccentSoft, 0, dp(20)));
                } else if (shizukuAlive) {
                    mBadgeRoot.setText("● 点击授权 Shizuku");
                    mBadgeRoot.setTextColor(cAmber);
                    mBadgeRoot.setBackground(roundedBox(cAmberSoft, cAmber, dp(20)));
                } else {
                    mBadgeRoot.setText("● 需 Root 或 Shizuku");
                    mBadgeRoot.setTextColor(cAmber);
                    mBadgeRoot.setBackground(roundedBox(cAmberSoft, 0, dp(20)));
                }

                String hwRes = extractGroup(hwc, "Display WxH:\\s*([0-9]+x[0-9]+)");
                String hwFps = extractGroup(hwc, "cur:([0-9]+)");
                String hwCfg = extractGroup(hwc, "active config index:\\s*([0-9]+)");
                String innerLabel = (hasRoot && HookConfig.MODE_BLACKSCREEN.equals(mSelectedMode))
                        ? "平板内屏 [黑屏待唤醒]" : "平板内屏 [亮屏]";

                if ("standby".equals(castState)) {
                    mHeroFpsView.setText("已插线 · 未开启投屏");
                    mHeroFpsView.setTextColor(cAmber);
                    mHeroSubView.setText("物理线已连接；点击下方「开启投屏」即可随时输出，无需重新拔插");
                    mHeroTopoBadge.setText("平板内屏 [原生比例]  ✕  外接显示器 [待机]");
                    mHeroTopoBadge.setTextColor(cAmber);
                    mHeroTopoBadge.setBackground(roundedBox(cAmberSoft, 0, dp(14)));
                } else if (!hwFps.isEmpty() && !hwRes.isEmpty()) {
                    mHeroFpsView.setText(hwRes + "  ·  " + hwFps + " Hz");
                    mHeroFpsView.setTextColor(cGreen);
                    mHeroSubView.setText("高通 HWC 硬件实测输出（activeConfig=" + hwCfg + "）");
                    mHeroTopoBadge.setText(innerLabel + "  ⇄  外接屏 [" + hwRes + " · " + hwFps + "Hz]");
                    mHeroTopoBadge.setTextColor(cGreen);
                    mHeroTopoBadge.setBackground(roundedBox(cGreenSoft, 0, dp(14)));
                } else if (!extPresent) {
                    mHeroFpsView.setText("未接入外接显示器");
                    mHeroFpsView.setTextColor(cTextSecondary);
                    mHeroSubView.setText("插入扩展坞或直连线后将自动检测");
                    mHeroTopoBadge.setText("平板内屏 [原生模式]  ·  未连接外接屏");
                    mHeroTopoBadge.setTextColor(cTextSecondary);
                    mHeroTopoBadge.setBackground(roundedBox(cSurfaceAlt, 0, dp(14)));
                } else if (!hasPriv) {
                    mHeroFpsView.setText("外接屏已接入（需权限）");
                    mHeroFpsView.setTextColor(cAmber);
                    mHeroSubView.setText("请授予 Root 权限，或启动 Shizuku 后点击上方「授权 Shizuku」标签");
                } else {
                    mHeroFpsView.setText("外接屏已接入");
                    mHeroFpsView.setTextColor(cAccent);
                    mHeroSubView.setText("点击右侧刷新率按钮可立即硬件切档");
                }

                StringBuilder diag = new StringBuilder();
                diag.append("ColorCast v").append(APP_VERSION)
                        .append(" | backend=").append(backend.name())
                        .append(" | script=").append(daemonVer.isEmpty() ? "missing" : daemonVer)
                        .append(" | cast=").append(castState)
                        .append(" | nav=").append(liveNav.isEmpty() ? "unknown" : liveNav)
                        .append("\n\n").append(logicalInfo);
                if (!hwc.isEmpty()) {
                    diag.append("\n\n[Composer3 硬件实测]\n").append(hwc);
                }
                if (hasRoot) {
                    diag.append("\n\n应急熔断: su -c \"setprop debug.fhaz.ext_hook disabled\"");
                }
                mLastDiagRaw = diag.toString();
                mDiagText.setText(mLastDiagRaw);
            });
        });
    }

    private int[] parseIntList(String csv) {
        if (csv == null || csv.isEmpty()) return new int[0];
        String[] parts = csv.split(",");
        List<Integer> list = new ArrayList<>();
        for (String p : parts) {
            try {
                int v = Integer.parseInt(p.trim());
                if (v > 0) list.add(v);
            } catch (NumberFormatException ignored) {
            }
        }
        int[] out = new int[list.size()];
        for (int i = 0; i < list.size(); i++) out[i] = list.get(i);
        return out;
    }

    private String extractGroup(String text, String regex) {
        if (text == null || text.isEmpty()) return "";
        Matcher m = Pattern.compile(regex).matcher(text);
        return m.find() && m.groupCount() >= 1 ? m.group(1) : "";
    }

    private String runSu(String cmd) {
        return PrivilegedShell.execSu(cmd);
    }

    private void haptic(View v) {
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.setBackground(roundedBox(cCard, cCardBorder, dp(16)));
        return card;
    }

    private TextView makeActionPill(String text, int fg, int bg) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(fg);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), dp(10), dp(10), dp(10));
        tv.setBackground(roundedBox(bg, cCardBorder, dp(11)));
        return tv;
    }

    private TextView makeBadge(String text, int fg, int bg) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(11);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(fg);
        tv.setPadding(dp(10), dp(5), dp(10), dp(5));
        tv.setBackground(roundedBox(bg, 0, dp(20)));
        return tv;
    }

    private GradientDrawable roundedBox(int fillColor, int strokeColor, int radiusPx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(radiusPx);
        if (strokeColor != 0) {
            gd.setStroke(dp(1), strokeColor);
        }
        return gd;
    }

    private void addSpacer(LinearLayout parent, int heightDp) {
        parent.addView(new View(this), new LinearLayout.LayoutParams(1, dp(heightDp)));
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
