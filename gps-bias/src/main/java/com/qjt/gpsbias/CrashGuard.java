package com.qjt.gpsbias;

import android.location.Location;
import android.os.SystemClock;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import de.robv.android.xposed.XposedBridge;

/**
 * 修补 GPSBridge 的 time=0 崩溃缺陷（技术文档 9.1）。
 *
 * 故障链：
 *   外置模块冷启动、UTC 尚未恢复时，GNRMC 的日期时间字段无效，
 *   GPSBridge 的解析器（lg.java）构造出的 Location 没有有效时间戳。
 *   它内部的时间兜底只在「已有上一帧时间」时才补（j6 > 0），
 *   冷启动第一帧 j6 == 0，于是 time 保持 0，直接被送进
 *   GnssLocationProvider.reportLocation → handleReportLocation →
 *   LocationResult.validate() → Location.isComplete() 返回 false →
 *   抛 IllegalArgumentException，system_server 崩溃、整机框架软重启。
 *
 * 修复方式：
 *   在 LocationResult.validate() 进入前，把列表里每个 Location 的
 *   完整性字段补齐，让它能通过校验。只补缺失项，不覆盖已有值。
 *
 * 为什么补时间戳而不是丢弃这一帧：
 *   位置解算只依赖卫星几何，不依赖 UTC；UTC 未恢复时经纬度本身是准的，
 *   缺的只是时间标签。补上系统时间（RTC 提供）后位置可正常使用，
 *   速度/距离计算也自洽。若用户更希望丢弃这类帧，可把开关关掉。
 */
final class CrashGuard {

    private static final String TAG = "GpsBias";

    /** 反射缓存：Android 12 的 getLocations() 是 @hide，编译期不可见 */
    private static Method sGetLocations;
    private static Method sGetLastLocation;
    private static Field sLocationsField;
    private static boolean sResolved = false;

    private static long sFixedCount = 0L;
    private static long sLastLogAt = 0L;

    private CrashGuard() {
    }

    /**
     * 在 validate() 前调用。
     *
     * @return true  = 可以继续执行原 validate
     *         false = 这一帧数据不完整且用户选择丢弃，调用方应 setResult 跳过
     *
     * 任何异常都必须吞掉 —— 这里抛异常等于提前触发崩溃。
     */
    static boolean fixLocationResult(Object locationResult) {
        try {
            if (locationResult == null) {
                return true;
            }
            Bias.reloadIfDue();

            List<Location> list = extract(locationResult);
            if (list == null || list.isEmpty()) {
                return true;
            }
            int n = list.size();

            // 先判断有没有不完整的帧；绝大多数正常帧走这条快路径，不做任何修改
            boolean incomplete = false;
            for (int i = 0; i < n; i++) {
                Location loc = list.get(i);
                if (loc != null && !isComplete(loc)) {
                    incomplete = true;
                    break;
                }
            }
            if (!incomplete) {
                return true;
            }

            if (!Bias.isFixTime()) {
                // 用户选择「不伪造时间戳」：直接丢弃这一帧，仍然不会崩
                return false;
            }

            boolean changed = false;
            for (int i = 0; i < n; i++) {
                Location loc = list.get(i);
                if (loc != null && fixOne(loc)) {
                    changed = true;
                }
            }
            if (changed) {
                sFixedCount++;
                maybeLog(list.get(n - 1));
            }
            return true;
        } catch (Throwable ignored) {
            // 宁可这一帧保持原样，也不能在这里抛
            return true;
        }
    }

    /** 对应 Location.isComplete()（API 31 才公开，这里手写判断以兼容） */
    private static boolean isComplete(Location loc) {
        if (loc.getProvider() == null) {
            return false;
        }
        if (!loc.hasAccuracy()) {
            return false;
        }
        if (loc.getTime() == 0L) {
            return false;
        }
        if (loc.getElapsedRealtimeNanos() == 0L) {
            return false;
        }
        if (loc.hasSpeed() && loc.getSpeed() < 0f) {
            return false;
        }
        if (loc.hasBearing() && loc.getBearing() < 0f) {
            return false;
        }
        return true;
    }

    /** 补齐 isComplete() 会检查的字段；返回是否改过 */
    private static boolean fixOne(Location loc) {
        boolean changed = false;

        if (loc.getProvider() == null) {
            loc.setProvider("gps");
            changed = true;
        }
        if (!loc.hasAccuracy()) {
            // 没有精度就不完整；给个保守值，不伪造高精度
            loc.setAccuracy(10.0f);
            changed = true;
        }
        if (loc.getTime() == 0L) {
            loc.setTime(System.currentTimeMillis());
            changed = true;
        }
        if (loc.getElapsedRealtimeNanos() == 0L) {
            loc.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
            changed = true;
        }
        if (loc.hasSpeed() && loc.getSpeed() < 0f) {
            loc.setSpeed(0f);
            changed = true;
        }
        if (loc.hasBearing() && loc.getBearing() < 0f) {
            loc.setBearing(0f);
            changed = true;
        }
        return changed;
    }

    /**
     * 从 LocationResult 里取出 Location 列表。
     * getLocations() 返回的是 unmodifiableList，但元素本身可变，所以直接改元素即可。
     */
    @SuppressWarnings("unchecked")
    private static List<Location> extract(Object lr) {
        if (!sResolved) {
            sResolved = true;
            Class<?> c = lr.getClass();
            try {
                sGetLocations = c.getMethod("getLocations");
            } catch (Throwable ignored) {
            }
            try {
                sGetLastLocation = c.getMethod("getLastLocation");
            } catch (Throwable ignored) {
            }
            try {
                sLocationsField = c.getDeclaredField("mLocations");
                sLocationsField.setAccessible(true);
            } catch (Throwable ignored) {
            }
        }

        if (sGetLocations != null) {
            try {
                Object r = sGetLocations.invoke(lr);
                if (r instanceof List) {
                    return (List<Location>) r;
                }
            } catch (Throwable ignored) {
            }
        }
        if (sLocationsField != null) {
            try {
                Object r = sLocationsField.get(lr);
                if (r instanceof List) {
                    return (List<Location>) r;
                }
            } catch (Throwable ignored) {
            }
        }
        if (sGetLastLocation != null) {
            try {
                Object r = sGetLastLocation.invoke(lr);
                if (r instanceof Location) {
                    return java.util.Collections.singletonList((Location) r);
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static void maybeLog(Location loc) {
        long now = SystemClock.uptimeMillis();
        if (sFixedCount > 3 && now - sLastLogAt < 30000L) {
            return;
        }
        sLastLogAt = now;
        XposedBridge.log(TAG + ": guarded incomplete location (time=0),"
                + " set time=" + loc.getTime()
                + " elapsed=" + loc.getElapsedRealtimeNanos()
                + " prov=" + loc.getProvider()
                + " acc=" + loc.getAccuracy()
                + " (#" + sFixedCount + ")");
    }
}
