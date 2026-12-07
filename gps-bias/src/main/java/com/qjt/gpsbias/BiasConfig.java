package com.qjt.gpsbias;

import java.util.Locale;

/**
 * 纯 Java 纠偏配置模型与文本编解码。
 * 同时被应用进程（MainActivity + MMKV）和 Hook 进程（Bias，不加载 libmmkv.so）共用。
 */
final class BiasConfig {

    static final String EFF_CONF = "/data/local/tmp/gpsbias.conf";
    static final String MMKV_ID = "gpsbias";

    static final String K_LAT = "lat_bias_m";
    static final String K_FWD = "fwd_bias_m";
    static final String K_ON = "enabled";
    static final String K_FUSED = "apply_fused";
    static final String K_FIX_TIME = "fix_time";
    static final String K_STILL = "still";

    static final float LAT_MIN = -15.0f;
    static final float LAT_MAX = 15.0f;
    static final float FWD_MIN = -10.0f;
    static final float FWD_MAX = 10.0f;

    final float lat;
    final float fwd;
    final boolean enabled;
    final boolean fused;
    final boolean fixTime;
    final boolean still;

    BiasConfig(float lat, float fwd, boolean enabled, boolean fused, boolean fixTime, boolean still) {
        this.lat = clamp(lat, LAT_MIN, LAT_MAX);
        this.fwd = clamp(fwd, FWD_MIN, FWD_MAX);
        this.enabled = enabled;
        this.fused = fused;
        this.fixTime = fixTime;
        this.still = still;
    }

    static BiasConfig defaults() {
        return new BiasConfig(0f, 0f, true, false, true, false);
    }

    static BiasConfig parse(String txt) {
        if (txt == null || txt.trim().isEmpty()) {
            return null;
        }
        float lat = Float.NaN;
        float fwd = Float.NaN;
        boolean enabled = true;
        boolean fused = false;
        boolean fixTime = true;
        boolean still = false;
        boolean sawAnyKey = false;

        String[] lines = txt.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.charAt(0) == '#') {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String k = line.substring(0, eq).trim();
            String v = line.substring(eq + 1).trim();
            try {
                if (K_LAT.equals(k) || "lat".equals(k)) {
                    lat = Float.parseFloat(v);
                    sawAnyKey = true;
                } else if (K_FWD.equals(k) || "fwd".equals(k)) {
                    fwd = Float.parseFloat(v);
                    sawAnyKey = true;
                } else if (K_ON.equals(k)) {
                    enabled = !isFalse(v);
                    sawAnyKey = true;
                } else if (K_FUSED.equals(k) || "fused".equals(k)) {
                    fused = isTrue(v);
                    sawAnyKey = true;
                } else if (K_FIX_TIME.equals(k) || "fix".equals(k)) {
                    fixTime = !isFalse(v);
                    sawAnyKey = true;
                } else if (K_STILL.equals(k) || "still_ok".equals(k)) {
                    still = isTrue(v);
                    sawAnyKey = true;
                }
            } catch (RuntimeException ignored) {
                // 跳过非法行，保留其余有效字段
            }
        }
        if (!sawAnyKey) {
            return null;
        }
        return new BiasConfig(
                Float.isNaN(lat) ? 0f : lat,
                Float.isNaN(fwd) ? 0f : fwd,
                enabled,
                fused,
                fixTime,
                still
        );
    }

    String toConf() {
        StringBuilder sb = new StringBuilder();
        sb.append("# GpsBias config\n");
        sb.append("lat=").append(formatDecimal(lat)).append('\n');
        sb.append("fwd=").append(formatDecimal(fwd)).append('\n');
        sb.append("enabled=").append(enabled ? 1 : 0).append('\n');
        sb.append("fused=").append(fused ? 1 : 0).append('\n');
        sb.append("fix_time=").append(fixTime ? 1 : 0).append('\n');
        if (still) {
            sb.append("still=1\n");
        }
        return sb.toString();
    }

    static float clamp(float v, float min, float max) {
        if (Float.isNaN(v) || Float.isInfinite(v)) {
            return 0f;
        }
        if (v < min) {
            return min;
        }
        if (v > max) {
            return max;
        }
        return v;
    }

    static float clampStepTenth(float v, float min, float max) {
        float clamped = clamp(v, min, max);
        float rounded = Math.round(clamped * 10f) / 10f;
        return Math.abs(rounded) < 0.05f ? 0f : rounded;
    }

    static String formatSignedMeters(float v) {
        if (Float.isNaN(v) || Float.isInfinite(v) || Math.abs(v) < 0.05f) {
            return "0.0 m";
        }
        String s = String.format(Locale.US, "%.1f", v);
        return v > 0f ? "+" + s + " m" : s + " m";
    }

    private static String formatDecimal(float v) {
        if (Math.abs(v) < 0.0005f) {
            return "0.0";
        }
        return String.format(Locale.US, "%.1f", v);
    }

    private static boolean isTrue(String v) {
        return "1".equals(v) || "true".equalsIgnoreCase(v);
    }

    private static boolean isFalse(String v) {
        return "0".equals(v) || "false".equalsIgnoreCase(v);
    }
}
