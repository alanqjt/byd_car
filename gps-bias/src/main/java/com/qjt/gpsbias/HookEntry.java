package com.qjt.gpsbias;

import android.location.Location;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * GpsBias —— 外置 GNSS 车道横向纠偏。
 *
 * 两条注入路径，按进程选择：
 *
 *  ① system_server（package == "android"）
 *     GPSBridge 在 LocationManagerService.handleLocationChanged 上拦截 provider=="gps"
 *     的调用，setResult 绕过原方法后反射调 handleLocationChangedLocked。原生链路也走这里，
 *     所以 locked 是两条链路的唯一汇聚点，偏移放这儿能一次覆盖全车所有应用。
 *     注意：部分 LSPosed 版本不会把旧版 API 模块注入 system_server，此时本路径静默不生效，
 *     由下面的 ② 兜底。
 *
 *  ② 地图进程（package == "com.byd.launchermap"）
 *     LocationManager 把位置投递给监听者时，会回调内部 transport 的 onLocationChanged(Location)。
 *     在这里替换成平移后的副本，对地图内所有 LocationListener / LocationCallback 同时生效，
 *     不影响其他应用，也不需要重启车机。
 *
 * 行为一致：只改经纬度，provider/速度/航向/精度/时间戳原样保留，每帧都用副本，不改原对象。
 */
public class HookEntry implements IXposedHookLoadPackage {

    private static final String TAG = "GpsBias";
    private static final String SYS_PKG = "android";
    private static final String MAP_PKG = "com.byd.launchermap";

    private static final String CLS_LMS = "com.android.server.LocationManagerService";
    private static final String CLS_LM = "android.location.LocationManager";

    /** 主目标方法：两条链路的汇聚点 */
    private static final String M_LOCKED = "handleLocationChangedLocked";
    /** 备选：老版本 ROM 没有 locked 版本时用 */
    private static final String M_PLAIN = "handleLocationChanged";

    private static volatile boolean sInstalled = false;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null) {
            return;
        }
        final String pkg = lpparam.packageName;
        final ClassLoader cl = lpparam.classLoader;
        if (cl == null) {
            return;
        }

        XposedBridge.log(TAG + ": loaded in " + pkg);

        if (SYS_PKG.equals(pkg)) {
            // 崩溃防护不依赖 LocationManagerService，先装上
            installCrashGuard(cl);

            // LocationManagerService 通常比模块加载更晚出现，轮询等待，不阻塞启动
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    installWithRetry(cl);
                }
            }, "GpsBias-install");
            t.setDaemon(true);
            t.start();
            return;
        }

        if (MAP_PKG.equals(pkg)) {
            installAppHooks(cl);
        }
    }

    /* ==================== ① system_server 路径 ==================== */

    /**
     * 修补 GPSBridge 的 time=0 崩溃（技术文档 9.1）。
     *
     * 崩溃点在 LocationResult.validate()，位置比纠偏 hook 更上游：
     * 不修这里，冷启动那次崩溃根本走不到 handleLocationChangedLocked。
     *
     * Android 12 以下没有 LocationResult，findClass 失败即跳过。
     */
    private static void installCrashGuard(ClassLoader cl) {
        try {
            Class<?> lr = XposedHelpers.findClass("android.location.LocationResult", cl);
            XposedBridge.hookAllMethods(lr, "validate", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!CrashGuard.fixLocationResult(param.thisObject)) {
                        // 用户选择丢弃不完整的帧：直接跳过 validate（void 方法）
                        param.setResult(null);
                    }
                }
            });
            XposedBridge.log(TAG + ": crash guard installed on LocationResult.validate");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": crash guard on validate unavailable: " + t);
            // 兜底：直接挂在 GnssLocationProvider 的报告入口上
            installCrashGuardFallback(cl);
        }
    }

    private static void installCrashGuardFallback(ClassLoader cl) {
        String[] names = {
                "com.android.server.location.gnss.GnssLocationProvider",
                "com.android.server.location.GnssLocationProvider"
        };
        for (int i = 0; i < names.length; i++) {
            try {
                Class<?> gp = XposedHelpers.findClass(names[i], cl);
                XposedBridge.hookAllMethods(gp, "handleReportLocation", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0
                                && !CrashGuard.fixLocationResult(param.args[0])) {
                            param.setResult(null);
                        }
                    }
                });
                XposedBridge.log(TAG + ": crash guard installed on " + names[i] + ".handleReportLocation");
                return;
            } catch (Throwable ignored) {
            }
        }
        XposedBridge.log(TAG + ": crash guard not installed (unsupported framework)");
    }

    private static void installWithRetry(ClassLoader cl) {
        for (int i = 0; i < 400; i++) {          // 最多等 60 秒
            if (sInstalled) {
                return;
            }
            if (tryInstall(cl)) {
                return;
            }
            try {
                Thread.sleep(150L);
            } catch (InterruptedException e) {
                return;
            }
        }
        XposedBridge.log(TAG + ": " + CLS_LMS + " never appeared, module idle");
    }

    private static boolean tryInstall(ClassLoader cl) {
        Class<?> lms;
        try {
            lms = XposedHelpers.findClass(CLS_LMS, cl);
        } catch (Throwable t) {
            return false;
        }
        if (lms == null) {
            return false;
        }
        synchronized (HookEntry.class) {
            if (sInstalled) {
                return true;
            }
            String used = null;
            int n = hookByName(lms, M_LOCKED);
            if (n > 0) {
                used = M_LOCKED;
            } else {
                n = hookByName(lms, M_PLAIN);
                used = n > 0 ? M_PLAIN : null;
            }
            if (n > 0) {
                sInstalled = true;
                Bias.logConfig("hooked " + CLS_LMS + "." + used + " x" + n);
                return true;
            }
        }
        return false;
    }

    /**
     * 按方法名 hook 所有「第一个参数是 Location」的重载。
     * 用 getDeclaredMethods 遍历而不是 findAndHookMethod，避免不同 ROM 参数个数不一致导致找不到。
     */
    private static int hookByName(Class<?> cls, String name) {
        final XC_MethodHook hook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                Bias.onLocation(param);
            }
        };
        return hookMatching(cls, name, hook);
    }

    /* ==================== ② 地图进程路径 ==================== */

    /**
     * 在地图进程内拦截位置投递。
     *
     * 只看地图自己注册的监听器实现类（requestLocationUpdates 时拿到的实例类型），
     * 不依赖 LocationManager 内部 transport 的类名 —— 各家 ROM 的投递链差异很大，
     * 而监听器实现类一定是最终接收位置的对象。
     */
    private static void installAppHooks(ClassLoader cl) {
        try {
            Class<?> lm = XposedHelpers.findClass(CLS_LM, cl);

            // 冷启动时地图可能先读缓存位置
            try {
                XposedBridge.hookAllMethods(lm, "getLastKnownLocation", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object r = param.getResult();
                        if (r instanceof Location) {
                            Location out = Bias.offsetOf((Location) r);
                            if (out != null) {
                                param.setResult(out);
                            }
                        }
                    }
                });
                XposedBridge.log(TAG + ": map hook getLastKnownLocation ok");
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": getLastKnownLocation hook failed: " + t);
            }

            hookGetCurrentLocation(lm, cl);
            hookListenerArgs(lm);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": map hooks failed: " + t);
        }
    }

    /** 已经 hook 过的监听器实现类，避免重复 hook */
    private static final java.util.Set<String> HOOKED_LISTENERS =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /**
     * 最可靠的一条：地图注册定位时会把它的 LocationListener 实现传进来，
     * 直接 hook 这个实现类的 onLocationChanged(Location)。
     *
     * 为什么不用 LocationManager 的内部 transport：不同 ROM 的内部类名与调用链会变，
     * 而监听器实例一定是最终接收位置的对象，与 transport 实现无关。
     */
    private static void hookListenerArgs(Class<?> lm) {
        try {
            XposedBridge.hookAllMethods(lm, "requestLocationUpdates", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args == null) {
                        return;
                    }
                    for (int i = 0; i < param.args.length; i++) {
                        Object a = param.args[i];
                        if (a != null && a instanceof android.location.LocationListener) {
                            hookListenerClass(a.getClass());
                        }
                    }
                }
            });
            XposedBridge.log(TAG + ": map hook listener-args ok");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": listener-args hook failed: " + t);
        }
    }

    private static void hookListenerClass(Class<?> cls) {
        final String key = cls.getName();
        if (!HOOKED_LISTENERS.add(key)) {
            return;
        }
        int n = 0;
        // 实现类可能继承自父类，沿继承链逐层找
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            n += hookMatching(c, "onLocationChanged", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    boolean outermost = Bias.enterDelivery();
                    param.setObjectExtra(TAG, outermost ? Boolean.TRUE : null);
                    if (outermost) {
                        Bias.onLocation(param);
                    }
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (Boolean.TRUE.equals(param.getObjectExtra(TAG))) {
                        Bias.exitDelivery();
                    }
                }
            });
        }
        XposedBridge.log(TAG + ": listener " + key + " onLocationChanged x" + n);
        if (n == 0) {
            // 没拿到方法就允许下次重试
            HOOKED_LISTENERS.remove(key);
        }
    }

    /**
     * Android 11+ 的单次定位：getCurrentLocation(..., Consumer&lt;Location&gt;)。
     * Consumer 是接口，用动态代理包一层，把回调里的 Location 换成平移后的副本。
     */
    private static void hookGetCurrentLocation(Class<?> lm, ClassLoader cl) {
        Class<?> consumerCls;
        try {
            consumerCls = Class.forName("java.util.function.Consumer", false, cl);
        } catch (Throwable t) {
            return;
        }
        final Class<?> consumer = consumerCls;
        try {
            XposedBridge.hookAllMethods(lm, "getCurrentLocation", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args == null) {
                        return;
                    }
                    for (int i = 0; i < param.args.length; i++) {
                        Object a = param.args[i];
                        if (a != null && consumer.isInstance(a)) {
                            param.args[i] = wrapConsumer(a, consumer);
                        }
                    }
                }
            });
            XposedBridge.log(TAG + ": map hook getCurrentLocation ok");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": getCurrentLocation hook failed: " + t);
        }
    }

    private static Object wrapConsumer(Object original, Class<?> consumerCls) {
        final Object target = original;
        return Proxy.newProxyInstance(consumerCls.getClassLoader(),
                new Class<?>[]{consumerCls}, new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        if (args != null) {
                            for (int i = 0; i < args.length; i++) {
                                Object v = args[i];
                                if (v instanceof Location) {
                                    Location out = Bias.offsetOf((Location) v);
                                    if (out != null) {
                                        args[i] = out;
                                    }
                                }
                            }
                        }
                        try {
                            return method.invoke(target, args);
                        } catch (Throwable t) {
                            throw new RuntimeException(t);
                        }
                    }
                });
    }

    /* ==================== 公共 ==================== */

    private static int hookMatching(Class<?> cls, String name, XC_MethodHook hook) {
        int n = 0;
        Method[] all;
        try {
            all = cls.getDeclaredMethods();
        } catch (Throwable t) {
            return 0;
        }
        for (int i = 0; i < all.length; i++) {
            Method m = all[i];
            if (!name.equals(m.getName())) {
                continue;
            }
            Class<?>[] pt;
            try {
                pt = m.getParameterTypes();
            } catch (Throwable t) {
                continue;
            }
            if (pt.length < 1 || pt[0] != Location.class) {
                continue;
            }
            try {
                XposedBridge.hookMethod(m, hook);
                n++;
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": hook " + cls.getSimpleName() + "." + name + " failed: " + t);
            }
        }
        return n;
    }
}
