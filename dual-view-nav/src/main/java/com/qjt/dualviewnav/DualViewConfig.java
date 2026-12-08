package com.qjt.dualviewnav;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable configuration for BYD 910 dual-view navigation.
 * Kept pure Java so JVM unit tests run without Android or Xposed runtime.
 */
public final class DualViewConfig {
    public static final String MODULE_PACKAGE = "com.qjt.dualviewnav";
    public static final String TARGET_PACKAGE = "com.byd.launchermap";
    public static final String PREFS_NAME = "dual_view_config";
    public static final String LOCAL_CACHE_PREFS = "byd_dual_view_nav_cache";
    public static final String PROVIDER_AUTHORITY = "com.qjt.dualviewnav.config";
    public static final String ACTION_CONFIG_CHANGED = "com.qjt.dualviewnav.ACTION_CONFIG_CHANGED";
    public static final String EXTRA_CONFIG_PAYLOAD = "config_payload";

    /** Right pane: 2D heading-up forward lookahead ("2D前路"). */
    public static final int MODE_2D_FOLLOW = 0;
    /** Right pane: 2D full/remaining route overview ("全览"). */
    public static final int MODE_OVERVIEW = 1;
    /** Right pane: 2D north-up following car ("北上"). */
    public static final int MODE_2D_NORTH = 2;

    public static final float MIN_SPLIT_RATIO = 0.42f;
    public static final float MAX_SPLIT_RATIO = 0.68f;
    public static final float DEFAULT_SPLIT_RATIO = 0.50f;

    public static final float MIN_RIGHT_ZOOM = 11.0f;
    public static final float MAX_RIGHT_ZOOM = 17.0f;
    public static final float DEFAULT_RIGHT_ZOOM = 13.8f;

    public static final int MIN_RIGHT_FPS = 6;
    public static final int MAX_RIGHT_FPS = 30;
    public static final int DEFAULT_RIGHT_FPS = 12;

    public static final int MIN_RECENTER_SEC = 3;
    public static final int MAX_RECENTER_SEC = 30;
    public static final int DEFAULT_RECENTER_SEC = 10;

    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_AUTO_ENABLE_ON_NAVI = "auto_enable_on_navi";
    public static final String KEY_ALLOW_MANUAL_IN_CRUISE = "allow_manual_in_cruise";
    public static final String KEY_SHOW_FLOATING_TOGGLE = "show_floating_toggle";
    public static final String KEY_SPLIT_RATIO = "split_ratio";
    public static final String KEY_RIGHT_MODE = "right_mode";
    public static final String KEY_RIGHT_ZOOM = "right_zoom";
    public static final String KEY_RIGHT_FPS = "right_fps";
    public static final String KEY_RECENTER_SEC = "recenter_sec";
    public static final String KEY_ROUNDED_CARD_FRAME = "rounded_card_frame";
    public static final String KEY_SHOW_RIGHT_TOOLBAR = "show_right_toolbar";

    public final boolean enabled;
    public final boolean autoEnableOnNavi;
    public final boolean allowManualInCruise;
    public final boolean showFloatingToggle;
    public final float splitRatio;
    public final int rightMode;
    public final float rightZoomLevel;
    public final int rightFps;
    public final int recenterDelaySec;
    public final boolean roundedCardFrame;
    public final boolean showRightToolbar;

    public DualViewConfig(
            boolean enabled,
            boolean autoEnableOnNavi,
            boolean allowManualInCruise,
            boolean showFloatingToggle,
            float splitRatio,
            int rightMode,
            float rightZoomLevel,
            int rightFps,
            int recenterDelaySec) {
        this(
                enabled,
                autoEnableOnNavi,
                allowManualInCruise,
                showFloatingToggle,
                splitRatio,
                rightMode,
                rightZoomLevel,
                rightFps,
                recenterDelaySec,
                true,
                false);
    }

    public DualViewConfig(
            boolean enabled,
            boolean autoEnableOnNavi,
            boolean allowManualInCruise,
            boolean showFloatingToggle,
            float splitRatio,
            int rightMode,
            float rightZoomLevel,
            int rightFps,
            int recenterDelaySec,
            boolean roundedCardFrame,
            boolean showRightToolbar) {
        this.enabled = enabled;
        this.autoEnableOnNavi = autoEnableOnNavi;
        this.allowManualInCruise = allowManualInCruise;
        this.showFloatingToggle = showFloatingToggle;
        this.splitRatio = clampFloat(splitRatio, MIN_SPLIT_RATIO, MAX_SPLIT_RATIO, DEFAULT_SPLIT_RATIO);
        this.rightMode = normalizeRightMode(rightMode);
        this.rightZoomLevel = clampFloat(rightZoomLevel, MIN_RIGHT_ZOOM, MAX_RIGHT_ZOOM, DEFAULT_RIGHT_ZOOM);
        this.rightFps = clampInt(rightFps, MIN_RIGHT_FPS, MAX_RIGHT_FPS);
        this.recenterDelaySec = clampInt(recenterDelaySec, MIN_RECENTER_SEC, MAX_RECENTER_SEC);
        this.roundedCardFrame = roundedCardFrame;
        this.showRightToolbar = showRightToolbar;
    }

    public static DualViewConfig defaults() {
        return new DualViewConfig(
                true,
                true,
                true,
                true,
                DEFAULT_SPLIT_RATIO,
                MODE_2D_FOLLOW,
                DEFAULT_RIGHT_ZOOM,
                DEFAULT_RIGHT_FPS,
                DEFAULT_RECENTER_SEC,
                true,
                false);
    }

    public DualViewConfig withEnabled(boolean value) {
        return new DualViewConfig(
                value, autoEnableOnNavi, allowManualInCruise, showFloatingToggle,
                splitRatio, rightMode, rightZoomLevel, rightFps, recenterDelaySec,
                roundedCardFrame, showRightToolbar);
    }

    public DualViewConfig withAutoEnableOnNavi(boolean value) {
        return new DualViewConfig(
                enabled, value, allowManualInCruise, showFloatingToggle,
                splitRatio, rightMode, rightZoomLevel, rightFps, recenterDelaySec,
                roundedCardFrame, showRightToolbar);
    }

    public DualViewConfig withAllowManualInCruise(boolean value) {
        return new DualViewConfig(
                enabled, autoEnableOnNavi, value, showFloatingToggle,
                splitRatio, rightMode, rightZoomLevel, rightFps, recenterDelaySec,
                roundedCardFrame, showRightToolbar);
    }

    public DualViewConfig withShowFloatingToggle(boolean value) {
        return new DualViewConfig(
                enabled, autoEnableOnNavi, allowManualInCruise, value,
                splitRatio, rightMode, rightZoomLevel, rightFps, recenterDelaySec,
                roundedCardFrame, showRightToolbar);
    }

    public DualViewConfig withRoundedCardFrame(boolean value) {
        return new DualViewConfig(
                enabled, autoEnableOnNavi, allowManualInCruise, showFloatingToggle,
                splitRatio, rightMode, rightZoomLevel, rightFps, recenterDelaySec,
                value, showRightToolbar);
    }

    public DualViewConfig withShowRightToolbar(boolean value) {
        return new DualViewConfig(
                enabled, autoEnableOnNavi, allowManualInCruise, showFloatingToggle,
                splitRatio, rightMode, rightZoomLevel, rightFps, recenterDelaySec,
                roundedCardFrame, value);
    }

    public DualViewConfig withRightFps(int value) {
        return new DualViewConfig(
                enabled, autoEnableOnNavi, allowManualInCruise, showFloatingToggle,
                splitRatio, rightMode, rightZoomLevel, value, recenterDelaySec,
                roundedCardFrame, showRightToolbar);
    }

    public DualViewConfig withSplitRatio(float newRatio) {
        return new DualViewConfig(
                enabled,
                autoEnableOnNavi,
                allowManualInCruise,
                showFloatingToggle,
                newRatio,
                rightMode,
                rightZoomLevel,
                rightFps,
                recenterDelaySec,
                roundedCardFrame,
                showRightToolbar);
    }

    public DualViewConfig withRightMode(int newMode) {
        return new DualViewConfig(
                enabled,
                autoEnableOnNavi,
                allowManualInCruise,
                showFloatingToggle,
                splitRatio,
                newMode,
                rightZoomLevel,
                rightFps,
                recenterDelaySec,
                roundedCardFrame,
                showRightToolbar);
    }

    public DualViewConfig withRightZoomLevel(float newZoom) {
        return new DualViewConfig(
                enabled,
                autoEnableOnNavi,
                allowManualInCruise,
                showFloatingToggle,
                splitRatio,
                rightMode,
                newZoom,
                rightFps,
                recenterDelaySec,
                roundedCardFrame,
                showRightToolbar);
    }

    public static int normalizeRightMode(int mode) {
        if (mode == MODE_OVERVIEW || mode == MODE_2D_NORTH) {
            return mode;
        }
        return MODE_2D_FOLLOW;
    }

    public static int nextRightMode(int mode) {
        int current = normalizeRightMode(mode);
        if (current == MODE_2D_FOLLOW) {
            return MODE_OVERVIEW;
        }
        if (current == MODE_OVERVIEW) {
            return MODE_2D_NORTH;
        }
        return MODE_2D_FOLLOW;
    }

    public static String rightModeLabel(int mode) {
        int normalized = normalizeRightMode(mode);
        if (normalized == MODE_OVERVIEW) {
            return "全览";
        }
        if (normalized == MODE_2D_NORTH) {
            return "北上";
        }
        return "2D前路";
    }

    public static float clampFloat(float value, float min, float max, float fallback) {
        if (Float.isNaN(value) || Float.isInfinite(value)) {
            return fallback;
        }
        if (value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return value;
    }

    public static int clampInt(int value, int min, int max) {
        if (value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return value;
    }

    public String serialize() {
        return KEY_ENABLED + "=" + (enabled ? 1 : 0) + "\n"
                + KEY_AUTO_ENABLE_ON_NAVI + "=" + (autoEnableOnNavi ? 1 : 0) + "\n"
                + KEY_ALLOW_MANUAL_IN_CRUISE + "=" + (allowManualInCruise ? 1 : 0) + "\n"
                + KEY_SHOW_FLOATING_TOGGLE + "=" + (showFloatingToggle ? 1 : 0) + "\n"
                + KEY_SPLIT_RATIO + "=" + String.format(Locale.US, "%.3f", splitRatio) + "\n"
                + KEY_RIGHT_MODE + "=" + rightMode + "\n"
                + KEY_RIGHT_ZOOM + "=" + String.format(Locale.US, "%.2f", rightZoomLevel) + "\n"
                + KEY_RIGHT_FPS + "=" + rightFps + "\n"
                + KEY_RECENTER_SEC + "=" + recenterDelaySec + "\n"
                + KEY_ROUNDED_CARD_FRAME + "=" + (roundedCardFrame ? 1 : 0) + "\n"
                + KEY_SHOW_RIGHT_TOOLBAR + "=" + (showRightToolbar ? 1 : 0) + "\n";
    }

    public static DualViewConfig deserialize(String raw) {
        DualViewConfig def = defaults();
        if (raw == null || raw.isEmpty()) {
            return def;
        }
        boolean enabled = def.enabled;
        boolean autoEnableOnNavi = def.autoEnableOnNavi;
        boolean allowManualInCruise = def.allowManualInCruise;
        boolean showFloatingToggle = def.showFloatingToggle;
        float splitRatio = def.splitRatio;
        int rightMode = def.rightMode;
        float rightZoom = def.rightZoomLevel;
        int rightFps = def.rightFps;
        int recenterSec = def.recenterDelaySec;
        boolean roundedCardFrame = def.roundedCardFrame;
        boolean showRightToolbar = def.showRightToolbar;

        String[] lines = raw.split("\\r?\\n");
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int eq = trimmed.indexOf('=');
            if (eq <= 0 || eq >= trimmed.length() - 1) {
                continue;
            }
            String key = trimmed.substring(0, eq).trim();
            String val = trimmed.substring(eq + 1).trim();
            switch (key) {
                case KEY_ENABLED:
                    enabled = parseBool(val, enabled);
                    break;
                case KEY_AUTO_ENABLE_ON_NAVI:
                    autoEnableOnNavi = parseBool(val, autoEnableOnNavi);
                    break;
                case KEY_ALLOW_MANUAL_IN_CRUISE:
                    allowManualInCruise = parseBool(val, allowManualInCruise);
                    break;
                case KEY_SHOW_FLOATING_TOGGLE:
                    showFloatingToggle = parseBool(val, showFloatingToggle);
                    break;
                case KEY_SPLIT_RATIO:
                    splitRatio = parseFloat(val, splitRatio);
                    break;
                case KEY_RIGHT_MODE:
                    rightMode = parseInt(val, rightMode);
                    break;
                case KEY_RIGHT_ZOOM:
                    rightZoom = parseFloat(val, rightZoom);
                    break;
                case KEY_RIGHT_FPS:
                    rightFps = parseInt(val, rightFps);
                    break;
                case KEY_RECENTER_SEC:
                    recenterSec = parseInt(val, recenterSec);
                    break;
                case KEY_ROUNDED_CARD_FRAME:
                    roundedCardFrame = parseBool(val, roundedCardFrame);
                    break;
                case KEY_SHOW_RIGHT_TOOLBAR:
                    showRightToolbar = parseBool(val, showRightToolbar);
                    break;
                default:
                    break;
            }
        }

        return new DualViewConfig(
                enabled,
                autoEnableOnNavi,
                allowManualInCruise,
                showFloatingToggle,
                splitRatio,
                rightMode,
                rightZoom,
                rightFps,
                recenterSec,
                roundedCardFrame,
                showRightToolbar);
    }

    private static boolean parseBool(String value, boolean fallback) {
        if ("1".equals(value) || "true".equalsIgnoreCase(value)) {
            return true;
        }
        if ("0".equals(value) || "false".equalsIgnoreCase(value)) {
            return false;
        }
        return fallback;
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static float parseFloat(String value, float fallback) {
        try {
            return Float.parseFloat(value);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof DualViewConfig)) {
            return false;
        }
        DualViewConfig that = (DualViewConfig) other;
        return enabled == that.enabled
                && autoEnableOnNavi == that.autoEnableOnNavi
                && allowManualInCruise == that.allowManualInCruise
                && showFloatingToggle == that.showFloatingToggle
                && Float.compare(that.splitRatio, splitRatio) == 0
                && rightMode == that.rightMode
                && Float.compare(that.rightZoomLevel, rightZoomLevel) == 0
                && rightFps == that.rightFps
                && recenterDelaySec == that.recenterDelaySec
                && roundedCardFrame == that.roundedCardFrame
                && showRightToolbar == that.showRightToolbar;
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                enabled,
                autoEnableOnNavi,
                allowManualInCruise,
                showFloatingToggle,
                splitRatio,
                rightMode,
                rightZoomLevel,
                rightFps,
                recenterDelaySec,
                roundedCardFrame,
                showRightToolbar);
    }
}
