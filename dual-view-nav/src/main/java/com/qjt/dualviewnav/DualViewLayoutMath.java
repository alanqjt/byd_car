package com.qjt.dualviewnav;

/**
 * Pure geometry and state-machine math for side-by-side dual MapSurfaceView layout.
 */
public final class DualViewLayoutMath {
    public static final int FRAGMENT_UNKNOWN = 0;
    public static final int FRAGMENT_NAVI = 1;
    public static final int FRAGMENT_MAIN = 2;
    public static final int FRAGMENT_OVERLAY = 3;

    public static final int MIN_TOTAL_WIDTH_PX = 800;
    public static final int MIN_PANE_WIDTH_PX = 280;

    public static final float DUAL_LEFT_PROJECTION_X = 0.55f;
    public static final float DUAL_LEFT_PROJECTION_Y = 0.74f;
    public static final float RIGHT_FOLLOW_PROJECTION_X = 0.50f;
    public static final float RIGHT_FOLLOW_PROJECTION_Y = 0.72f;
    public static final float RIGHT_NORTH_PROJECTION_X = 0.50f;
    public static final float RIGHT_NORTH_PROJECTION_Y = 0.54f;

    private DualViewLayoutMath() {
    }

    public static final class SplitBounds {
        public final boolean valid;
        public final int totalWidth;
        public final int totalHeight;
        public final int leftWidth;
        public final int dividerLeft;
        public final int dividerWidth;
        public final int rightLeft;
        public final int rightWidth;

        public SplitBounds(
                boolean valid,
                int totalWidth,
                int totalHeight,
                int leftWidth,
                int dividerLeft,
                int dividerWidth,
                int rightLeft,
                int rightWidth) {
            this.valid = valid;
            this.totalWidth = totalWidth;
            this.totalHeight = totalHeight;
            this.leftWidth = leftWidth;
            this.dividerLeft = dividerLeft;
            this.dividerWidth = dividerWidth;
            this.rightLeft = rightLeft;
            this.rightWidth = rightWidth;
        }
    }

    public static final class LaneRects {
        public final int normalX;
        public final int normalY;
        public final int normalW;
        public final int normalH;
        public final int safeX;
        public final int safeY;
        public final int safeW;
        public final int safeH;

        public LaneRects(
                int normalX, int normalY, int normalW, int normalH,
                int safeX, int safeY, int safeW, int safeH) {
            this.normalX = normalX;
            this.normalY = normalY;
            this.normalW = normalW;
            this.normalH = normalH;
            this.safeX = safeX;
            this.safeY = safeY;
            this.safeW = safeW;
            this.safeH = safeH;
        }
    }

    public static final class OverviewPadding {
        public final int left;
        public final int top;
        public final int right;
        public final int bottom;

        public OverviewPadding(int left, int top, int right, int bottom) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }
    }

    public static final class DisplayDecision {
        public final boolean showDual;
        public final boolean showTogglePill;

        public DisplayDecision(boolean showDual, boolean showTogglePill) {
            this.showDual = showDual;
            this.showTogglePill = showTogglePill;
        }
    }

    public static boolean isLandscapeWideEnough(int totalWidth, int totalHeight) {
        if (totalWidth < MIN_TOTAL_WIDTH_PX || totalHeight <= 0) {
            return false;
        }
        return totalWidth >= (int) (totalHeight * 1.15f);
    }

    public static SplitBounds computeSplitBounds(
            int totalWidth, int totalHeight, float requestedRatio, int dividerPx) {
        int safeDivider = Math.max(0, Math.min(dividerPx, 16));
        if (!isLandscapeWideEnough(totalWidth, totalHeight)) {
            return new SplitBounds(false, totalWidth, totalHeight, totalWidth, totalWidth, 0, totalWidth, 0);
        }
        float clampedRatio = DualViewConfig.clampFloat(
                requestedRatio,
                DualViewConfig.MIN_SPLIT_RATIO,
                DualViewConfig.MAX_SPLIT_RATIO,
                DualViewConfig.DEFAULT_SPLIT_RATIO);

        int available = totalWidth - safeDivider;
        int minPane = Math.min(MIN_PANE_WIDTH_PX, available / 3);
        int leftWidth = Math.round(available * clampedRatio);
        if (leftWidth < minPane) {
            leftWidth = minPane;
        }
        if (leftWidth > available - minPane) {
            leftWidth = available - minPane;
        }
        int rightWidth = available - leftWidth;
        if (leftWidth <= 0 || rightWidth <= 0) {
            return new SplitBounds(false, totalWidth, totalHeight, totalWidth, totalWidth, 0, totalWidth, 0);
        }
        int dividerLeft = leftWidth;
        int rightLeft = leftWidth + safeDivider;
        return new SplitBounds(
                true, totalWidth, totalHeight, leftWidth, dividerLeft, safeDivider, rightLeft, rightWidth);
    }

    public static float ratioFromDragX(float dragX, int totalWidth) {
        if (totalWidth <= 0) {
            return DualViewConfig.DEFAULT_SPLIT_RATIO;
        }
        return DualViewConfig.clampFloat(
                dragX / (float) totalWidth,
                DualViewConfig.MIN_SPLIT_RATIO,
                DualViewConfig.MAX_SPLIT_RATIO,
                DualViewConfig.DEFAULT_SPLIT_RATIO);
    }

    /**
     * Scales 910's normal & safe LaneViewRects to the left pane's actual width so 3D lane guidance
     * and turn indicators remain centered inside the left MapSurfaceView.
     */
    public static LaneRects computeLeftPaneLaneRects(int leftWidth, int totalHeight) {
        int w = Math.max(1, leftWidth);
        int h = Math.max(1, totalHeight);
        int topY = Math.round(h * 0.08f);
        int bottomPad = Math.round(h * 0.08f);
        int rectH = Math.max(1, h - topY - bottomPad);

        int normalX = Math.round(w * 0.12f);
        int normalW = Math.max(1, w - normalX);

        int safeX = Math.round(w * 0.22f);
        int safeRightMargin = Math.round(w * 0.08f);
        int safeW = Math.max(1, w - safeX - safeRightMargin);

        return new LaneRects(normalX, topY, normalW, rectH, safeX, topY, safeW, rectH);
    }

    public static float[] adjustLeftProjection(float[] original, boolean dualActive) {
        if (!dualActive) {
            return original;
        }
        float y = (original != null && original.length >= 2 && original[1] > 0.1f && original[1] < 0.95f)
                ? original[1]
                : DUAL_LEFT_PROJECTION_Y;
        return new float[] {DUAL_LEFT_PROJECTION_X, y};
    }

    public static OverviewPadding computeOverviewPadding(int rightWidth, int totalHeight, float density) {
        float safeDensity = density > 0.1f ? density : 1.0f;
        int baseH = Math.round(28f * safeDensity);
        int baseTop = Math.round(64f * safeDensity);
        int baseBottom = Math.round(68f * safeDensity);

        int maxH = Math.max(16, rightWidth / 6);
        int maxV = Math.max(24, totalHeight / 5);

        int horizontal = Math.min(baseH, maxH);
        int top = Math.min(baseTop, maxV);
        int bottom = Math.min(baseBottom, maxV);
        return new OverviewPadding(horizontal, top, horizontal, bottom);
    }

    public static int classifyFragmentName(String fragmentClassName) {
        if (fragmentClassName == null || fragmentClassName.isEmpty()) {
            return FRAGMENT_UNKNOWN;
        }
        int dot = fragmentClassName.lastIndexOf('.');
        String simple = dot >= 0 ? fragmentClassName.substring(dot + 1) : fragmentClassName;
        if ("NaviFragment".equals(simple) || "NaviSimFragment".equals(simple)) {
            return FRAGMENT_NAVI;
        }
        if ("MainFragment".equals(simple)) {
            return FRAGMENT_MAIN;
        }
        return FRAGMENT_OVERLAY;
    }

    /**
     * Pure visibility policy for the dual-view split and floating toggle pill.
     */
    public static DisplayDecision decideDisplay(
            DualViewConfig config,
            int fragmentKind,
            boolean isNaviActive,
            boolean isMultiWindow,
            boolean phudConflict,
            boolean landscapeWideEnough,
            Boolean manualOverride) {
        if (config == null
                || !config.enabled
                || isMultiWindow
                || phudConflict
                || !landscapeWideEnough) {
            return new DisplayDecision(false, false);
        }

        if (fragmentKind == FRAGMENT_OVERLAY) {
            return new DisplayDecision(false, false);
        }

        boolean inNavi = (fragmentKind == FRAGMENT_NAVI)
                || (fragmentKind == FRAGMENT_UNKNOWN && isNaviActive);
        if (inNavi) {
            boolean showDual = manualOverride != null ? manualOverride : config.autoEnableOnNavi;
            return new DisplayDecision(showDual, config.showFloatingToggle);
        }

        boolean inHomeOrCruise = (fragmentKind == FRAGMENT_MAIN)
                || (fragmentKind == FRAGMENT_UNKNOWN && !isNaviActive);
        if (inHomeOrCruise) {
            boolean showToggle = config.showFloatingToggle && config.allowManualInCruise;
            boolean showDual = config.allowManualInCruise && Boolean.TRUE.equals(manualOverride);
            return new DisplayDecision(showDual, showToggle);
        }

        return new DisplayDecision(false, false);
    }
}
