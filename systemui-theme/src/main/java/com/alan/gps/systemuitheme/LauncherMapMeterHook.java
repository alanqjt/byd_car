package com.alan.gps.systemuitheme;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.Window;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Fixes BYD 910 launchermap MeterSmallScreenActivity dusk day/night desync and stuck white mask:
 * 1. Subscribes instrument features 0x40C0B02C (meter day/night) and 0x40C0B030 (small-screen mask)
 *    even when BydAutoInstrumentProxy.isSRType() is patched to false, without enabling SR theme
 *    teardown features.
 * 2. Keeps MeterSmallScreenActivity day/night aligned with the cluster's real 0x40C0B02C status
 *    instead of letting main-screen UiMode/RCC updates flip the right-hand map prematurely.
 * 3. Runs small-screen mask updates on the main thread, keeps cached maskId synced, and provides a
 *    lightweight visibility-scoped fallback poll while MeterSmallScreenActivity is resumed.
 */
final class LauncherMapMeterHook {
    static final String LAUNCHER_MAP = "com.byd.launchermap";

    private static final String LOG_PREFIX = "SystemUiThemeHook[MapMeter]: ";
    private static final String ABS_BYD_AUTO_DEVICE = "android.hardware.bydauto.AbsBYDAutoDevice";
    private static final String IBYD_AUTO_LISTENER = "android.hardware.IBYDAutoListener";
    private static final String BYD_FEATURES_MAP = "android.hardware.bydauto.BYDAutoDeviceFeaturesMap";
    private static final String PLATFORM_UTILS = "com.autosdk.bussiness.vehicle.PlatformUtils";
    private static final String NIGHT_MODE_GLOBAL = "com.autonavi.skin.NightModeGlobal";
    private static final String SKIN_MANAGER = "com.autonavi.skin.SkinManager";
    private static final String BASE_METER_ACTIVITY = "com.byd.automap.base.BaseMeterActivity";
    private static final String METER_SMALL_SCREEN_ACTIVITY = "com.byd.automap.meter.MeterSmallScreenActivity";
    private static final String METER_MAP_CONTROL = "extview.presentation.news.MeterMapControl";
    private static final String CONFIG_VALUE = "com.autonavi.gbl.user.behavior.model.ConfigValue";
    private static final String CRUISE_LANE_VIEW = "com.autonavi.view.custom.CustomMeterCruiseTrafficLaneView";
    private static final String KEY_DAY_NIGHT_MODE = "BydConfigKeyDayNightMode";

    private static final long PERIODIC_SYNC_MS = 2_000L;
    private static final long FOLLOW_UP_FAST_MS = 350L;
    private static final long FOLLOW_UP_SLOW_MS = 1_200L;

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final WeakHashMap<Activity, ActivitySyncHolder> HOLDERS = new WeakHashMap<>();

    private final ClassLoader classLoader;
    private Class<?> smallScreenClass;
    private Class<?> platformUtilsClass;
    private Class<?> nightModeGlobalClass;
    private Class<?> skinManagerClass;
    private Class<?> meterMapControlClass;
    private Class<?> cruiseLaneViewClass;
    private Method onMaskChangedMethod;
    private Field meterMapControlField;
    private Field cruiseLaneViewField;
    private Field cachedMaskIdField;

    private LauncherMapMeterHook(ClassLoader classLoader) {
        this.classLoader = classLoader;
    }

    static void install(XC_LoadPackage.LoadPackageParam packageParam) {
        if (!LAUNCHER_MAP.equals(packageParam.packageName)
                || !LAUNCHER_MAP.equals(packageParam.processName)) {
            return;
        }
        new LauncherMapMeterHook(packageParam.classLoader).installHooks();
    }

    private void installHooks() {
        try {
            smallScreenClass = XposedHelpers.findClass(METER_SMALL_SCREEN_ACTIVITY, classLoader);
            platformUtilsClass = XposedHelpers.findClass(PLATFORM_UTILS, classLoader);
            nightModeGlobalClass = XposedHelpers.findClass(NIGHT_MODE_GLOBAL, classLoader);
            skinManagerClass = XposedHelpers.findClass(SKIN_MANAGER, classLoader);
            meterMapControlClass = XposedHelpers.findClassIfExists(METER_MAP_CONTROL, classLoader);
            cruiseLaneViewClass = XposedHelpers.findClassIfExists(CRUISE_LANE_VIEW, classLoader);

            onMaskChangedMethod = XposedHelpers.findMethodExact(
                    smallScreenClass, "onMeterSmallScreenMaskChanged", int.class);
            meterMapControlField = findFieldByType(smallScreenClass, meterMapControlClass);
            cruiseLaneViewField = findFieldByType(smallScreenClass, cruiseLaneViewClass);
            cachedMaskIdField = findIntFieldIfExists(smallScreenClass, "J3");

            hookInstrumentFeatureRegistration();
            hookBaseMeterActivity();
            hookMeterMapControl();
            hookMeterSmallScreenActivity();

            XposedBridge.log(LOG_PREFIX + "hooks installed");
        } catch (Throwable error) {
            XposedBridge.log(LOG_PREFIX + "hook installation failed");
            XposedBridge.log(error);
        }
    }

    private void hookInstrumentFeatureRegistration() {
        try {
            Class<?> absDeviceClass = XposedHelpers.findClass(ABS_BYD_AUTO_DEVICE, classLoader);
            Class<?> listenerClass = XposedHelpers.findClass(IBYD_AUTO_LISTENER, classLoader);
            Class<?> featuresMapClass = XposedHelpers.findClassIfExists(BYD_FEATURES_MAP, classLoader);

            XposedHelpers.findAndHookMethod(
                    absDeviceClass,
                    "registerListener",
                    listenerClass,
                    int[].class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                int deviceType = (Integer) XposedHelpers.callMethod(
                                        param.thisObject, "getDevicetype");
                                if (deviceType != InstrumentFeaturePatcher.DEVICE_TYPE_INSTRUMENT) {
                                    return;
                                }
                                int[] existing = (int[]) param.args[1];
                                Set<Integer> allowed = queryAllowedInstrumentFeatures(featuresMapClass);
                                int[] patched = InstrumentFeaturePatcher.appendSupportedFeatures(
                                        existing, allowed);
                                if (patched != existing) {
                                    param.args[1] = patched;
                                    XposedBridge.log(LOG_PREFIX
                                            + "subscribed meter day/night + small-screen mask features (count "
                                            + existing.length + " -> " + patched.length + ")");
                                }
                            } catch (Throwable error) {
                                XposedBridge.log(LOG_PREFIX + "feature patch failed");
                                XposedBridge.log(error);
                            }
                        }
                    });
        } catch (Throwable error) {
            XposedBridge.log(LOG_PREFIX + "registerListener hook skipped");
            XposedBridge.log(error);
        }
    }

    private void hookBaseMeterActivity() {
        Class<?> baseMeterClass = XposedHelpers.findClassIfExists(BASE_METER_ACTIVITY, classLoader);
        if (baseMeterClass == null) {
            return;
        }

        try {
            XposedHelpers.findAndHookMethod(
                    baseMeterClass,
                    "initExtraNight",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!smallScreenClass.isInstance(param.thisObject)) {
                                return;
                            }
                            try {
                                Activity activity = (Activity) param.thisObject;
                                getOrCreateHolder(activity);
                                Boolean meterNight = MeterDayNightPolicy.resolveMeterNight(
                                        readMeterDayNightStatus());
                                if (meterNight != null) {
                                    setNightExtra(meterNight);
                                }
                            } catch (Throwable error) {
                                XposedBridge.log(LOG_PREFIX + "initExtraNight sync failed");
                                XposedBridge.log(error);
                            }
                        }
                    });
        } catch (Throwable error) {
            XposedBridge.log(LOG_PREFIX + "initExtraNight hook skipped");
            XposedBridge.log(error);
        }

        try {
            XposedHelpers.findAndHookMethod(
                    baseMeterClass,
                    "syncRccDayNight",
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!smallScreenClass.isInstance(param.thisObject)) {
                                return;
                            }
                            try {
                                Activity activity = (Activity) param.thisObject;
                                Boolean meterNight = MeterDayNightPolicy.resolveMeterNight(
                                        readMeterDayNightStatus());
                                if (meterNight != null) {
                                    setNightExtra(meterNight);
                                    param.setResult(null);
                                }
                                postSyncWithFollowUps(activity);
                            } catch (Throwable error) {
                                XposedBridge.log(LOG_PREFIX + "syncRccDayNight guard failed");
                                XposedBridge.log(error);
                            }
                        }
                    });
        } catch (Throwable error) {
            XposedBridge.log(LOG_PREFIX + "syncRccDayNight hook skipped");
            XposedBridge.log(error);
        }
    }

    private void hookMeterMapControl() {
        if (meterMapControlClass == null) {
            return;
        }
        Class<?> configValueClass = XposedHelpers.findClassIfExists(CONFIG_VALUE, classLoader);
        if (configValueClass == null) {
            return;
        }
        try {
            XposedHelpers.findAndHookMethod(
                    meterMapControlClass,
                    "onBydSettingChanged",
                    String.class,
                    configValueClass,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (!KEY_DAY_NIGHT_MODE.equals(param.args[0])) {
                                    return;
                                }
                                Activity owner = findOwnerSmallScreenActivity(param.thisObject);
                                if (owner == null) {
                                    return;
                                }
                                Boolean meterNight = MeterDayNightPolicy.resolveMeterNight(
                                        readMeterDayNightStatus());
                                if (meterNight != null) {
                                    setNightExtra(meterNight);
                                    param.setResult(null);
                                    postSyncWithFollowUps(owner);
                                }
                            } catch (Throwable error) {
                                XposedBridge.log(LOG_PREFIX + "MeterMapControl guard failed");
                                XposedBridge.log(error);
                            }
                        }
                    });
        } catch (Throwable error) {
            XposedBridge.log(LOG_PREFIX + "MeterMapControl hook skipped");
            XposedBridge.log(error);
        }
    }

    private void hookMeterSmallScreenActivity() {
        XposedHelpers.findAndHookMethod(
                smallScreenClass,
                "onMeterSmallScreenMaskChanged",
                int.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        int maskId = (Integer) param.args[0];
                        Activity activity = (Activity) param.thisObject;
                        param.setResult(null);
                        MAIN_HANDLER.post(() -> {
                            try {
                                if (!isActivityAlive(activity)) {
                                    return;
                                }
                                ActivitySyncHolder holder = getOrCreateHolder(activity);
                                if (MeterDayNightPolicy.isValidMaskId(maskId)) {
                                    applyMaskOnMainThread(activity, maskId, holder);
                                }
                                syncFromInstrumentOnMainThread(activity, holder);
                                scheduleFollowUps(holder);
                            } catch (Throwable error) {
                                XposedBridge.log(LOG_PREFIX + "mask callback handling failed");
                                XposedBridge.log(error);
                            }
                        });
                    }
                });

        XposedHelpers.findAndHookMethod(
                smallScreenClass,
                "onMeterDayNightChanged",
                int.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        int status = (Integer) param.args[0];
                        if (MeterDayNightPolicy.resolveMeterNight(status) == null) {
                            param.setResult(null);
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        int status = (Integer) param.args[0];
                        if (MeterDayNightPolicy.resolveMeterNight(status) == null) {
                            return;
                        }
                        Activity activity = (Activity) param.thisObject;
                        postSyncWithFollowUps(activity);
                    }
                });

        XposedHelpers.findAndHookMethod(
                smallScreenClass,
                "onDayNightChangeByMeter",
                boolean.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Activity activity = (Activity) param.thisObject;
                            boolean isNight = (Boolean) param.args[0];
                            ActivitySyncHolder holder = getOrCreateHolder(activity);
                            Object control = readMeterMapControl(activity);
                            int controlId = control != null ? System.identityHashCode(control) : 0;
                            holder.state.recordNightApplied(isNight, controlId);
                            refreshSmallScreenViewsOnMainThread(activity, isNight);
                        } catch (Throwable error) {
                            XposedBridge.log(LOG_PREFIX + "onDayNightChangeByMeter post-sync failed");
                            XposedBridge.log(error);
                        }
                    }
                });

        XposedHelpers.findAndHookMethod(
                smallScreenClass,
                "onResume",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Activity activity = (Activity) param.thisObject;
                            ActivitySyncHolder holder = getOrCreateHolder(activity);
                            holder.resumed = true;
                            syncFromInstrumentOnMainThread(activity, holder);
                            schedulePeriodicSync(holder);
                        } catch (Throwable error) {
                            XposedBridge.log(LOG_PREFIX + "onResume sync failed");
                            XposedBridge.log(error);
                        }
                    }
                });

        XposedHelpers.findAndHookMethod(
                smallScreenClass,
                "onPause",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        stopSync((Activity) param.thisObject, false);
                    }
                });

        XposedHelpers.findAndHookMethod(
                smallScreenClass,
                "onDestroy",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        stopSync((Activity) param.thisObject, true);
                    }
                });
    }

    private void postSyncWithFollowUps(Activity activity) {
        MAIN_HANDLER.post(() -> {
            try {
                if (!isActivityAlive(activity)) {
                    return;
                }
                ActivitySyncHolder holder = getOrCreateHolder(activity);
                syncFromInstrumentOnMainThread(activity, holder);
                scheduleFollowUps(holder);
            } catch (Throwable error) {
                XposedBridge.log(LOG_PREFIX + "posted sync failed");
                XposedBridge.log(error);
            }
        });
    }

    private void syncFromInstrumentOnMainThread(Activity activity, ActivitySyncHolder holder) {
        if (!isActivityAlive(activity)) {
            return;
        }
        int maskId = readMeterSmallScreenMask();
        int meterStatus = readMeterDayNightStatus();
        Object control = readMeterMapControl(activity);
        int controlId = control != null ? System.identityHashCode(control) : 0;
        Boolean controlNight = readControlNight(control);

        MeterDayNightPolicy.SyncDecision decision = holder.state.planSync(
                maskId, meterStatus, controlId, controlNight);

        Boolean resolvedMeterNight = MeterDayNightPolicy.resolveMeterNight(meterStatus);
        if (resolvedMeterNight != null) {
            setNightExtra(resolvedMeterNight);
        }
        if (decision.updateMask) {
            applyMaskOnMainThread(activity, decision.maskId, holder);
        }
        if (decision.updateNight) {
            applyNightOnMainThread(activity, decision.night, control, controlId, holder);
        }
    }

    private void applyMaskOnMainThread(Activity activity, int maskId, ActivitySyncHolder holder) {
        if (cachedMaskIdField != null) {
            try {
                cachedMaskIdField.setInt(activity, maskId);
            } catch (Throwable ignored) {
                // Keep going even if the obfuscated field name differs on another build.
            }
        }
        try {
            XposedBridge.invokeOriginalMethod(
                    onMaskChangedMethod, activity, new Object[] {maskId});
            if (hasMaskViewAttached(activity)) {
                holder.state.recordMaskApplied(maskId);
            }
            XposedBridge.log(LOG_PREFIX + "applied small-screen maskId=" + maskId);
        } catch (Throwable error) {
            XposedBridge.log(LOG_PREFIX + "applyMask failed for maskId=" + maskId);
            XposedBridge.log(error);
        }
    }

    private void applyNightOnMainThread(
            Activity activity,
            boolean isNight,
            Object control,
            int controlId,
            ActivitySyncHolder holder) {
        setNightExtra(isNight);
        holder.state.recordNightApplied(isNight, controlId);
        if (control != null) {
            XposedHelpers.callMethod(activity, "onDayNightChangeByMeter", isNight);
        } else {
            refreshSmallScreenViewsOnMainThread(activity, isNight);
        }
        XposedBridge.log(LOG_PREFIX + "synced small-screen night=" + isNight
                + " (controlAttached=" + (control != null) + ")");
    }

    private void refreshSmallScreenViewsOnMainThread(Activity activity, boolean isNight) {
        try {
            if (cruiseLaneViewField != null) {
                Object laneView = cruiseLaneViewField.get(activity);
                if (laneView != null) {
                    XposedHelpers.callMethod(laneView, "setMeterNightMode", isNight);
                    XposedHelpers.callMethod(laneView, "changeBackground");
                }
            }
        } catch (Throwable ignored) {
            // Optional cruise lane view update; never break the main map sync.
        }
        try {
            Window window = activity.getWindow();
            View decorView = window != null ? window.getDecorView() : null;
            if (decorView != null) {
                Object skinManager = XposedHelpers.callStaticMethod(skinManagerClass, "getInstance");
                if (skinManager != null) {
                    XposedHelpers.callMethod(skinManager, "updateViewExtraByMeter", decorView, isNight);
                }
            }
        } catch (Throwable ignored) {
            // Optional skin refresh.
        }
    }

    private boolean hasMaskViewAttached(Activity activity) {
        try {
            int maskResId = activity.getResources().getIdentifier(
                    "mask_layout", "id", activity.getPackageName());
            if (maskResId != 0) {
                return activity.findViewById(maskResId) != null;
            }
        } catch (Throwable ignored) {
            // Fall through to assuming attached.
        }
        return true;
    }

    private void schedulePeriodicSync(ActivitySyncHolder holder) {
        MAIN_HANDLER.removeCallbacks(holder.periodicTask);
        MAIN_HANDLER.postDelayed(holder.periodicTask, PERIODIC_SYNC_MS);
    }

    private void scheduleFollowUps(ActivitySyncHolder holder) {
        MAIN_HANDLER.removeCallbacks(holder.followUpFastTask);
        MAIN_HANDLER.removeCallbacks(holder.followUpSlowTask);
        MAIN_HANDLER.postDelayed(holder.followUpFastTask, FOLLOW_UP_FAST_MS);
        MAIN_HANDLER.postDelayed(holder.followUpSlowTask, FOLLOW_UP_SLOW_MS);
    }

    private void stopSync(Activity activity, boolean removeHolder) {
        ActivitySyncHolder holder;
        synchronized (HOLDERS) {
            holder = removeHolder ? HOLDERS.remove(activity) : HOLDERS.get(activity);
        }
        if (holder != null) {
            holder.resumed = false;
            MAIN_HANDLER.removeCallbacks(holder.periodicTask);
            MAIN_HANDLER.removeCallbacks(holder.followUpFastTask);
            MAIN_HANDLER.removeCallbacks(holder.followUpSlowTask);
        }
    }

    private ActivitySyncHolder getOrCreateHolder(Activity activity) {
        synchronized (HOLDERS) {
            ActivitySyncHolder holder = HOLDERS.get(activity);
            if (holder == null) {
                holder = new ActivitySyncHolder(activity);
                HOLDERS.put(activity, holder);
            }
            return holder;
        }
    }

    private Activity findOwnerSmallScreenActivity(Object control) {
        if (control == null || meterMapControlField == null) {
            return null;
        }
        synchronized (HOLDERS) {
            for (Map.Entry<Activity, ActivitySyncHolder> entry : HOLDERS.entrySet()) {
                Activity activity = entry.getKey();
                if (!isActivityAlive(activity)) {
                    continue;
                }
                if (readMeterMapControl(activity) == control) {
                    return activity;
                }
            }
        }
        return null;
    }

    private Object readMeterMapControl(Activity activity) {
        if (meterMapControlField == null || activity == null) {
            return null;
        }
        try {
            return meterMapControlField.get(activity);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Boolean readControlNight(Object control) {
        if (control == null) {
            return null;
        }
        try {
            return XposedHelpers.getBooleanField(control, "isMeterNight");
        } catch (Throwable ignored) {
            return null;
        }
    }

    private int readMeterDayNightStatus() {
        try {
            Object platformUtils = XposedHelpers.callStaticMethod(platformUtilsClass, "getInstance");
            if (platformUtils == null) {
                return 0;
            }
            return (Integer) XposedHelpers.callMethod(platformUtils, "getMeterDayNigntStatus");
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private int readMeterSmallScreenMask() {
        try {
            Object platformUtils = XposedHelpers.callStaticMethod(platformUtilsClass, "getInstance");
            if (platformUtils == null) {
                return 0;
            }
            return (Integer) XposedHelpers.callMethod(platformUtils, "getMeterSmallScreenMask");
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private void setNightExtra(boolean isNight) {
        try {
            XposedHelpers.callStaticMethod(nightModeGlobalClass, "setNightExtra", isNight);
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    private static Set<Integer> queryAllowedInstrumentFeatures(Class<?> featuresMapClass) {
        if (featuresMapClass == null) {
            return null;
        }
        try {
            Object result = XposedHelpers.callStaticMethod(
                    featuresMapClass,
                    "getFeatureIdsFromDevice",
                    InstrumentFeaturePatcher.DEVICE_TYPE_INSTRUMENT);
            if (result instanceof Set) {
                return (Set<Integer>) result;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Field findFieldByType(Class<?> owner, Class<?> fieldType) {
        if (owner == null || fieldType == null) {
            return null;
        }
        for (Class<?> current = owner; current != null && current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (fieldType.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    return field;
                }
            }
        }
        return null;
    }

    private static Field findIntFieldIfExists(Class<?> owner, String fieldName) {
        try {
            Field field = owner.getDeclaredField(fieldName);
            if (field.getType() == int.class) {
                field.setAccessible(true);
                return field;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean isActivityAlive(Activity activity) {
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }

    private final class ActivitySyncHolder {
        final WeakReference<Activity> activityRef;
        final MeterDayNightPolicy.SyncState state = new MeterDayNightPolicy.SyncState();
        volatile boolean resumed;
        final Runnable periodicTask;
        final Runnable followUpFastTask;
        final Runnable followUpSlowTask;

        ActivitySyncHolder(Activity activity) {
            this.activityRef = new WeakReference<>(activity);
            this.periodicTask = new Runnable() {
                @Override
                public void run() {
                    Activity current = activityRef.get();
                    if (!resumed || !isActivityAlive(current)) {
                        return;
                    }
                    try {
                        syncFromInstrumentOnMainThread(current, ActivitySyncHolder.this);
                    } catch (Throwable error) {
                        XposedBridge.log(LOG_PREFIX + "periodic sync failed");
                        XposedBridge.log(error);
                    }
                    if (resumed && isActivityAlive(current)) {
                        MAIN_HANDLER.postDelayed(this, PERIODIC_SYNC_MS);
                    }
                }
            };
            this.followUpFastTask = this::runFollowUp;
            this.followUpSlowTask = this::runFollowUp;
        }

        private void runFollowUp() {
            Activity current = activityRef.get();
            if (!isActivityAlive(current)) {
                return;
            }
            try {
                syncFromInstrumentOnMainThread(current, this);
            } catch (Throwable error) {
                XposedBridge.log(LOG_PREFIX + "follow-up sync failed");
                XposedBridge.log(error);
            }
        }
    }
}
