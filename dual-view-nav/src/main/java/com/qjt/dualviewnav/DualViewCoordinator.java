package com.qjt.dualviewnav;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Coordinates the split layout inside com.byd.automap.activity.MainActivity:
 * - Left pane: original MAIN glMapSurface (3D lane-level navigation, non-multi-window)
 * - Right pane: independent EX_2 MapSurfaceView (2D lookahead / full-route overview)
 * - Draggable center divider with live ghost preview (avoids EGL resize thrashing mid-drag)
 * - Compact day/night themed pills for toggle, right-pane mode cycling, recenter, and zoom
 */
final class DualViewCoordinator implements SecondaryMapEngine.Listener {
    private static final String LOG = "DualViewNav[Coord]: ";
    private static final int CARD_SEAM_DP = 4;
    private static final int FLAT_DIVIDER_DP = 2;
    private static final int DIVIDER_HIT_DP = 20;

    private final Activity activity;
    private final ClassLoader cl;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final SecondaryMapEngine secondaryEngine;

    private FrameLayout rootContainer;
    private SurfaceView mainMapSurface;
    private FrameLayout rightMapContainer;
    private DualCardMaskView cardMaskView;
    private FrameLayout overlayHost;
    private View dividerLine;
    private View dividerTouchZone;
    private View dragGhostLine;

    private View hiddenEagleEyeView;
    private int savedEagleEyeVisibility = View.VISIBLE;

    private TextView btnToggleDual;
    private LinearLayout rightControlsBar;
    private TextView btnRightMode;
    private TextView btnRecenter;
    private TextView btnZoomIn;
    private TextView btnZoomOut;

    private BroadcastReceiver configReceiver;
    private View.OnLayoutChangeListener rootLayoutListener;
    private DualViewConfig config;
    private Boolean manualOverride = null;
    private boolean lastInNavi;
    private boolean dualActive;
    private int currentLeftWidth;
    private int currentTotalWidth;
    private int currentTotalHeight;
    private boolean lastNight;
    private boolean destroyed;

    private final Runnable refreshStateTask = this::evaluateAndApplyState;

    DualViewCoordinator(Activity activity, ClassLoader cl) {
        this.activity = activity;
        this.cl = cl;
        this.config = DualViewConfigStore.loadInTargetApp(activity);
        this.secondaryEngine = new SecondaryMapEngine(activity, cl, this);
        registerConfigReceiver();
    }

    boolean isDualActive() {
        return dualActive;
    }

    int getCurrentLeftWidth() {
        return currentLeftWidth;
    }

    int getCurrentTotalHeight() {
        return currentTotalHeight;
    }

    DualViewConfig getCurrentConfig() {
        return config != null ? config : DualViewConfig.defaults();
    }

    void applyConfigLive(DualViewConfig newConfig) {
        if (destroyed || newConfig == null) {
            return;
        }
        config = newConfig;
        manualOverride = null;
        secondaryEngine.updateConfig(config);
        scheduleEvaluate(50L);
    }

    void onMapReady() {
        if (destroyed) {
            return;
        }
        resolveMainViews();
        ensureOverlayViews();
        scheduleEvaluate(200L);
    }

    void onResume() {
        if (destroyed) {
            return;
        }
        config = DualViewConfigStore.loadInTargetApp(activity);
        resolveMainViews();
        ensureOverlayViews();
        if (dualActive) {
            secondaryEngine.resumeRendering();
        }
        scheduleEvaluate(120L);
    }

    void onStop() {
        if (destroyed) {
            return;
        }
        secondaryEngine.pauseRendering();
    }

    void onConfigurationOrLayoutChanged() {
        if (destroyed) {
            return;
        }
        scheduleEvaluate(150L);
    }

    void onFragmentStateChanged() {
        if (destroyed) {
            return;
        }
        scheduleEvaluate(80L);
    }

    void onDayNightChanged(boolean isNight) {
        if (destroyed) {
            return;
        }
        lastNight = isNight;
        secondaryEngine.onDayNightChanged(isNight);
        applyThemeToChrome(isNight);
    }

    void onDestroy() {
        destroyed = true;
        mainHandler.removeCallbacksAndMessages(null);
        unregisterConfigReceiver();
        restoreSingleViewLayout();
        secondaryEngine.destroy();
        removeInjectedViews();
        dualActive = false;
    }

    @Override
    public void onNaviStateChanged(boolean inNavi) {
        if (!inNavi) {
            // Reset manual override when navigation stops so next trip respects autoEnableOnNavi.
            manualOverride = null;
        }
        scheduleEvaluate(120L);
    }

    @Override
    public void onUserInteractionChanged(boolean userExploring) {
        mainHandler.post(this::refreshControlLabels);
    }

    @Override
    public void onModeChangedByGesture(int newMode) {
        mainHandler.post(() -> {
            config = config.withRightMode(newMode);
            DualViewConfigStore.saveFullInTargetApp(activity, config);
            refreshControlLabels();
        });
    }

    private void scheduleEvaluate(long delayMs) {
        mainHandler.removeCallbacks(refreshStateTask);
        mainHandler.postDelayed(refreshStateTask, delayMs);
    }

    private void resolveMainViews() {
        if (rootContainer == null) {
            try {
                Object fieldVal = XposedHelpers.getObjectField(activity, "amapFragmentContainer");
                if (fieldVal instanceof FrameLayout) {
                    rootContainer = (FrameLayout) fieldVal;
                }
            } catch (Throwable ignored) {
            }
        }
        if (rootContainer == null) {
            int resId = activity.getResources().getIdentifier(
                    "activity_main", "id", activity.getPackageName());
            if (resId != 0) {
                View v = activity.findViewById(resId);
                if (v instanceof FrameLayout) {
                    rootContainer = (FrameLayout) v;
                }
            }
        }
        if (rootContainer != null && rootLayoutListener == null) {
            rootLayoutListener = (v, l, t, r, b, ol, ot, or, ob) -> {
                if ((r - l) != (or - ol) || (b - t) != (ob - ot)) {
                    scheduleEvaluate(120L);
                }
            };
            rootContainer.addOnLayoutChangeListener(rootLayoutListener);
        }
        try {
            Object surf = XposedHelpers.getObjectField(activity, "glMapSurface");
            if (surf instanceof SurfaceView) {
                mainMapSurface = (SurfaceView) surf;
            }
        } catch (Throwable ignored) {
        }
    }

    private void ensureOverlayViews() {
        if (rootContainer == null) {
            return;
        }
        if (rightMapContainer == null) {
            rightMapContainer = new FrameLayout(activity);
            rightMapContainer.setVisibility(View.GONE);
            int insertIdx = findMapInsertIndex();
            rootContainer.addView(rightMapContainer, insertIdx, new FrameLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START | Gravity.TOP));
        }

        if (cardMaskView == null) {
            cardMaskView = new DualCardMaskView(activity);
            cardMaskView.setVisibility(View.GONE);
            int maskIdx = rootContainer.indexOfChild(rightMapContainer) + 1;
            rootContainer.addView(cardMaskView, maskIdx, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        if (overlayHost == null) {
            overlayHost = new FrameLayout(activity);
            overlayHost.setClipChildren(false);
            overlayHost.setClipToPadding(false);
            rootContainer.addView(overlayHost, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            buildDividerViews();
            buildControlPills();
            applyThemeToChrome(secondaryEngine.readMainNightMode());
        }
    }

    private int findMapInsertIndex() {
        if (rootContainer == null) {
            return 0;
        }
        if (mainMapSurface != null) {
            int idx = rootContainer.indexOfChild(mainMapSurface);
            if (idx >= 0) {
                return idx + 1;
            }
        }
        return Math.min(1, rootContainer.getChildCount());
    }

    private void buildDividerViews() {
        dividerLine = new View(activity);
        dividerLine.setVisibility(View.GONE);
        overlayHost.addView(dividerLine, new FrameLayout.LayoutParams(
                dp(FLAT_DIVIDER_DP), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START | Gravity.TOP));

        // Clean invisible seam drag zone (matches official iPhone Duo zero-clutter aesthetic;
        // dragging still resizes split ratio with a live frosted ghost preview line).
        dividerTouchZone = new View(activity);
        dividerTouchZone.setVisibility(View.GONE);
        dividerTouchZone.setOnTouchListener(new DividerDragListener());
        overlayHost.addView(dividerTouchZone, new FrameLayout.LayoutParams(
                dp(DIVIDER_HIT_DP), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START | Gravity.TOP));

        dragGhostLine = new View(activity);
        dragGhostLine.setBackgroundColor(Color.parseColor("#E638BDF8"));
        dragGhostLine.setVisibility(View.GONE);
        overlayHost.addView(dragGhostLine, new FrameLayout.LayoutParams(
                dp(3), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START | Gravity.TOP));
    }

    private void buildControlPills() {
        // Floating frosted single/dual toggle pill (tap = toggle single/dual; long-press = cycle right mode; drag = move).
        btnToggleDual = createPillTextView("双视");
        btnToggleDual.setVisibility(View.GONE);
        btnToggleDual.setOnTouchListener(new FloatingPillTouchListener(
                () -> {
                    manualOverride = !dualActive;
                    evaluateAndApplyState();
                },
                () -> {
                    if (dualActive) {
                        secondaryEngine.cycleMode();
                        config = config.withRightMode(secondaryEngine.getCurrentMode());
                        DualViewConfigStore.saveFullInTargetApp(activity, config);
                        refreshControlLabels();
                    }
                }));
        FrameLayout.LayoutParams toggleLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        toggleLp.topMargin = dp(16);
        overlayHost.addView(btnToggleDual, toggleLp);

        // Right-pane tactical toolbar (top-left inside the right pane, away from right-edge native buttons).
        rightControlsBar = new LinearLayout(activity);
        rightControlsBar.setOrientation(LinearLayout.HORIZONTAL);
        rightControlsBar.setGravity(Gravity.CENTER_VERTICAL);
        rightControlsBar.setVisibility(View.GONE);

        btnRightMode = createPillTextView(DualViewConfig.rightModeLabel(config.rightMode));
        btnRightMode.setOnClickListener(v -> {
            secondaryEngine.cycleMode();
            config = config.withRightMode(secondaryEngine.getCurrentMode());
            DualViewConfigStore.saveFullInTargetApp(activity, config);
            refreshControlLabels();
        });
        rightControlsBar.addView(btnRightMode, pillLp(0));

        btnZoomIn = createPillTextView("+");
        btnZoomIn.setOnClickListener(v -> {
            secondaryEngine.zoomBy(1.0f);
            config = config.withRightZoomLevel(secondaryEngine.getCurrentZoom());
            DualViewConfigStore.saveFullInTargetApp(activity, config);
        });
        rightControlsBar.addView(btnZoomIn, pillLp(dp(6)));

        btnZoomOut = createPillTextView("−");
        btnZoomOut.setOnClickListener(v -> {
            secondaryEngine.zoomBy(-1.0f);
            config = config.withRightZoomLevel(secondaryEngine.getCurrentZoom());
            DualViewConfigStore.saveFullInTargetApp(activity, config);
        });
        rightControlsBar.addView(btnZoomOut, pillLp(dp(6)));

        btnRecenter = createPillTextView("回位");
        btnRecenter.setVisibility(View.GONE);
        btnRecenter.setOnClickListener(v -> secondaryEngine.recenterNow());
        rightControlsBar.addView(btnRecenter, pillLp(dp(6)));

        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.TOP);
        barLp.topMargin = dp(18);
        overlayHost.addView(rightControlsBar, barLp);
    }

    private TextView createPillTextView(String label) {
        TextView tv = new TextView(activity);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(13), dp(5), dp(13), dp(5));
        tv.setMinWidth(dp(36));
        tv.setMinHeight(dp(34));
        tv.setElevation(dp(4));
        return tv;
    }

    private LinearLayout.LayoutParams pillLp(int leftMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
        lp.leftMargin = leftMargin;
        return lp;
    }

    private void evaluateAndApplyState() {
        if (destroyed || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        resolveMainViews();
        if (rootContainer == null || mainMapSurface == null) {
            return;
        }
        ensureOverlayViews();

        int totalW = rootContainer.getWidth();
        int totalH = rootContainer.getHeight();
        if (totalW <= 0 || totalH <= 0) {
            totalW = activity.getResources().getDisplayMetrics().widthPixels;
            totalH = activity.getResources().getDisplayMetrics().heightPixels;
        }

        boolean isMultiWindow = isActivityMultiWindow();
        boolean phudConflict = secondaryEngine.hasExternalPhudConflict();
        boolean wideEnough = DualViewLayoutMath.isLandscapeWideEnough(totalW, totalH);
        int fragmentKind = detectTopFragmentKind();
        boolean naviActive = secondaryEngine.isNaviActive();
        boolean effectiveInNavi = (fragmentKind == DualViewLayoutMath.FRAGMENT_NAVI)
                || (fragmentKind == DualViewLayoutMath.FRAGMENT_UNKNOWN && naviActive);
        if (effectiveInNavi != lastInNavi) {
            lastInNavi = effectiveInNavi;
            manualOverride = null;
        }

        DualViewLayoutMath.DisplayDecision decision = DualViewLayoutMath.decideDisplay(
                config,
                fragmentKind,
                naviActive,
                isMultiWindow,
                phudConflict,
                wideEnough,
                manualOverride);

        if (btnToggleDual != null) {
            btnToggleDual.setVisibility(decision.showTogglePill ? View.VISIBLE : View.GONE);
        }

        if (decision.showDual) {
            applyDualViewLayout(totalW, totalH);
        } else {
            collapseToSingleView();
        }
        refreshControlLabels();
        lastNight = secondaryEngine.readMainNightMode();
        applyThemeToChrome(lastNight);
    }

    private void applyDualViewLayout(int totalW, int totalH) {
        int seamPx = dp(config.roundedCardFrame ? CARD_SEAM_DP : FLAT_DIVIDER_DP);
        DualViewLayoutMath.SplitBounds bounds = DualViewLayoutMath.computeSplitBounds(
                totalW, totalH, config.splitRatio, seamPx);
        if (!bounds.valid) {
            collapseToSingleView();
            return;
        }

        boolean sizeChanged = !dualActive
                || currentLeftWidth != bounds.leftWidth
                || currentTotalWidth != bounds.totalWidth
                || currentTotalHeight != bounds.totalHeight;

        currentLeftWidth = bounds.leftWidth;
        currentTotalWidth = bounds.totalWidth;
        currentTotalHeight = bounds.totalHeight;
        dualActive = true;

        if (sizeChanged) {
            applySurfaceBounds(mainMapSurface, 0, bounds.leftWidth, bounds.totalHeight);
            applyContainerBounds(rightMapContainer, bounds.rightLeft, bounds.rightWidth, bounds.totalHeight);
            rightMapContainer.setVisibility(View.VISIBLE);

            positionDividerAndBars(bounds);

            if (!secondaryEngine.attachTo(rightMapContainer, bounds.rightWidth, bounds.totalHeight, config)) {
                collapseToSingleView();
                return;
            }
            applyLeftLaneLogicRects(bounds.leftWidth, bounds.totalHeight);
            reapplyMainProjection(true);
            XposedBridge.log(LOG + "dual-view active: left=" + bounds.leftWidth
                    + " right=" + bounds.rightWidth + " total=" + bounds.totalWidth + "x" + bounds.totalHeight);
        } else {
            rightMapContainer.setVisibility(View.VISIBLE);
            positionDividerAndBars(bounds);
            secondaryEngine.updateConfig(config);
            secondaryEngine.resumeRendering();
        }
        suppressNativeMiniEagleEye(true);
    }

    private void collapseToSingleView() {
        boolean wasActive = dualActive;
        dualActive = false;
        currentLeftWidth = 0;

        if (cardMaskView != null) {
            cardMaskView.setVisibility(View.GONE);
        }
        if (dividerLine != null) {
            dividerLine.setVisibility(View.GONE);
        }
        if (dividerTouchZone != null) {
            dividerTouchZone.setVisibility(View.GONE);
        }
        if (dragGhostLine != null) {
            dragGhostLine.setVisibility(View.GONE);
        }
        if (rightControlsBar != null) {
            rightControlsBar.setVisibility(View.GONE);
        }
        if (rightMapContainer != null) {
            rightMapContainer.setVisibility(View.GONE);
        }
        secondaryEngine.pauseRendering();
        suppressNativeMiniEagleEye(false);

        if (wasActive) {
            restoreSingleViewLayout();
            restoreFullScreenLaneRects();
            reapplyMainProjection(false);
            XposedBridge.log(LOG + "collapsed to single-view full screen");
        }
    }

    private void restoreSingleViewLayout() {
        if (mainMapSurface == null) {
            return;
        }
        ViewGroup.LayoutParams raw = mainMapSurface.getLayoutParams();
        FrameLayout.LayoutParams lp = raw instanceof FrameLayout.LayoutParams
                ? (FrameLayout.LayoutParams) raw
                : new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        if (lp.width != ViewGroup.LayoutParams.MATCH_PARENT
                || lp.height != ViewGroup.LayoutParams.MATCH_PARENT
                || lp.leftMargin != 0) {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.leftMargin = 0;
            lp.gravity = Gravity.START | Gravity.TOP;
            mainMapSurface.setLayoutParams(lp);
        }
    }

    private void applySurfaceBounds(SurfaceView view, int leftMargin, int width, int height) {
        if (view == null) {
            return;
        }
        ViewGroup.LayoutParams raw = view.getLayoutParams();
        FrameLayout.LayoutParams lp = raw instanceof FrameLayout.LayoutParams
                ? (FrameLayout.LayoutParams) raw
                : new FrameLayout.LayoutParams(width, height, Gravity.START | Gravity.TOP);
        if (lp.width != width || lp.height != height || lp.leftMargin != leftMargin) {
            lp.width = width;
            lp.height = height;
            lp.leftMargin = leftMargin;
            lp.gravity = Gravity.START | Gravity.TOP;
            view.setLayoutParams(lp);
        }
    }

    private void applyContainerBounds(FrameLayout container, int leftMargin, int width, int height) {
        if (container == null) {
            return;
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) container.getLayoutParams();
        if (lp == null) {
            lp = new FrameLayout.LayoutParams(width, height, Gravity.START | Gravity.TOP);
        }
        if (lp.width != width || lp.height != height || lp.leftMargin != leftMargin) {
            lp.width = width;
            lp.height = height;
            lp.leftMargin = leftMargin;
            lp.gravity = Gravity.START | Gravity.TOP;
            container.setLayoutParams(lp);
        }
    }

    private void positionDividerAndBars(DualViewLayoutMath.SplitBounds bounds) {
        if (cardMaskView != null) {
            if (config.roundedCardFrame) {
                cardMaskView.updateGeometry(bounds.leftWidth, bounds.rightLeft, bounds.rightWidth);
                cardMaskView.setVisibility(View.VISIBLE);
            } else {
                cardMaskView.setVisibility(View.GONE);
            }
        }
        if (dividerLine != null) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dividerLine.getLayoutParams();
            lp.leftMargin = bounds.dividerLeft;
            lp.width = bounds.dividerWidth;
            dividerLine.setLayoutParams(lp);
            dividerLine.setVisibility(config.roundedCardFrame ? View.GONE : View.VISIBLE);
        }
        if (dividerTouchZone != null) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dividerTouchZone.getLayoutParams();
            lp.leftMargin = Math.max(0, bounds.dividerLeft - dp(DIVIDER_HIT_DP) / 2);
            dividerTouchZone.setLayoutParams(lp);
            dividerTouchZone.setVisibility(View.VISIBLE);
        }
        if (rightControlsBar != null) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rightControlsBar.getLayoutParams();
            lp.leftMargin = bounds.rightLeft + dp(14);
            rightControlsBar.setLayoutParams(lp);
        }
    }

    /**
     * Hides 910's redundant corner mini eagle-eye (siv_eagle_eye_map) while the right half-screen
     * displays the full 2D SD route map, preserving the native far-right TMC lightbar (tbv_traffic_bar).
     */
    private void suppressNativeMiniEagleEye(boolean hide) {
        try {
            if (hide) {
                int resId = activity.getResources().getIdentifier(
                        "siv_eagle_eye_map", "id", activity.getPackageName());
                if (resId == 0) {
                    return;
                }
                View eagle = activity.findViewById(resId);
                if (eagle != null && eagle.getVisibility() == View.VISIBLE) {
                    hiddenEagleEyeView = eagle;
                    savedEagleEyeVisibility = View.VISIBLE;
                    eagle.setVisibility(View.INVISIBLE);
                }
            } else if (hiddenEagleEyeView != null) {
                hiddenEagleEyeView.setVisibility(savedEagleEyeVisibility);
                hiddenEagleEyeView = null;
            }
        } catch (Throwable ignored) {
        }
    }

    void applyLeftLaneLogicRects(int leftWidth, int totalHeight) {
        if (leftWidth <= 0 || totalHeight <= 0) {
            return;
        }
        try {
            Class<?> serviceMgrCls = XposedHelpers.findClass(
                    "com.autonavi.gbl.servicemanager.ServiceMgr", cl);
            Object mgr = XposedHelpers.callStaticMethod(serviceMgrCls, "getServiceMgrInstance");
            Object laneService = mgr != null ? XposedHelpers.callMethod(mgr, "getBLService", 26) : null;
            Object laneRender = laneService != null
                    ? XposedHelpers.callMethod(laneService, "getLaneRenderService", 0)
                    : null;
            if (laneRender == null) {
                return;
            }
            DualViewLayoutMath.LaneRects rects = DualViewLayoutMath.computeLeftPaneLaneRects(
                    leftWidth, totalHeight);
            Class<?> rectCls = XposedHelpers.findClass("com.autonavi.gbl.lane.model.LaneViewRect", cl);
            Object normalRect = XposedHelpers.newInstance(
                    rectCls, 0, rects.normalX, rects.normalY, rects.normalW, rects.normalH);
            Object safeRect = XposedHelpers.newInstance(
                    rectCls, 1, rects.safeX, rects.safeY, rects.safeW, rects.safeH);
            XposedHelpers.callMethod(laneRender, "setLaneLogicViewRect", normalRect);
            XposedHelpers.callMethod(laneRender, "setLaneLogicViewRect", safeRect);
        } catch (Throwable error) {
            XposedBridge.log(LOG + "applyLeftLaneLogicRects skipped: " + error.getMessage());
        }
    }

    private void restoreFullScreenLaneRects() {
        try {
            int fullW = activity.getResources().getDisplayMetrics().widthPixels;
            int fullH = activity.getResources().getDisplayMetrics().heightPixels;
            if (fullW > 0 && fullH > 0) {
                applyLeftLaneLogicRects(fullW, fullH);
            }
        } catch (Throwable ignored) {
        }
    }

    private void reapplyMainProjection(boolean dual) {
        try {
            Class<?> mapCtrlCls = XposedHelpers.findClass("com.autosdk.bussiness.map.MapController", cl);
            Object mapCtrl = XposedHelpers.callStaticMethod(mapCtrlCls, "getInstance");
            if (mapCtrl == null) {
                return;
            }
            float x = dual ? DualViewLayoutMath.DUAL_LEFT_PROJECTION_X : 0.56f;
            float y = DualViewLayoutMath.DUAL_LEFT_PROJECTION_Y;
            XposedHelpers.callMethod(mapCtrl, "setMapProjectionCenter", 1, x, y);
            XposedHelpers.callMethod(mapCtrl, "refresh", 1);
        } catch (Throwable ignored) {
        }
    }

    private void refreshControlLabels() {
        if (btnToggleDual != null) {
            btnToggleDual.setText(dualActive ? "单屏" : "双视");
        }
        boolean showToolbar = dualActive && config != null && config.showRightToolbar;
        boolean showRecenter = dualActive && secondaryEngine.isUserExploring();
        if (btnRightMode != null) {
            btnRightMode.setText(DualViewConfig.rightModeLabel(secondaryEngine.getCurrentMode()));
            btnRightMode.setVisibility(showToolbar ? View.VISIBLE : View.GONE);
        }
        if (btnZoomIn != null) {
            btnZoomIn.setVisibility(showToolbar ? View.VISIBLE : View.GONE);
        }
        if (btnZoomOut != null) {
            btnZoomOut.setVisibility(showToolbar ? View.VISIBLE : View.GONE);
        }
        if (btnRecenter != null) {
            btnRecenter.setVisibility(showRecenter ? View.VISIBLE : View.GONE);
        }
        if (rightControlsBar != null) {
            rightControlsBar.setVisibility((showToolbar || showRecenter) ? View.VISIBLE : View.GONE);
        }
    }

    private void applyThemeToChrome(boolean isNight) {
        int pillBg = isNight ? Color.parseColor("#C8141D2B") : Color.parseColor("#E6FFFFFF");
        int pillStroke = isNight ? Color.parseColor("#4D94A3B8") : Color.parseColor("#331E293B");
        int textColor = isNight ? Color.parseColor("#F1F5F9") : Color.parseColor("#0F172A");
        int accentBg = Color.parseColor("#E62563EB");

        stylePill(btnToggleDual, dualActive ? accentBg : pillBg, pillStroke,
                dualActive ? Color.WHITE : textColor);
        stylePill(btnRightMode, pillBg, pillStroke, textColor);
        stylePill(btnZoomIn, pillBg, pillStroke, textColor);
        stylePill(btnZoomOut, pillBg, pillStroke, textColor);
        stylePill(btnRecenter, accentBg, pillStroke, Color.WHITE);

        if (cardMaskView != null) {
            cardMaskView.applyTheme(isNight);
        }
        if (dividerLine != null) {
            dividerLine.setBackgroundColor(isNight
                    ? Color.parseColor("#CC0B0F17")
                    : Color.parseColor("#AA94A3B8"));
        }
    }

    private void stylePill(TextView tv, int bgColor, int strokeColor, int textColor) {
        if (tv == null) {
            return;
        }
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), strokeColor);
        tv.setBackground(bg);
        tv.setTextColor(textColor);
    }

    private int detectTopFragmentKind() {
        try {
            Class<?> d1Cls = XposedHelpers.findClass("k.e.d.r0.d1", cl);
            Object topFragment = XposedHelpers.callStaticMethod(d1Cls, "n");
            if (topFragment != null) {
                return DualViewLayoutMath.classifyFragmentName(topFragment.getClass().getName());
            }
        } catch (Throwable ignored) {
        }
        return DualViewLayoutMath.FRAGMENT_UNKNOWN;
    }

    private boolean isActivityMultiWindow() {
        try {
            return activity.isInMultiWindowMode();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void removeInjectedViews() {
        try {
            if (rootContainer != null) {
                if (rootLayoutListener != null) {
                    rootContainer.removeOnLayoutChangeListener(rootLayoutListener);
                    rootLayoutListener = null;
                }
                if (rightMapContainer != null) {
                    rootContainer.removeView(rightMapContainer);
                }
                if (cardMaskView != null) {
                    rootContainer.removeView(cardMaskView);
                }
                if (overlayHost != null) {
                    rootContainer.removeView(overlayHost);
                }
            }
        } catch (Throwable ignored) {
        }
        rightMapContainer = null;
        cardMaskView = null;
        overlayHost = null;
        hiddenEagleEyeView = null;
        dividerLine = null;
        dividerTouchZone = null;
        dragGhostLine = null;
        btnToggleDual = null;
        rightControlsBar = null;
    }

    private void registerConfigReceiver() {
        if (configReceiver != null) {
            return;
        }
        configReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || !DualViewConfig.ACTION_CONFIG_CHANGED.equals(intent.getAction())) {
                    return;
                }
                String payload = intent.getStringExtra(DualViewConfig.EXTRA_CONFIG_PAYLOAD);
                if (payload != null) {
                    DualViewConfigStore.applyBroadcastPayloadInTarget(activity, payload);
                    config = DualViewConfig.deserialize(payload);
                    manualOverride = null;
                    secondaryEngine.updateConfig(config);
                    scheduleEvaluate(50L);
                }
            }
        };
        IntentFilter filter = new IntentFilter(DualViewConfig.ACTION_CONFIG_CHANGED);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                activity.registerReceiver(configReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                activity.registerReceiver(configReceiver, filter);
            }
        } catch (Throwable error) {
            XposedBridge.log(LOG + "registerConfigReceiver failed: " + error.getMessage());
            configReceiver = null;
        }
    }

    private void unregisterConfigReceiver() {
        if (configReceiver != null) {
            try {
                activity.unregisterReceiver(configReceiver);
            } catch (Throwable ignored) {
            }
            configReceiver = null;
        }
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private final class DividerDragListener implements View.OnTouchListener {
        private float pendingRatio = DualViewConfig.DEFAULT_SPLIT_RATIO;

        @Override
        public boolean onTouch(View v, MotionEvent event) {
            if (rootContainer == null || currentTotalWidth <= 0) {
                return false;
            }
            float rawX = event.getRawX();
            int[] rootLoc = new int[2];
            rootContainer.getLocationOnScreen(rootLoc);
            float localX = rawX - rootLoc[0];

            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_MOVE:
                    pendingRatio = DualViewLayoutMath.ratioFromDragX(localX, currentTotalWidth);
                    int ghostX = Math.round(pendingRatio * currentTotalWidth);
                    if (dragGhostLine != null) {
                        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dragGhostLine.getLayoutParams();
                        lp.leftMargin = ghostX;
                        dragGhostLine.setLayoutParams(lp);
                        dragGhostLine.setVisibility(View.VISIBLE);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragGhostLine != null) {
                        dragGhostLine.setVisibility(View.GONE);
                    }
                    config = config.withSplitRatio(pendingRatio);
                    DualViewConfigStore.saveFullInTargetApp(activity, config);
                    evaluateAndApplyState();
                    return true;
                default:
                    return false;
            }
        }
    }

    private final class FloatingPillTouchListener implements View.OnTouchListener {
        private static final long LONG_PRESS_MS = 480L;

        private final Runnable onClickAction;
        private final Runnable onLongPressAction;
        private float downRawX;
        private float downRawY;
        private float startTransX;
        private float startTransY;
        private boolean moved;
        private boolean longPressed;

        private final Runnable longPressTask = this::triggerLongPress;

        private void triggerLongPress() {
            if (!moved && onLongPressAction != null) {
                longPressed = true;
                onLongPressAction.run();
            }
        }

        FloatingPillTouchListener(Runnable onClickAction, Runnable onLongPressAction) {
            this.onClickAction = onClickAction;
            this.onLongPressAction = onLongPressAction;
        }

        @Override
        public boolean onTouch(View v, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawX = event.getRawX();
                    downRawY = event.getRawY();
                    startTransX = v.getTranslationX();
                    startTransY = v.getTranslationY();
                    moved = false;
                    longPressed = false;
                    mainHandler.removeCallbacks(longPressTask);
                    if (onLongPressAction != null) {
                        mainHandler.postDelayed(longPressTask, LONG_PRESS_MS);
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - downRawX;
                    float dy = event.getRawY() - downRawY;
                    if (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8)) {
                        moved = true;
                        mainHandler.removeCallbacks(longPressTask);
                    }
                    if (moved) {
                        v.setTranslationX(startTransX + dx);
                        v.setTranslationY(startTransY + dy);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    mainHandler.removeCallbacks(longPressTask);
                    if (!moved && !longPressed && onClickAction != null) {
                        onClickAction.run();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    mainHandler.removeCallbacks(longPressTask);
                    return true;
                default:
                    return false;
            }
        }
    }
}
