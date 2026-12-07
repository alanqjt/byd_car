package com.qjt.gpsbias;

import android.location.Location;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;

/**
 * 坐标纠偏核心：把进入 LocationManagerService 分发口的位置，按航向横移一段距离。
 *
 * 为什么是「横移」而不是直接改经纬度：
 *   车体坐标系要跟着车头转。车头朝北时横向偏差是东西向，朝东时是南北向。
 *   所以必须先拿 bearing（真北航向角），再把它分解到经纬度两个轴上：
 *     车头单位向量（东,北） = ( sin b,  cos b)
 *     车体右侧向量（东,北） = ( cos b, -sin b)
 *   右移 R 米、前移 F 米合成后：
 *     dEast  = sin b * F + cos b * R
 *     dNorth = cos b * F - sin b * R
 *
 * 约定：
 *   lat_bias_m  正数 = 向车身右侧平移，负数 = 向左
 *   fwd_bias_m  正数 = 向车头方向平移，负数 = 向后（一般保持 0）
 */
final class Bias {

    static final String TAG = "GpsBias";

    /* ---------------- 配置 ---------------- */

    private static final String MOD_PKG = "com.qjt.gpsbias";
    private static final String PREF_MOD = BiasConfig.MMKV_ID;
    private static final String K_LAT = BiasConfig.K_LAT;
    private static final String K_FWD = BiasConfig.K_FWD;
    private static final String K_ON = BiasConfig.K_ON;
    private static final String K_FUSED = BiasConfig.K_FUSED;
    private static final String K_FIX_TIME = BiasConfig.K_FIX_TIME;
    /** 静止时也按「上一次航向」纠偏：仅用于停车验证方向，行车请保持 0 */
    private static final String K_STILL = BiasConfig.K_STILL;

    /**
     * 配置读取通道，按顺序取第一个可用且能解析的：
     *   1) /data/local/tmp/gpsbias.conf —— 权威生效源（App MMKV 同步写入 / ADB 调试）
     *   2) device-encrypted / credential-encrypted 旧路径兼容兜底
     * 三条都不可用时，才退到 XSharedPreferences。
     */
    private static final String[] CONF_PATHS = {
            BiasConfig.EFF_CONF,
            "/data/user_de/0/com.qjt.gpsbias/files/bias.conf",
            "/data/data/com.qjt.gpsbias/files/bias.conf"
    };

    private static final float LAT_MIN = BiasConfig.LAT_MIN, LAT_MAX = BiasConfig.LAT_MAX;
    private static final float FWD_MIN = BiasConfig.FWD_MIN, FWD_MAX = BiasConfig.FWD_MAX;

    /** 纬度 1 度对应的米数；经度按 cos(lat) 收缩 */
    private static final double M_PER_DEG_LAT = 111320.0d;

    /** 配置重读间隔 */
    private static final long RELOAD_MS = 1500L;

    /** 低于这个速度认为是静止，航向不可信，沿用上一次有效航向 */
    private static final float MOVING_SPEED = 1.0f;

    private static volatile float sLat = 0f;
    private static volatile float sFwd = 0f;
    private static volatile boolean sEnabled = true;
    private static volatile boolean sFused = false;
    /** 是否修补 GPSBridge 的 time=0 崩溃缺陷 */
    private static volatile boolean sFixTime = true;
    /** 静止时是否沿用航向纠偏（默认关） */
    private static volatile boolean sStillOk = false;

    private static volatile long sNextReload = 0L;
    private static XSharedPreferences sXsp;

    /** 最近一次「运动中」学到的航向；静止时沿用它，避免停车时车标乱飘 */
    private static volatile float sLastBearing = Float.NaN;

    /** 位移推算航向用的上一帧坐标 */
    private static double sPrevLat = Double.NaN;
    private static double sPrevLon = Double.NaN;

    private static long sApplied = 0L;
    private static long sLastLogAt = 0L;

    /** 防嵌套偏移：handleLocationChanged 内部可能再调 handleLocationChangedLocked */
    private static final ThreadLocal<int[]> DEPTH = new ThreadLocal<int[]>() {
        @Override
        protected int[] initialValue() {
            return new int[]{0};
        }
    };

    /**
     * 投递深度：同一次位置投递可能经过多层监听器（包装类 → 真实实现 → 父类），
     * 每一层都会被 hook 到。只有最外层允许纠偏，否则同一帧会被平移多次。
     */
    private static final ThreadLocal<int[]> DELIVERY = new ThreadLocal<int[]>() {
        @Override
        protected int[] initialValue() {
            return new int[]{0};
        }
    };

    /** 返回 true 表示这是最外层投递，可以纠偏 */
    static boolean enterDelivery() {
        int[] d = DELIVERY.get();
        d[0]++;
        return d[0] == 1;
    }

    static void exitDelivery() {
        int[] d = DELIVERY.get();
        if (d[0] > 0) {
            d[0]--;
        }
    }

    private Bias() {
    }

    /* ==================== 主入口 ==================== */

    /**
     * 在 LocationManagerService 分发方法进入前调用。
     * 任何异常都必须吞掉 —— 这里一旦抛出，定位分发就会断，全车导航失灵。
     */
    static void onLocation(XC_MethodHook.MethodHookParam param) {
        Object[] args = param.args;
        if (args == null || args.length == 0) {
            return;
        }
        Object a0 = args[0];
        if (!(a0 instanceof Location)) {
            return;
        }
        Location out = offsetOf((Location) a0);
        if (out != null) {
            // 用副本替换参数：不修改调用方持有的那个对象
            args[0] = out;
        }
    }

    /**
     * 纠偏核心：给定一个位置，返回平移后的副本；不该纠偏时返回 null。
     *
     * 两个调用场景共用这一个实现：
     *   - system_server：LocationManagerService 分发口（若框架支持）
     *   - 地图进程：LocationManager 把位置投递给监听者时
     *
     * 约定不改动传入对象，任何异常都吞掉 —— 这里抛异常等于让定位链路中断。
     */
    static Location offsetOf(Location loc) {
        try {
            if (loc == null) {
                return null;
            }

            debugFirstFrames(loc);

            reloadIfDue();
            if (!sEnabled) {
                return null;
            }
            if (Math.abs(sLat) < 0.005f && Math.abs(sFwd) < 0.005f) {
                return null;
            }

            String provider = loc.getProvider();
            boolean isGps = "gps".equals(provider);
            boolean isFused = sFused && "fused".equals(provider);
            if (!isGps && !isFused) {
                return null;
            }

            double lat = loc.getLatitude();
            double lon = loc.getLongitude();
            if (Double.isNaN(lat) || Double.isNaN(lon)
                    || lat < -90d || lat > 90d || lon < -180d || lon > 180d) {
                return null;
            }

            float brg = pickBearing(loc);
            if (Float.isNaN(brg)) {
                // 还没学到有效航向（刚开机就静止），这一帧不纠偏，等车动起来
                return null;
            }

            if (!enterDepth()) {
                return null;
            }
            try {
                double b = Math.toRadians(brg);
                double dEast = Math.sin(b) * sFwd + Math.cos(b) * sLat;
                double dNorth = Math.cos(b) * sFwd - Math.sin(b) * sLat;

                double cosLat = Math.cos(Math.toRadians(lat));
                if (cosLat < 0.01d) {
                    cosLat = 0.01d;
                }

                double nLat = lat + dNorth / M_PER_DEG_LAT;
                double nLon = lon + dEast / (M_PER_DEG_LAT * cosLat);

                Location out = new Location(loc);
                out.setLatitude(nLat);
                out.setLongitude(nLon);

                sApplied++;
                maybeLog(loc, brg, nLat, nLon);
                return out;
            } finally {
                leaveDepth();
            }
        } catch (Throwable t) {
            // 静默：宁可这一帧不纠偏，也不能中断定位分发
            return null;
        }
    }

    /* ==================== 调试 ==================== */

    private static int sFrameSeen = 0;

    /**
     * 只在前几帧打点。
     * 用途：确认 hook 真的收到位置帧（而不只是装上 hook），并留下航向/速度快照，
     * 便于判断「车标没变」到底是没收到帧、还是航向还没学到。
     */
    private static void debugFirstFrames(Location loc) {
        if (sFrameSeen >= 5) {
            return;
        }
        int n;
        synchronized (Bias.class) {
            if (sFrameSeen >= 5) {
                return;
            }
            n = ++sFrameSeen;
        }
        try {
            XposedBridge.log(TAG + ": frame #" + n
                    + " prov=" + loc.getProvider()
                    + " brg=" + loc.getBearing() + "(has=" + loc.hasBearing() + ")"
                    + " spd=" + loc.getSpeed() + "(has=" + loc.hasSpeed() + ")"
                    + " acc=" + loc.getAccuracy());
        } catch (Throwable ignored) {
        }
    }

    /* ==================== 航向 ==================== */
    /**
     * 取用于计算偏移的航向。
     * GPSBridge 解析 GNRMC 时会 setBearing(对地航向)，但速度低于 1.39m/s 时它保持上一帧值，
     * 冷启动那一刻可能是 0（正北），直接用会把横移算成向东偏。
     * 所以只在「速度够」时学习，静止时沿用上次学到的值。
     */
    private static float pickBearing(Location loc) {
        boolean hasB = loc.hasBearing();
        float b = loc.getBearing();
        boolean valid = hasB && !Float.isNaN(b) && b >= 0f && b < 360f;

        boolean moving = loc.hasSpeed() && loc.getSpeed() >= MOVING_SPEED;
        // still=1 时静止也采纳接收机航向：仅用于停车时验证偏移方向
        if (valid && (moving || sStillOk)) {
            sLastBearing = b;
            return b;
        }
        if (!Float.isNaN(sLastBearing)) {
            return sLastBearing;
        }
        // 兜底：接收机没给速度/航向字段时，用相邻两帧的位移方向推算
        return bearingFromMovement(loc.getLatitude(), loc.getLongitude());
    }

    /**
     * 位移推算航向。只在从没拿到过 GPSBridge 航向时使用。
     * 位移小于 2m 认为方向不可信，返回 NaN（该帧不纠偏）。
     */
    private static float bearingFromMovement(double lat, double lon) {
        if (Double.isNaN(sPrevLat) || Double.isNaN(sPrevLon)) {
            sPrevLat = lat;
            sPrevLon = lon;
            return Float.NaN;
        }
        double dy = (lat - sPrevLat) * M_PER_DEG_LAT;
        double dx = (lon - sPrevLon) * M_PER_DEG_LAT * Math.cos(Math.toRadians(lat));
        if (Math.sqrt(dx * dx + dy * dy) < 2.0d) {
            return Float.NaN;
        }
        sPrevLat = lat;
        sPrevLon = lon;
        double deg = Math.toDegrees(Math.atan2(dx, dy));
        return (float) ((deg + 360.0d) % 360.0d);
    }

    /* ==================== 防嵌套 ==================== */

    /**
     * 只做「是否已在偏移中」的判断，嵌套时不改计数。
     * 这样内层直接跳过、外层在 finally 里减到 0，计数不会被泄漏。
     */
    private static boolean enterDepth() {
        int[] d = DEPTH.get();
        if (d[0] > 0) {
            return false;
        }
        d[0] = 1;
        return true;
    }

    private static void leaveDepth() {
        int[] d = DEPTH.get();
        if (d[0] > 0) {
            d[0]--;
        }
    }

    /* ==================== 配置读取 ==================== */

    /** 包内可见：CrashGuard 也需要按同一节流节奏触发一次配置加载 */
    static void reloadIfDue() {
        long now = SystemClock.uptimeMillis();
        if (now < sNextReload) {
            return;
        }
        sNextReload = now + RELOAD_MS;

        if (readConfFile()) {
            return;
        }

        try {
            if (sXsp == null) {
                sXsp = new XSharedPreferences(MOD_PKG, PREF_MOD);
                try {
                    sXsp.makeWorldReadable();
                } catch (Throwable ignored) {
                }
            }
            sXsp.reload();
            sLat = clamp(sXsp.getFloat(K_LAT, 0f), LAT_MIN, LAT_MAX);
            sFwd = clamp(sXsp.getFloat(K_FWD, 0f), FWD_MIN, FWD_MAX);
            sEnabled = sXsp.getBoolean(K_ON, true);
            sFused = sXsp.getBoolean(K_FUSED, false);
            sFixTime = sXsp.getBoolean(K_FIX_TIME, true);
            sStillOk = sXsp.getBoolean(K_STILL, false);
        } catch (Throwable ignored) {
            // 读不到就保持上一次的值
        }
    }

    static boolean isFixTime() {
        return sFixTime;
    }

    private static boolean readConfFile() {
        for (int i = 0; i < CONF_PATHS.length; i++) {
            File f = new File(CONF_PATHS[i]);
            if (!f.exists() || !f.canRead()) {
                continue;
            }
            BufferedReader br = null;
            try {
                br = new BufferedReader(new FileReader(f));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                }
                BiasConfig cfg = BiasConfig.parse(sb.toString());
                if (cfg == null) {
                    continue;
                }
                sLat = cfg.lat;
                sFwd = cfg.fwd;
                sEnabled = cfg.enabled;
                sFused = cfg.fused;
                sFixTime = cfg.fixTime;
                sStillOk = cfg.still;
                return true;
            } catch (Throwable ignored) {
                // 该路径不可用，试下一个
            } finally {
                if (br != null) {
                    try {
                        br.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return false;
    }

    private static float clamp(float v, float min, float max) {
        return BiasConfig.clamp(v, min, max);
    }

    /* ==================== 日志 ==================== */

    static void logConfig(String head) {
        XposedBridge.log(TAG + ": " + head
                + " | lat=" + sLat + "m fwd=" + sFwd + "m"
                + " enabled=" + sEnabled + " fused=" + sFused);
    }

    private static void maybeLog(Location src, float brg, double nLat, double nLon) {
        long now = SystemClock.uptimeMillis();
        if (sApplied > 3 && now - sLastLogAt < 60000L) {
            return;
        }
        sLastLogAt = now;
        XposedBridge.log(TAG + ": apply lat=" + sLat + " fwd=" + sFwd
                + " brg=" + fmt(brg) + " prov=" + src.getProvider()
                + " " + fmt(src.getLatitude()) + "," + fmt(src.getLongitude())
                + " -> " + fmt(nLat) + "," + fmt(nLon)
                + " (#" + sApplied + ")");
    }

    private static String fmt(double v) {
        return String.format(java.util.Locale.US, "%.6f", v);
    }
}
