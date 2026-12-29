package com.fhaz.coloros.extdisplay;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private static final String DAEMON_SCRIPT = "/data/adb/service.d/ext_display_16x9.sh";

    private SharedPreferences mPrefs;
    private boolean mWorldReadableOk = false;
    private boolean mIsDark = false;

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

    // Views
    private TextView mHeroFpsView;
    private TextView mHeroSubView;
    private TextView mBadgeModule;
    private TextView mBadgeRoot;
    private TextView mBtnCastEnable;
    private TextView mBtnCastDisable;
    private String mCastState = "unplugged";
    private TextView mModeMirrorCard;
    private TextView mModeBlackCard;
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
    private final int[] mTimeoutValues = {5, 8, 15, 30};
    private final String[] mTimeoutLabels = {"5秒", "8秒", "15秒", "30秒"};
    private TextView[] mTimeoutChips;
    private Switch mSwitchEnabled;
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
        mPrefs = openPrefs();
        String saved = mPrefs.getString("mode", HookConfig.MODE_MIRROR);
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
        int hPad = dp(28);
        page.setPadding(hPad, dp(36), hPad, dp(28));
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
        title.setText("ColorOS 外接屏控制");
        title.setTextSize(26);
        title.setTextColor(cTextPrimary);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        TextView subtitle = new TextView(this);
        subtitle.setText("ColorOS 16 / Android 16 · v1.7.0 通用外接屏控制台");
        subtitle.setTextSize(13);
        subtitle.setTextColor(cTextSecondary);
        titleCol.addView(title);
        titleCol.addView(subtitle);
        header.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnRefreshTop = new TextView(this);
        btnRefreshTop.setText("刷新硬件状态");
        btnRefreshTop.setTextSize(13);
        btnRefreshTop.setTextColor(cAccent);
        btnRefreshTop.setTypeface(Typeface.DEFAULT_BOLD);
        btnRefreshTop.setPadding(dp(18), dp(10), dp(18), dp(10));
        btnRefreshTop.setBackground(roundedBox(cAccentSoft, cAccent, dp(22)));
        btnRefreshTop.setOnClickListener(v -> refreshDisplayStatus());
        header.addView(btnRefreshTop);
        page.addView(header);
        addSpacer(page, 20);

        LinearLayout heroCard = buildHeroCard();
        LinearLayout gestureSafetyCard = buildGestureSafetyCard();
        LinearLayout hzCard = buildHzCard();
        LinearLayout ratioCard = buildRatioCard();
        LinearLayout modeCard = buildModeCard();
        LinearLayout diagCard = buildDiagCard();

        int screenWidthDp = getResources().getConfiguration().screenWidthDp;
        if (screenWidthDp >= 600) {
            LinearLayout columns = new LinearLayout(this);
            columns.setOrientation(LinearLayout.HORIZONTAL);
            columns.setBaselineAligned(false);

            LinearLayout leftCol = new LinearLayout(this);
            leftCol.setOrientation(LinearLayout.VERTICAL);
            leftCol.addView(heroCard);
            addSpacer(leftCol, 16);
            leftCol.addView(gestureSafetyCard);

            LinearLayout rightCol = new LinearLayout(this);
            rightCol.setOrientation(LinearLayout.VERTICAL);
            rightCol.addView(hzCard);
            addSpacer(rightCol, 16);
            rightCol.addView(ratioCard);
            addSpacer(rightCol, 16);
            rightCol.addView(modeCard);
            addSpacer(rightCol, 16);
            rightCol.addView(diagCard);

            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 4.3f);
            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 5.7f);
            rightLp.leftMargin = dp(18);
            columns.addView(leftCol, leftLp);
            columns.addView(rightCol, rightLp);
            page.addView(columns);
        } else {
            page.addView(heroCard);
            addSpacer(page, 14);
            page.addView(hzCard);
            addSpacer(page, 14);
            page.addView(ratioCard);
            addSpacer(page, 14);
            page.addView(modeCard);
            addSpacer(page, 14);
            page.addView(gestureSafetyCard);
            addSpacer(page, 14);
            page.addView(diagCard);
        }

        setContentView(scroll);
        refreshDisplayStatus();
    }

    private LinearLayout buildHeroCard() {
        LinearLayout heroCard = makeCard();
        TextView heroLabel = new TextView(this);
        heroLabel.setText("外接屏实时硬件输出（高通 Composer3）");
        heroLabel.setTextSize(13);
        heroLabel.setTextColor(cTextSecondary);
        heroCard.addView(heroLabel);

        mHeroFpsView = new TextView(this);
        mHeroFpsView.setText("正在读取硬件状态...");
        mHeroFpsView.setTextSize(30);
        mHeroFpsView.setTypeface(Typeface.DEFAULT_BOLD);
        mHeroFpsView.setTextColor(cTextPrimary);
        mHeroFpsView.setPadding(0, dp(8), 0, dp(6));
        heroCard.addView(mHeroFpsView);

        mHeroSubView = new TextView(this);
        mHeroSubView.setText("自动区分硬件真实输出与 SurfaceFlinger 逻辑缓存");
        mHeroSubView.setTextSize(12);
        mHeroSubView.setTextColor(cTextSecondary);
        heroCard.addView(mHeroSubView);

        addSpacer(heroCard, 14);
        LinearLayout badges = new LinearLayout(this);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        mBadgeModule = makeBadge(
                mWorldReadableOk ? "● Vector/LSPosed 已激活" : "● 模块未激活",
                mWorldReadableOk ? cGreen : cAmber,
                mWorldReadableOk ? cGreenSoft : cAmberSoft);
        mBadgeRoot = makeBadge("● 检测 Root...", cTextSecondary, cSurfaceAlt);
        badges.addView(mBadgeModule);
        badges.addView(new View(this), new LinearLayout.LayoutParams(dp(8), 1));
        badges.addView(mBadgeRoot);
        heroCard.addView(badges);

        addSpacer(heroCard, 16);
        TextView castLabel = new TextView(this);
        castLabel.setText("有线投屏开关（保留系统插线弹窗，插线后随时可在此开关）");
        castLabel.setTextSize(12);
        castLabel.setTextColor(cTextSecondary);
        castLabel.setPadding(0, 0, 0, dp(8));
        heroCard.addView(castLabel);

        LinearLayout castBtns = new LinearLayout(this);
        castBtns.setOrientation(LinearLayout.HORIZONTAL);
        mBtnCastEnable = makeActionPill("开启投屏", Color.WHITE, cAccent);
        mBtnCastEnable.setPadding(dp(12), dp(12), dp(12), dp(12));
        mBtnCastEnable.setOnClickListener(v -> runCastToggle(true));
        mBtnCastDisable = makeActionPill("关闭投屏", cTextPrimary, cSurfaceAlt);
        mBtnCastDisable.setPadding(dp(12), dp(12), dp(12), dp(12));
        mBtnCastDisable.setOnClickListener(v -> runCastToggle(false));
        LinearLayout.LayoutParams cLp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams cLp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cLp2.leftMargin = dp(10);
        castBtns.addView(mBtnCastEnable, cLp1);
        castBtns.addView(mBtnCastDisable, cLp2);
        heroCard.addView(castBtns);
        updateCastButtonStyles();
        return heroCard;
    }

    private LinearLayout buildGestureSafetyCard() {
        LinearLayout card = makeCard();
        TextView t = new TextView(this);
        t.setText("导航方式与退出策略");
        t.setTextSize(15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(cTextPrimary);
        card.addView(t);

        TextView hint = new TextView(this);
        hint.setText("选择开始投屏时使用的导航方式（已修复 ColorOS 16 手势与三键冲突）");
        hint.setTextSize(12);
        hint.setTextColor(cTextSecondary);
        hint.setPadding(0, dp(4), 0, dp(10));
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
            chip.setPadding(dp(6), dp(11), dp(6), dp(11));
            chip.setOnClickListener(v -> {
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
        addSpacer(card, 12);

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
        TextView btnThree = makeActionPill("立即切虚拟三键", cAccent, cAccentSoft);
        btnThree.setOnClickListener(v -> runScriptAction("--nav-threebutton"));
        TextView btnGest = makeActionPill("立即切全面屏手势", cTextPrimary, cSurfaceAlt);
        btnGest.setOnClickListener(v -> runScriptAction("--nav-gestural"));
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp2.leftMargin = dp(8);
        navBtns.addView(btnThree, lp1);
        navBtns.addView(btnGest, lp2);
        card.addView(navBtns);
        addSpacer(card, 14);

        mSwitchEnabled = new Switch(this);
        mSwitchEnabled.setText("启用模块（关闭即熔断放行原逻辑）");
        mSwitchEnabled.setTextColor(cTextPrimary);
        mSwitchEnabled.setTextSize(13);
        mSwitchEnabled.setChecked(mPrefs.getBoolean("enabled", true));
        mSwitchEnabled.setPadding(0, dp(6), 0, dp(6));
        mSwitchEnabled.setOnCheckedChangeListener((b, c) -> saveConfig(false, true, false, false));
        card.addView(mSwitchEnabled);

        mSwitchDryRun = new Switch(this);
        mSwitchDryRun.setText("Dry-Run 仅打日志模式（排查签名用）");
        mSwitchDryRun.setTextColor(cTextSecondary);
        mSwitchDryRun.setTextSize(12);
        mSwitchDryRun.setChecked(mPrefs.getBoolean("dry_run", false));
        mSwitchDryRun.setPadding(0, dp(4), 0, dp(2));
        mSwitchDryRun.setOnCheckedChangeListener((b, c) -> saveConfig(false, false, false, false));
        card.addView(mSwitchDryRun);
        return card;
    }

    private LinearLayout buildRatioCard() {
        LinearLayout card = makeCard();
        TextView title = new TextView(this);
        title.setText("投屏画面比例（点击实时生效，退出投屏自动还原原生比例）");
        title.setTextSize(15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(cTextPrimary);
        card.addView(title);

        TextView desc = new TextView(this);
        desc.setText("仅在点击系统「投屏」确认后生效；选「不投屏」时不会改变平板比例");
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
            chip.setPadding(dp(4), dp(12), dp(4), dp(12));
            chip.setOnClickListener(v -> {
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
        mHzDescView.setPadding(0, dp(3), 0, dp(14));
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
            if (start > 0) {
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = dp(8);
                mHzChipContainer.addView(row, rlp);
            } else {
                mHzChipContainer.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            }
            for (int i = start; i < end; i++) {
                final int hzVal = vals.get(i);
                TextView chip = new TextView(this);
                chip.setText(labels.get(i));
                chip.setTextSize(14);
                chip.setTypeface(Typeface.DEFAULT_BOLD);
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(dp(6), dp(13), dp(6), dp(13));
                chip.setOnClickListener(v -> {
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
        modeDesc.setText("黑屏投屏仅关闭平板背光（外接 2K 144Hz 正常输出），轻触平板屏幕即瞬间点亮");
        modeDesc.setTextSize(12);
        modeDesc.setTextColor(cTextSecondary);
        modeDesc.setPadding(0, dp(3), 0, dp(14));
        modeCard.addView(modeDesc);

        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);

        mModeMirrorCard = new TextView(this);
        mModeMirrorCard.setText("亮屏镜像模式\n双屏同步常亮 + 16:9 无黑边");
        mModeMirrorCard.setTextSize(13);
        mModeMirrorCard.setLineSpacing(dp(4), 1f);
        mModeMirrorCard.setPadding(dp(16), dp(16), dp(16), dp(16));
        mModeMirrorCard.setOnClickListener(v -> {
            mSelectedMode = HookConfig.MODE_MIRROR;
            updateModeCardStyles();
            saveConfig(false, true, false, false);
        });

        mModeBlackCard = new TextView(this);
        mModeBlackCard.setText("黑屏投屏模式（触控点亮）\n熄灭内屏省电 · 摸屏即亮 · 拔线还原");
        mModeBlackCard.setTextSize(13);
        mModeBlackCard.setLineSpacing(dp(4), 1f);
        mModeBlackCard.setPadding(dp(16), dp(16), dp(16), dp(16));
        mModeBlackCard.setOnClickListener(v -> {
            mSelectedMode = HookConfig.MODE_BLACKSCREEN;
            updateModeCardStyles();
            saveConfig(false, true, false, false);
        });

        LinearLayout.LayoutParams mLp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams mLp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        mLp2.leftMargin = dp(12);
        modeRow.addView(mModeMirrorCard, mLp1);
        modeRow.addView(mModeBlackCard, mLp2);
        modeCard.addView(modeRow);
        updateModeCardStyles();

        addSpacer(modeCard, 14);
        TextView toLabel = new TextView(this);
        toLabel.setText("黑屏模式下：点亮后无触控自动重新熄屏时间");
        toLabel.setTextSize(12);
        toLabel.setTextColor(cTextSecondary);
        toLabel.setPadding(0, 0, 0, dp(8));
        modeCard.addView(toLabel);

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
                mBlackTimeoutSec = sec;
                updateTimeoutChipStyles();
                saveConfig(false, HookConfig.MODE_BLACKSCREEN.equals(mSelectedMode), false, false);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(8);
            toRow.addView(chip, lp);
            mTimeoutChips[i] = chip;
        }
        modeCard.addView(toRow);
        updateTimeoutChipStyles();
        return modeCard;
    }

    private LinearLayout buildDiagCard() {
        LinearLayout card = makeCard();
        TextView t = new TextView(this);
        t.setText("实时硬件与逻辑诊断");
        t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(cTextPrimary);
        card.addView(t);
        addSpacer(card, 10);

        mDiagText = new TextView(this);
        mDiagText.setTextSize(12);
        mDiagText.setTextColor(cTextSecondary);
        mDiagText.setBackground(roundedBox(cSurfaceAlt, cCardBorder, dp(12)));
        mDiagText.setPadding(dp(14), dp(12), dp(14), dp(12));
        mDiagText.setTypeface(Typeface.MONOSPACE);
        card.addView(mDiagText);
        return card;
    }

    private void runCastToggle(boolean enable) {
        new Thread(() -> {
            String out = runSu(DAEMON_SCRIPT + (enable ? " --cast-enable" : " --cast-disable"));
            runOnUiThread(() -> Toast.makeText(this,
                    out.isEmpty() ? "请先在 KernelSU 管理器授予本应用 Root 权限" : out,
                    Toast.LENGTH_SHORT).show());
            try {
                Thread.sleep(enable ? 1800 : 1000);
            } catch (InterruptedException ignored) {
            }
            runOnUiThread(this::refreshDisplayStatus);
        }).start();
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

    private void runScriptAction(String args) {
        new Thread(() -> {
            String out = runSu(DAEMON_SCRIPT + " " + args);
            runOnUiThread(() -> Toast.makeText(this,
                    out.isEmpty() ? "请先在 KernelSU 管理器授予本应用 Root 权限" : out,
                    Toast.LENGTH_SHORT).show());
        }).start();
    }

    private void updateHzChipStyles() {
        for (int i = 0; i < mDynamicHzValues.size(); i++) {
            boolean active = (mDynamicHzValues.get(i) == mSelectedHz);
            TextView chip = mDynamicHzChips.get(i);
            chip.setTextColor(active ? Color.WHITE : cTextPrimary);
            chip.setBackground(roundedBox(active ? cAccent : cSurfaceAlt, active ? cAccent : cCardBorder, dp(12)));
        }
    }

    private void updateRatioChipStyles() {
        for (int i = 0; i < mRatioValues.length; i++) {
            boolean active = mRatioValues[i].equals(mSelectedRatio);
            mRatioChips[i].setTextColor(active ? Color.WHITE : cTextPrimary);
            mRatioChips[i].setBackground(roundedBox(active ? cAccent : cSurfaceAlt, active ? cAccent : cCardBorder, dp(12)));
        }
    }

    private void updateNavChipStyles() {
        for (int i = 0; i < mNavValues.length; i++) {
            boolean active = mNavValues[i].equals(mSelectedNavMode);
            mNavChips[i].setTextColor(active ? Color.WHITE : cTextPrimary);
            mNavChips[i].setBackground(roundedBox(active ? cAccent : cSurfaceAlt, active ? cAccent : cCardBorder, dp(11)));
        }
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
        mModeMirrorCard.setBackground(roundedBox(!isBlack ? cAccentSoft : cSurfaceAlt, !isBlack ? cAccent : cCardBorder, dp(14)));

        mModeBlackCard.setTextColor(isBlack ? cAccent : cTextPrimary);
        mModeBlackCard.setTypeface(isBlack ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        mModeBlackCard.setBackground(roundedBox(isBlack ? cAccentSoft : cSurfaceAlt, isBlack ? cAccent : cCardBorder, dp(14)));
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
        new Thread(() -> {
            runSu("setprop debug.fhaz.ext_hook ''");
            String msg = null;
            if (applyHwcNow && enabled && !dryRun && mSelectedHz > 0) {
                String out = runSu(DAEMON_SCRIPT + " --apply-hz " + mSelectedHz);
                if (out.startsWith("OK:")) {
                    msg = "硬件已切换至 " + (mSelectedHz >= 900 ? "最高刷新率" : (mSelectedHz + " Hz"));
                } else {
                    msg = out.isEmpty() ? "已保存；请在 KernelSU 授权本应用 Root 以实时切档" : out;
                }
            }
            if (applyRatioNow) {
                if (extLive) {
                    String out = runSu(DAEMON_SCRIPT + " --apply-ratio " + mSelectedRatio);
                    msg = out.isEmpty() ? "已保存比例（需 Root 实时生效）" : out;
                } else {
                    msg = "已保存投屏比例：" + ("native".equals(mSelectedRatio) ? "原生比例" : mSelectedRatio) + "（投屏时生效）";
                }
            }
            if (applyNavNow) {
                if (extLive) {
                    if ("threebutton".equals(mSelectedNavMode)) {
                        String out = runSu(DAEMON_SCRIPT + " --nav-threebutton");
                        if (!out.isEmpty()) msg = out;
                    } else if ("gestural".equals(mSelectedNavMode)) {
                        String out = runSu(DAEMON_SCRIPT + " --nav-gestural");
                        if (!out.isEmpty()) msg = out;
                    }
                } else {
                    String navName = "keep".equals(mSelectedNavMode) ? "保持当前"
                            : ("threebutton".equals(mSelectedNavMode) ? "虚拟三键" : "全面屏手势");
                    msg = "已保存投屏时导航模式：" + navName + "（投屏时生效；现在切换请点下方立即切换）";
                }
            }
            if (applyBlackscreenNow) {
                if (enabled && !dryRun && HookConfig.MODE_BLACKSCREEN.equals(mSelectedMode)) {
                    String out = runSu(DAEMON_SCRIPT + " --blackscreen-start " + mBlackTimeoutSec);
                    msg = out.isEmpty() ? "已保存；请在 KernelSU 授权 Root 以启用黑屏投屏" : out;
                } else {
                    String out = runSu(DAEMON_SCRIPT + " --blackscreen-stop");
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
        }).start();
    }

    private void refreshDisplayStatus() {
        DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        StringBuilder logicalSb = new StringBuilder();
        boolean hasLogicalExt = false;
        if (dm != null) {
            for (Display d : dm.getDisplays()) {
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
        mExtConnectedNow = hasLogicalExt;

        new Thread(() -> {
            String uidOut = runSu("id");
            boolean hasRoot = uidOut.contains("uid=0");
            String hwc = hasRoot ? runSu(DAEMON_SCRIPT + " --status") : "";
            String castRaw = hasRoot ? runSu(DAEMON_SCRIPT + " --cast-status") : "";
            String hzRaw = hasRoot ? runSu(DAEMON_SCRIPT + " --list-hz") : "";
            String parsedCastState = extractGroup(castRaw, "CAST_STATE=([a-z]+)");
            if (parsedCastState.isEmpty()) {
                parsedCastState = extPresent ? "active" : "unplugged";
            }
            final String castState = parsedCastState;
            final String maxRes = extractGroup(hzRaw, "MAX_RES=([0-9]+x[0-9]+)");
            final String availStr = extractGroup(hzRaw, "AVAILABLE_HZ=([0-9,]+)");
            final int[] availHz = parseIntList(availStr);

            runOnUiThread(() -> {
                mCastState = castState;
                mExtConnectedNow = "active".equals(castState) || extPresent;
                updateCastButtonStyles();
                if ("active".equals(castState)) {
                    rebuildHzChips(availHz, maxRes);
                } else {
                    rebuildHzChips(new int[0], "");
                }

                if (hasRoot) {
                    mBadgeRoot.setText("● Root 权限就绪");
                    mBadgeRoot.setTextColor(cGreen);
                    mBadgeRoot.setBackground(roundedBox(cGreenSoft, 0, dp(20)));
                } else {
                    mBadgeRoot.setText("● 需在 KernelSU 授权 Root");
                    mBadgeRoot.setTextColor(cAmber);
                    mBadgeRoot.setBackground(roundedBox(cAmberSoft, 0, dp(20)));
                }

                String hwRes = extractGroup(hwc, "Display WxH:\\s*([0-9]+x[0-9]+)");
                String hwFps = extractGroup(hwc, "cur:([0-9]+)");
                String hwCfg = extractGroup(hwc, "active config index:\\s*([0-9]+)");

                if ("standby".equals(castState)) {
                    mHeroFpsView.setText("已插线 · 未开启投屏");
                    mHeroFpsView.setTextColor(cAmber);
                    mHeroSubView.setText("物理线已连接；点击下方「开启投屏」即可随时输出，无需重新拔插");
                } else if (!hwFps.isEmpty() && !hwRes.isEmpty()) {
                    mHeroFpsView.setText(hwRes + "  ·  " + hwFps + " Hz");
                    mHeroFpsView.setTextColor(cGreen);
                    mHeroSubView.setText("高通 HWC 硬件实测输出（activeConfig=" + hwCfg + "）· 逻辑层 SF 缓存显示 60Hz 属正常现象");
                } else if (!extPresent) {
                    mHeroFpsView.setText("未接入外接显示器");
                    mHeroFpsView.setTextColor(cTextSecondary);
                    mHeroSubView.setText("插入扩展坞或 C-to-DP 线后将自动检测");
                } else if (!hasRoot) {
                    mHeroFpsView.setText("外接屏已接入（需 Root 读取真实帧率）");
                    mHeroFpsView.setTextColor(cAmber);
                    mHeroSubView.setText("请在 KernelSU 管理器中授予「ColorOS 外接屏控制」Root 权限");
                } else {
                    mHeroFpsView.setText("外接屏已接入");
                    mHeroFpsView.setTextColor(cAccent);
                    mHeroSubView.setText("点击右侧刷新率按钮可立即硬件切档");
                }

                StringBuilder diag = new StringBuilder();
                diag.append(logicalInfo);
                if (!hwc.isEmpty()) {
                    diag.append("\n\n[Composer3 硬件实测]\n").append(hwc);
                }
                diag.append("\n\n应急熔断: su -c \"setprop debug.fhaz.ext_hook disabled\"");
                mDiagText.setText(diag.toString());
            });
        }).start();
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

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(18), dp(20), dp(18));
        card.setBackground(roundedBox(cCard, cCardBorder, dp(18)));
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
        tv.setBackground(roundedBox(bg, cCardBorder, dp(12)));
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
