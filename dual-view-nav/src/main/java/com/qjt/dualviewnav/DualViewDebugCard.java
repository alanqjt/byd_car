package com.qjt.dualviewnav;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Native-styled settings card injected into 910's built-in com.byd.lane.DebugSettingsPage.
 * Reuses 910's SkinLinearLayout, SkinTextView, SkinSeekBar, and DebugSettingsPage.applyToggle
 * so the card matches built-in debug cards identically in both day and night modes.
 */
final class DualViewDebugCard {
    static final String CARD_TAG = "dual_view_nav_card";
    private static final String LOG = "DualViewNav[DebugCard]: ";

    private static DualViewDebugCard sInstance;

    private final ClassLoader cl;
    private final Context context;
    private final View card;

    private final TextView btnMaster;
    private final TextView btnAutoNavi;
    private final TextView btnAllowCruise;
    private final TextView btnFloatingToggle;
    private final TextView btnRoundedFrame;
    private final TextView btnRightToolbar;

    private final TextView btnModeFollow;
    private final TextView btnModeOverview;
    private final TextView btnModeNorth;

    private final TextView ratioLabel;
    private final TextView btnRatio50;
    private final TextView btnRatio56;
    private final TextView btnRatio62;

    private final TextView zoomLabel;
    private final SeekBar zoomBar;
    private final TextView fpsLabel;
    private final SeekBar fpsBar;

    private final View[] detailRows;
    private boolean binding;

    private DualViewDebugCard(
            ClassLoader cl,
            Context context,
            View card,
            TextView btnMaster,
            TextView btnAutoNavi,
            TextView btnAllowCruise,
            TextView btnFloatingToggle,
            TextView btnRoundedFrame,
            TextView btnRightToolbar,
            TextView btnModeFollow,
            TextView btnModeOverview,
            TextView btnModeNorth,
            TextView ratioLabel,
            TextView btnRatio50,
            TextView btnRatio56,
            TextView btnRatio62,
            TextView zoomLabel,
            SeekBar zoomBar,
            TextView fpsLabel,
            SeekBar fpsBar,
            View[] detailRows) {
        this.cl = cl;
        this.context = context;
        this.card = card;
        this.btnMaster = btnMaster;
        this.btnAutoNavi = btnAutoNavi;
        this.btnAllowCruise = btnAllowCruise;
        this.btnFloatingToggle = btnFloatingToggle;
        this.btnRoundedFrame = btnRoundedFrame;
        this.btnRightToolbar = btnRightToolbar;
        this.btnModeFollow = btnModeFollow;
        this.btnModeOverview = btnModeOverview;
        this.btnModeNorth = btnModeNorth;
        this.ratioLabel = ratioLabel;
        this.btnRatio50 = btnRatio50;
        this.btnRatio56 = btnRatio56;
        this.btnRatio62 = btnRatio62;
        this.zoomLabel = zoomLabel;
        this.zoomBar = zoomBar;
        this.fpsLabel = fpsLabel;
        this.fpsBar = fpsBar;
        this.detailRows = detailRows;
    }

    static void installIntoOverlay(View overlay, ClassLoader cl) {
        if (overlay == null) {
            return;
        }
        View debugHost = overlay.findViewWithTag("debug_host");
        if (!(debugHost instanceof ViewGroup)) {
            return;
        }
        ViewGroup host = (ViewGroup) debugHost;
        if (host.findViewWithTag(CARD_TAG) != null) {
            refreshFromLiveConfig();
            return;
        }

        try {
            Context ctx = host.getContext();
            float density = ctx.getResources().getDisplayMetrics().density;
            int dp8 = Math.round(8f * density);
            int dp12 = Math.round(12f * density);
            int dp16 = Math.round(16f * density);
            int dp20 = Math.round(20f * density);
            int dp24 = Math.round(24f * density);
            int dp52 = Math.round(52f * density);
            int dp56 = Math.round(56f * density);

            LinearLayout card = newSkinLinearLayout(cl, ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp24, dp20, dp24, dp20);
            card.setTag(CARD_TAG);
            applySkinBackground(
                    card,
                    ctx,
                    "byd_custom_btn_checkbox1_checkbox1_day_bg_selector",
                    "byd_custom_btn_checkbox1_checkbox1_night_bg_selector");

            // Title & hint
            TextView title = newSkinTextView(cl, ctx, "中控双视图导航（by-可达鸭）", 20f);
            applySkinTextColor(title, ctx, "byd_setting_default_color_day", "byd_setting_default_color_night", 2131101510, 2131101511);
            card.addView(title);

            TextView hint = newSkinTextView(
                    cl,
                    ctx,
                    "左 3D 车道级 + 右 EX_2 2D 路线图（昼夜随车机；双击右屏切前路/全览，拖动黑缝调比例）",
                    15f);
            hint.setPadding(dp8, dp8, dp8, dp8);
            applySkinTextColor(
                    hint,
                    ctx,
                    "byd_setting_switch_secondary_text_color_day",
                    "byd_setting_switch_secondary_text_color_night",
                    2131101539,
                    2131101540);
            card.addView(hint);

            // Row 1: Master switch
            TextView btnMaster = newOptionButton(cl, ctx, "双视图导航：已开启");
            LinearLayout.LayoutParams masterLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp56);
            masterLp.topMargin = dp12;
            card.addView(btnMaster, masterLp);

            // Row 2: Auto navi + Allow cruise
            LinearLayout rowBehavior = newHorizontalRow(ctx, dp52, dp12);
            TextView btnAutoNavi = newOptionButton(cl, ctx, "导航自动分屏");
            TextView btnAllowCruise = newOptionButton(cl, ctx, "首页允许手动");
            addEqualButtons(rowBehavior, dp12, btnAutoNavi, btnAllowCruise);
            card.addView(rowBehavior);

            // Row 3: UI toggles (Floating toggle / Rounded card frame / Right toolbar)
            LinearLayout rowChrome = newHorizontalRow(ctx, dp52, dp12);
            TextView btnFloatingToggle = newOptionButton(cl, ctx, "悬浮开关");
            TextView btnRoundedFrame = newOptionButton(cl, ctx, "圆角双卡");
            TextView btnRightToolbar = newOptionButton(cl, ctx, "右屏工具栏");
            addEqualButtons(rowChrome, dp12, btnFloatingToggle, btnRoundedFrame, btnRightToolbar);
            card.addView(rowChrome);

            // Row 4: Right-pane mode (2D前路 / 全览 / 北上)
            LinearLayout rowMode = newHorizontalRow(ctx, dp52, dp12);
            TextView btnModeFollow = newOptionButton(cl, ctx, "2D前路");
            TextView btnModeOverview = newOptionButton(cl, ctx, "2D全览");
            TextView btnModeNorth = newOptionButton(cl, ctx, "2D北上");
            addEqualButtons(rowMode, dp12, btnModeFollow, btnModeOverview, btnModeNorth);
            card.addView(rowMode);

            // Row 5: Split ratio presets
            TextView ratioLabel = newSkinTextView(cl, ctx, "左屏占比 50% : 50%", 16f);
            ratioLabel.setPadding(0, dp16, 0, 0);
            applySkinTextColor(
                    ratioLabel,
                    ctx,
                    "byd_setting_switch_secondary_text_color_day",
                    "byd_setting_switch_secondary_text_color_night",
                    2131101539,
                    2131101540);
            card.addView(ratioLabel);

            LinearLayout rowRatio = newHorizontalRow(ctx, dp52, dp8);
            TextView btnRatio50 = newOptionButton(cl, ctx, "50 : 50");
            TextView btnRatio56 = newOptionButton(cl, ctx, "56 : 44");
            TextView btnRatio62 = newOptionButton(cl, ctx, "62 : 38");
            addEqualButtons(rowRatio, dp12, btnRatio50, btnRatio56, btnRatio62);
            card.addView(rowRatio);

            // Row 6: Right zoom SeekBar (11.0 .. 17.0, step 0.2 -> max 30)
            TextView zoomLabel = newSkinTextView(cl, ctx, "右屏2D缩放 13.8 级（越小视野越远）", 16f);
            zoomLabel.setPadding(0, dp16, 0, 0);
            applySkinTextColor(
                    zoomLabel,
                    ctx,
                    "byd_setting_switch_secondary_text_color_day",
                    "byd_setting_switch_secondary_text_color_night",
                    2131101539,
                    2131101540);
            card.addView(zoomLabel);

            SeekBar zoomBar = newSkinSeekBar(cl, ctx, 30, dp12, dp16);
            card.addView(zoomBar);

            // Row 7: Right FPS SeekBar (6 .. 30 -> max 24)
            TextView fpsLabel = newSkinTextView(cl, ctx, "右屏帧率上限 12 fps", 16f);
            fpsLabel.setPadding(0, dp8, 0, 0);
            applySkinTextColor(
                    fpsLabel,
                    ctx,
                    "byd_setting_switch_secondary_text_color_day",
                    "byd_setting_switch_secondary_text_color_night",
                    2131101539,
                    2131101540);
            card.addView(fpsLabel);

            SeekBar fpsBar = newSkinSeekBar(cl, ctx, 24, dp12, dp16);
            card.addView(fpsBar);

            View[] detailRows = new View[] {
                    rowBehavior, rowChrome, rowMode, ratioLabel, rowRatio,
                    zoomLabel, zoomBar, fpsLabel, fpsBar
            };

            DualViewDebugCard instance = new DualViewDebugCard(
                    cl, ctx, card,
                    btnMaster, btnAutoNavi, btnAllowCruise, btnFloatingToggle, btnRoundedFrame, btnRightToolbar,
                    btnModeFollow, btnModeOverview, btnModeNorth,
                    ratioLabel, btnRatio50, btnRatio56, btnRatio62,
                    zoomLabel, zoomBar, fpsLabel, fpsBar, detailRows);
            instance.wireListeners();
            sInstance = instance;

            // Insert at index 1 (immediately below the credit notice, right at the top of Debug panel).
            ViewGroup.MarginLayoutParams cardLp = new ViewGroup.MarginLayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.topMargin = dp16;
            int insertIdx = Math.min(1, host.getChildCount());
            host.addView(card, insertIdx, cardLp);

            instance.refresh(DualViewHook.getCurrentConfig(ctx));
            applyTheme(readNightMode(cl));
            XposedBridge.log(LOG + "injected DualViewDebugCard into DebugSettingsPage");
        } catch (Throwable error) {
            XposedBridge.log(LOG + "installIntoOverlay failed");
            XposedBridge.log(error);
        }
    }

    static void refreshFromLiveConfig() {
        DualViewDebugCard inst = sInstance;
        if (inst != null) {
            inst.refresh(DualViewHook.getCurrentConfig(inst.context));
        }
    }

    static void applyTheme(boolean isNight) {
        DualViewDebugCard inst = sInstance;
        if (inst == null || inst.card == null) {
            return;
        }
        try {
            inst.refresh(DualViewHook.getCurrentConfig(inst.context));
            Class<?> skinMgrCls = XposedHelpers.findClassIfExists("com.autonavi.skin.SkinManager", inst.cl);
            if (skinMgrCls != null) {
                Object mgr = XposedHelpers.callStaticMethod(skinMgrCls, "getInstance");
                if (mgr != null) {
                    XposedHelpers.callMethod(mgr, "updateView", inst.card, isNight, true);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    static void reset() {
        sInstance = null;
    }

    private void wireListeners() {
        btnMaster.setOnClickListener(v -> mutateConfig(cfg -> cfg.withEnabled(!cfg.enabled)));
        btnAutoNavi.setOnClickListener(v -> mutateConfig(cfg -> cfg.withAutoEnableOnNavi(!cfg.autoEnableOnNavi)));
        btnAllowCruise.setOnClickListener(v -> mutateConfig(cfg -> cfg.withAllowManualInCruise(!cfg.allowManualInCruise)));
        btnFloatingToggle.setOnClickListener(v -> mutateConfig(cfg -> cfg.withShowFloatingToggle(!cfg.showFloatingToggle)));
        btnRoundedFrame.setOnClickListener(v -> mutateConfig(cfg -> cfg.withRoundedCardFrame(!cfg.roundedCardFrame)));
        btnRightToolbar.setOnClickListener(v -> mutateConfig(cfg -> cfg.withShowRightToolbar(!cfg.showRightToolbar)));

        btnModeFollow.setOnClickListener(v -> mutateConfig(cfg -> cfg.withRightMode(DualViewConfig.MODE_2D_FOLLOW)));
        btnModeOverview.setOnClickListener(v -> mutateConfig(cfg -> cfg.withRightMode(DualViewConfig.MODE_OVERVIEW)));
        btnModeNorth.setOnClickListener(v -> mutateConfig(cfg -> cfg.withRightMode(DualViewConfig.MODE_2D_NORTH)));

        btnRatio50.setOnClickListener(v -> mutateConfig(cfg -> cfg.withSplitRatio(0.50f)));
        btnRatio56.setOnClickListener(v -> mutateConfig(cfg -> cfg.withSplitRatio(0.56f)));
        btnRatio62.setOnClickListener(v -> mutateConfig(cfg -> cfg.withSplitRatio(0.62f)));

        zoomBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (binding || !fromUser) {
                    return;
                }
                float zoom = 11.0f + progress * 0.2f;
                mutateConfig(cfg -> cfg.withRightZoomLevel(zoom));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        fpsBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (binding || !fromUser) {
                    return;
                }
                int fps = 6 + progress;
                mutateConfig(cfg -> cfg.withRightFps(fps));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
    }

    private interface ConfigMutator {
        DualViewConfig apply(DualViewConfig current);
    }

    private void mutateConfig(ConfigMutator mutator) {
        DualViewConfig current = DualViewHook.getCurrentConfig(context);
        DualViewConfig updated = mutator.apply(current);
        DualViewConfigStore.saveFullInTargetApp(context, updated);
        DualViewHook.onInMapConfigChanged(updated);
        refresh(updated);
    }

    private void refresh(DualViewConfig cfg) {
        if (cfg == null) {
            return;
        }
        binding = true;
        try {
            btnMaster.setText(cfg.enabled ? "双视图导航：已开启" : "双视图导航：已关闭");
            styleToggleButton(btnMaster, cfg.enabled);

            styleToggleButton(btnAutoNavi, cfg.autoEnableOnNavi);
            styleToggleButton(btnAllowCruise, cfg.allowManualInCruise);
            styleToggleButton(btnFloatingToggle, cfg.showFloatingToggle);
            styleToggleButton(btnRoundedFrame, cfg.roundedCardFrame);
            styleToggleButton(btnRightToolbar, cfg.showRightToolbar);

            styleToggleButton(btnModeFollow, cfg.rightMode == DualViewConfig.MODE_2D_FOLLOW);
            styleToggleButton(btnModeOverview, cfg.rightMode == DualViewConfig.MODE_OVERVIEW);
            styleToggleButton(btnModeNorth, cfg.rightMode == DualViewConfig.MODE_2D_NORTH);

            int leftPct = Math.round(cfg.splitRatio * 100f);
            ratioLabel.setText("左屏占比 " + leftPct + "% : " + (100 - leftPct) + "%");
            styleToggleButton(btnRatio50, Math.abs(leftPct - 50) <= 2);
            styleToggleButton(btnRatio56, Math.abs(leftPct - 56) <= 2);
            styleToggleButton(btnRatio62, Math.abs(leftPct - 62) <= 2);

            int zoomStep = DualViewConfig.clampInt(Math.round((cfg.rightZoomLevel - 11.0f) * 5f), 0, 30);
            zoomBar.setProgress(zoomStep);
            zoomLabel.setText(String.format(Locale.US, "右屏2D缩放 %.1f 级（越小视野越远）", cfg.rightZoomLevel));

            int fpsStep = DualViewConfig.clampInt(cfg.rightFps - 6, 0, 24);
            fpsBar.setProgress(fpsStep);
            fpsLabel.setText("右屏帧率上限 " + cfg.rightFps + " fps");

            float detailAlpha = cfg.enabled ? 1.0f : 0.4f;
            for (View row : detailRows) {
                setSubtreeEnabled(row, cfg.enabled, detailAlpha);
            }
        } finally {
            binding = false;
        }
    }

    private void styleToggleButton(TextView view, boolean selected) {
        view.setSelected(selected);
        try {
            Class<?> debugPageCls = XposedHelpers.findClassIfExists("com.byd.lane.DebugSettingsPage", cl);
            if (debugPageCls != null) {
                XposedHelpers.callStaticMethod(debugPageCls, "applyToggle", view, selected);
                return;
            }
        } catch (Throwable ignored) {
        }
        view.setBackgroundColor(selected ? Color.parseColor("#1D6BFF") : Color.parseColor("#2A3647"));
        view.setTextColor(selected ? Color.WHITE : Color.parseColor("#CBD5E1"));
    }

    private static void setSubtreeEnabled(View view, boolean enabled, float alpha) {
        if (view == null) {
            return;
        }
        view.setEnabled(enabled);
        view.setAlpha(alpha);
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View child = vg.getChildAt(i);
                child.setEnabled(enabled);
            }
        }
    }

    private static LinearLayout newSkinLinearLayout(ClassLoader cl, Context ctx) {
        try {
            Class<?> cls = XposedHelpers.findClassIfExists("com.autonavi.skin.view.SkinLinearLayout", cl);
            if (cls != null) {
                return (LinearLayout) XposedHelpers.newInstance(cls, ctx);
            }
        } catch (Throwable ignored) {
        }
        return new LinearLayout(ctx);
    }

    private static TextView newSkinTextView(ClassLoader cl, Context ctx, String text, float textSizeSp) {
        TextView tv;
        try {
            Class<?> cls = XposedHelpers.findClassIfExists("com.autonavi.skin.view.SkinTextView", cl);
            tv = cls != null ? (TextView) XposedHelpers.newInstance(cls, ctx) : new TextView(ctx);
        } catch (Throwable ignored) {
            tv = new TextView(ctx);
        }
        tv.setText(text);
        tv.setTextSize(textSizeSp);
        return tv;
    }

    private static TextView newOptionButton(ClassLoader cl, Context ctx, String text) {
        TextView tv = newSkinTextView(cl, ctx, text, 17f);
        tv.setGravity(Gravity.CENTER);
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    private static SeekBar newSkinSeekBar(ClassLoader cl, Context ctx, int max, int topMargin, int pad) {
        SeekBar sb;
        try {
            Class<?> cls = XposedHelpers.findClassIfExists("com.autonavi.skin.view.SkinSeekBar", cl);
            sb = cls != null ? (SeekBar) XposedHelpers.newInstance(cls, ctx) : new SeekBar(ctx);
        } catch (Throwable ignored) {
            sb = new SeekBar(ctx);
        }
        sb.setMax(max);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMargin;
        sb.setLayoutParams(lp);
        sb.setPadding(pad, pad, pad, pad);
        return sb;
    }

    private static LinearLayout newHorizontalRow(Context ctx, int heightPx, int topMarginPx) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, heightPx);
        lp.topMargin = topMarginPx;
        row.setLayoutParams(lp);
        return row;
    }

    private static void addEqualButtons(LinearLayout row, int gapPx, TextView... buttons) {
        for (int i = 0; i < buttons.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1.0f);
            if (i < buttons.length - 1) {
                lp.rightMargin = gapPx;
            }
            row.addView(buttons[i], lp);
        }
    }

    private static void applySkinBackground(View view, Context ctx, String dayName, String nightName) {
        int dayId = ctx.getResources().getIdentifier(dayName, "drawable", ctx.getPackageName());
        int nightId = ctx.getResources().getIdentifier(nightName, "drawable", ctx.getPackageName());
        if (dayId != 0 && nightId != 0) {
            try {
                XposedHelpers.callMethod(view, "setBackground", dayId, nightId);
                return;
            } catch (Throwable ignored) {
            }
        }
        view.setBackgroundColor(Color.parseColor("#221E293B"));
    }

    private static void applySkinTextColor(
            TextView tv, Context ctx, String dayName, String nightName, int fallbackDayId, int fallbackNightId) {
        int dayId = ctx.getResources().getIdentifier(dayName, "color", ctx.getPackageName());
        int nightId = ctx.getResources().getIdentifier(nightName, "color", ctx.getPackageName());
        if (dayId == 0) {
            dayId = fallbackDayId;
        }
        if (nightId == 0) {
            nightId = fallbackNightId;
        }
        try {
            XposedHelpers.callMethod(tv, "setTextColor", dayId, nightId);
        } catch (Throwable ignored) {
            tv.setTextColor(Color.WHITE);
        }
    }

    private static boolean readNightMode(ClassLoader cl) {
        try {
            Class<?> nightCls = XposedHelpers.findClassIfExists("com.autonavi.skin.NightModeGlobal", cl);
            if (nightCls != null) {
                return (Boolean) XposedHelpers.callStaticMethod(nightCls, "isNightMode");
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
