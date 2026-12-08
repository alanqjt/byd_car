package com.qjt.dualviewnav;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * Head-unit friendly settings UI for 910 dual-view navigation.
 */
public final class MainActivity extends Activity {
    private DualViewConfig config;

    private Switch swEnabled;
    private Switch swAutoNavi;
    private Switch swAllowCruise;
    private Switch swFloatingToggle;
    private Switch swRoundedCardFrame;
    private Switch swShowRightToolbar;
    private SeekBar sbRatio;
    private TextView tvRatioValue;
    private SeekBar sbZoom;
    private TextView tvZoomValue;
    private SeekBar sbFps;
    private TextView tvFpsValue;
    private SeekBar sbRecenter;
    private TextView tvRecenterValue;
    private Button[] modeButtons;
    private int selectedRightMode;

    /** Hooked by HookEntry to return true when LSPosed module is active. */
    public static boolean isModuleActive() {
        return false;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        config = DualViewConfigStore.loadInModuleApp(this);
        selectedRightMode = config.rightMode;
        setContentView(buildUi());
        bindConfigToViews(config);
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0F141B"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(24);
        root.setPadding(pad, dp(20), pad, dp(28));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Header
        TextView title = new TextView(this);
        title.setText("910 双视图导航（左 3D 车道级 + 右 2D 路线图）");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("对标高德 iPhone Duo 官方双视野：左 MAIN 3D 车道级 + 右 EX_2 2D SD 路线图 · 作者：by-可达鸭");
        subtitle.setTextColor(Color.parseColor("#8FA3B8"));
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        subtitle.setPadding(0, dp(4), 0, dp(14));
        root.addView(subtitle);

        // Activation status banner
        boolean active = isModuleActive();
        TextView statusBanner = new TextView(this);
        statusBanner.setText(active
                ? "LSPosed 状态：已激活（请在 LSPosed 勾选「com.byd.launchermap」并重启地图）"
                : "LSPosed 状态：未激活（请在 LSPosed 中启用本模块并勾选 com.byd.launchermap）");
        statusBanner.setTextColor(active ? Color.parseColor("#A7F3D0") : Color.parseColor("#FDE68A"));
        statusBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        statusBanner.setPadding(dp(14), dp(10), dp(14), dp(10));
        statusBanner.setBackground(roundRect(active ? "#123428" : "#3A2C12", 12));
        root.addView(statusBanner, matchWrapWithBottom(dp(16)));

        // Switches card
        LinearLayout switchesCard = createCard();
        swEnabled = addSwitchRow(switchesCard, "启用中控双视图导航", "关闭后完全恢复 910 原版单屏模式");
        swAutoNavi = addSwitchRow(switchesCard, "导航自动进入双视图", "开始导航/模拟导航自动分屏，搜索/算路/退出导航自动恢复全屏");
        swAllowCruise = addSwitchRow(switchesCard, "首页/巡航允许手动切换", "在首页地图也可点击悬浮按钮手动预览或开启双视图");
        swFloatingToggle = addSwitchRow(switchesCard, "显示地图悬浮切换按钮", "轻点切「双视/单屏」，长按切右屏模式，支持拖动位置");
        swRoundedCardFrame = addSwitchRow(switchesCard, "官方圆角双卡片遮罩", "还原 iPhone Duo 左右独立圆角卡片 + 黑色极细中缝，自动隐藏多余小鹰眼");
        swShowRightToolbar = addSwitchRow(switchesCard, "右屏显示快捷工具栏", "关闭时采用官方极简无遮挡右屏（双击右屏切前路/全览，拖图时浮现回位按钮）");
        root.addView(switchesCard, matchWrapWithBottom(dp(16)));

        // Right-pane mode selector card
        LinearLayout modeCard = createCard();
        TextView modeHeader = sectionLabel("右屏默认视图模式（官方极简模式下可双击右屏切换「2D前路 ↔ 全览」）");
        modeCard.addView(modeHeader);

        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setPadding(0, dp(10), 0, dp(10));
        String[] modeTitles = {
                "2D前路（官方默认）",
                "2D全览（路线全景）",
                "2D北上（正北跟随）"
        };
        modeButtons = new Button[modeTitles.length];
        for (int i = 0; i < modeTitles.length; i++) {
            final int mode = i;
            Button btn = new Button(this);
            btn.setText(modeTitles[i]);
            btn.setAllCaps(false);
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            btn.setOnClickListener(v -> {
                selectedRightMode = mode;
                refreshModeButtons();
                saveCurrentConfig(false);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, dp(46), 1.0f);
            if (i > 0) {
                lp.leftMargin = dp(10);
            }
            modeRow.addView(btn, lp);
            modeButtons[i] = btn;
        }
        modeCard.addView(modeRow);
        root.addView(modeCard, matchWrapWithBottom(dp(16)));

        // Sliders card
        LinearLayout slidersCard = createCard();
        // Split ratio: 42..68 (progress 0..26)
        tvRatioValue = addSliderHeader(slidersCard, "左屏（3D 车道级）占比", "50% : 50%");
        sbRatio = addSeekBar(slidersCard, 26);
        sbRatio.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int leftPct = 42 + progress;
                tvRatioValue.setText(leftPct + "% : " + (100 - leftPct) + "%");
            }
        });

        LinearLayout presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetRow.setPadding(0, dp(4), 0, dp(14));
        addRatioPreset(presetRow, "50 : 50（官方对称）", 50);
        addRatioPreset(presetRow, "56 : 44", 56);
        addRatioPreset(presetRow, "62 : 38", 62);
        slidersCard.addView(presetRow);

        // Right 2D zoom: 11.0 .. 17.0 in 0.2 steps (progress 0..30)
        tvZoomValue = addSliderHeader(slidersCard, "右屏 2D 前路缩放（13.8 约对应官方 3~5km 走廊）", "13.8 级");
        sbZoom = addSeekBar(slidersCard, 30);
        sbZoom.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float zoom = 11.0f + progress * 0.2f;
                tvZoomValue.setText(String.format(Locale.US, "%.1f 级", zoom));
            }
        });

        // Right FPS cap: 6 .. 30 (progress 0..24)
        tvFpsValue = addSliderHeader(slidersCard, "右屏 EX_2 帧率上限（建议 10~15 fps 保流畅）", "12 fps");
        sbFps = addSeekBar(slidersCard, 24);
        sbFps.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                tvFpsValue.setText((6 + progress) + " fps");
            }
        });

        // Auto recenter: 3 .. 30 s (progress 0..27)
        tvRecenterValue = addSliderHeader(slidersCard, "右屏手动拖动后自动回位时间", "10 秒");
        sbRecenter = addSeekBar(slidersCard, 27);
        sbRecenter.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                tvRecenterValue.setText((3 + progress) + " 秒");
            }
        });
        root.addView(slidersCard, matchWrapWithBottom(dp(18)));

        // Action buttons
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button btnSave = new Button(this);
        btnSave.setText("保存并实时生效");
        btnSave.setAllCaps(false);
        btnSave.setTextColor(Color.WHITE);
        btnSave.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        btnSave.setTypeface(Typeface.DEFAULT_BOLD);
        btnSave.setBackground(roundRect("#1D6BFF", 12));
        btnSave.setOnClickListener(v -> saveCurrentConfig(true));
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(0, dp(50), 2f);
        actions.addView(btnSave, saveLp);

        Button btnReset = new Button(this);
        btnReset.setText("恢复默认");
        btnReset.setAllCaps(false);
        btnReset.setTextColor(Color.parseColor("#D5E1EE"));
        btnReset.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        btnReset.setBackground(roundRect("#263242", 12));
        btnReset.setOnClickListener(v -> {
            DualViewConfig def = DualViewConfig.defaults();
            selectedRightMode = def.rightMode;
            bindConfigToViews(def);
            DualViewConfigStore.saveInModuleApp(this, def);
            Toast.makeText(this, "已恢复默认并同步到地图", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(0, dp(50), 1f);
        resetLp.leftMargin = dp(12);
        actions.addView(btnReset, resetLp);
        root.addView(actions, matchWrapWithBottom(dp(16)));

        // Help card
        LinearLayout helpCard = createCard();
        TextView help = new TextView(this);
        help.setText(
                "车机内快捷交互说明（参考高德 iPhone Duo 双视野设计）：\n"
                        + "• 本模块的所有核心开关与参数已直接嵌入 910 地图内置「设置 → Debug」调试界面顶部卡片，无需切回本 App 即可实时开关和调参。\n"
                        + "• 默认 50:50 对称双圆角卡片 + 随车机昼夜中缝，自动隐藏右下角冗余小鹰眼，保留右侧原版路况光柱图。\n"
                        + "• 左侧保留原版 MAIN 引擎（完整 3D 车道级与 TBT 引导）；右侧为独立 EX_2 2D 俯视 SD 地图（含实时路况、电子眼与红绿灯，隔离仪表 EX_1）。\n"
                        + "• 极简模式下：双击右屏可一键切换「2D前路 ↔ 全览」；按住中央分隔缝可隐藏拖动调节比例；长按顶部「单屏」胶囊可循环切换右屏模式。\n"
                        + "• 右屏支持单指拖动与双指缩放查看远方路况，不影响左屏车道引导，松手后自动回位。\n"
                        + "• 若车辆带原厂 PHUD 且占用 EX_2，模块会自动退避恢复单屏。");
        help.setTextColor(Color.parseColor("#9FB0C4"));
        help.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        help.setLineSpacing(dp(4), 1.0f);
        helpCard.addView(help);
        root.addView(helpCard);

        return scroll;
    }

    private void addRatioPreset(LinearLayout row, String label, int pct) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextColor(Color.parseColor("#D5E1EE"));
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btn.setBackground(roundRect("#223042", 8));
        btn.setOnClickListener(v -> sbRatio.setProgress(pct - 42));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
        if (row.getChildCount() > 0) {
            lp.leftMargin = dp(8);
        }
        row.addView(btn, lp);
    }

    private void bindConfigToViews(DualViewConfig cfg) {
        swEnabled.setChecked(cfg.enabled);
        swAutoNavi.setChecked(cfg.autoEnableOnNavi);
        swAllowCruise.setChecked(cfg.allowManualInCruise);
        swFloatingToggle.setChecked(cfg.showFloatingToggle);
        swRoundedCardFrame.setChecked(cfg.roundedCardFrame);
        swShowRightToolbar.setChecked(cfg.showRightToolbar);

        int ratioPct = Math.round(cfg.splitRatio * 100f);
        sbRatio.setProgress(DualViewConfig.clampInt(ratioPct - 42, 0, 26));
        tvRatioValue.setText(ratioPct + "% : " + (100 - ratioPct) + "%");

        int zoomSteps = Math.round((cfg.rightZoomLevel - 11.0f) * 5f);
        sbZoom.setProgress(DualViewConfig.clampInt(zoomSteps, 0, 30));
        tvZoomValue.setText(String.format(Locale.US, "%.1f 级", cfg.rightZoomLevel));

        sbFps.setProgress(DualViewConfig.clampInt(cfg.rightFps - 6, 0, 24));
        tvFpsValue.setText(cfg.rightFps + " fps");

        sbRecenter.setProgress(DualViewConfig.clampInt(cfg.recenterDelaySec - 3, 0, 27));
        tvRecenterValue.setText(cfg.recenterDelaySec + " 秒");

        selectedRightMode = cfg.rightMode;
        refreshModeButtons();
    }

    private void refreshModeButtons() {
        for (int i = 0; i < modeButtons.length; i++) {
            boolean selected = (i == selectedRightMode);
            modeButtons[i].setBackground(roundRect(selected ? "#1D6BFF" : "#223042", 10));
            modeButtons[i].setTextColor(selected ? Color.WHITE : Color.parseColor("#B8C7D9"));
        }
    }

    private void saveCurrentConfig(boolean showToast) {
        float ratio = (42 + sbRatio.getProgress()) / 100f;
        float zoom = 11.0f + sbZoom.getProgress() * 0.2f;
        int fps = 6 + sbFps.getProgress();
        int recenter = 3 + sbRecenter.getProgress();

        config = new DualViewConfig(
                swEnabled.isChecked(),
                swAutoNavi.isChecked(),
                swAllowCruise.isChecked(),
                swFloatingToggle.isChecked(),
                ratio,
                selectedRightMode,
                zoom,
                fps,
                recenter,
                swRoundedCardFrame.isChecked(),
                swShowRightToolbar.isChecked());
        DualViewConfigStore.saveInModuleApp(this, config);
        if (showToast) {
            Toast.makeText(this, "配置已保存并实时推送到高德地图", Toast.LENGTH_SHORT).show();
        }
    }

    private LinearLayout createCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(roundRect("#17202B", 14));
        return card;
    }

    private Switch addSwitchRow(LinearLayout parent, String titleText, String descText) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvTitle = new TextView(this);
        tvTitle.setText(titleText);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        textCol.addView(tvTitle);

        TextView tvDesc = new TextView(this);
        tvDesc.setText(descText);
        tvDesc.setTextColor(Color.parseColor("#8FA3B8"));
        tvDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        textCol.addView(tvDesc);

        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        row.addView(sw, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(row);
        return sw;
    }

    private TextView sectionLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#D5E1EE"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private TextView addSliderHeader(LinearLayout parent, String titleText, String initialValue) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setPadding(0, dp(8), 0, dp(2));

        TextView label = new TextView(this);
        label.setText(titleText);
        label.setTextColor(Color.WHITE);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        header.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView value = new TextView(this);
        value.setText(initialValue);
        value.setTextColor(Color.parseColor("#60A5FA"));
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        value.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(value);

        parent.addView(header);
        return value;
    }

    private SeekBar addSeekBar(LinearLayout parent, int max) {
        SeekBar sb = new SeekBar(this);
        sb.setMax(max);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        parent.addView(sb, lp);
        return sb;
    }

    private LinearLayout.LayoutParams matchWrapWithBottom(int bottomPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = bottomPx;
        return lp;
    }

    private GradientDrawable roundRect(String colorHex, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor(colorHex));
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private abstract static class SimpleSeekListener implements SeekBar.OnSeekBarChangeListener {
        @Override
        public void onStartTrackingTouch(SeekBar seekBar) {
        }

        @Override
        public void onStopTrackingTouch(SeekBar seekBar) {
        }
    }
}
