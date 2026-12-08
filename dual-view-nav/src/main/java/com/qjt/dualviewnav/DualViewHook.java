package com.qjt.dualviewnav;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Installs all LSPosed hooks inside com.byd.launchermap for Scheme A dual-view navigation:
 * 1. PrepareLayerStyleMapImpl route style patch for EX_2 (surfaceViewId = 3)
 * 2. RenderHub guard so EX_2 never clobbers cluster EX_1 sMeterEngine
 * 3. PhudMapActivity conflict guard
 * 4. NaviController.onUpdateNaviInfo cache for remaining-route 2D overview
 * 5. LaneControl / projection hooks aligning left 3D lane guidance to leftWidth
 * 6. MainActivity + Fragment + NightModeGlobal lifecycle orchestration
 */
final class DualViewHook {
    private static final String LOG = "DualViewNav[Hook]: ";
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final WeakHashMap<Activity, DualViewCoordinator> COORDINATORS = new WeakHashMap<>();
    private static final AtomicBoolean PHUD_ACTIVE = new AtomicBoolean(false);

    private static volatile DualViewCoordinator activeCoordinator;
    private static volatile ArrayList<?> latestNaviInfoList;

    private final ClassLoader cl;

    private DualViewHook(ClassLoader cl) {
        this.cl = cl;
    }

    static void install(ClassLoader cl) {
        new DualViewHook(cl).installAll();
    }

    static boolean isPhudActive() {
        return PHUD_ACTIVE.get();
    }

    static ArrayList<?> getLatestNaviInfoList() {
        return latestNaviInfoList;
    }

    static void clearLatestNaviInfoList() {
        latestNaviInfoList = null;
    }

    static DualViewConfig getCurrentConfig(Context context) {
        DualViewCoordinator coord = activeCoordinator;
        if (coord != null) {
            return coord.getCurrentConfig();
        }
        return context != null ? DualViewConfigStore.loadInTargetApp(context) : DualViewConfig.defaults();
    }

    static void onInMapConfigChanged(DualViewConfig newConfig) {
        if (newConfig == null) {
            return;
        }
        MAIN_HANDLER.post(() -> {
            DualViewCoordinator coord = activeCoordinator;
            if (coord != null) {
                coord.applyConfigLive(newConfig);
            }
        });
    }

    private void installAll() {
        hookPrepareLayerStyleForEx2();
        hookRenderHubGuard();
        hookPhudGuard();
        hookNaviInfoTracker();
        hookLeftLaneGeometry();
        hookNightModeSync();
        hookFragmentTransitions();
        hookMainActivity();
        hookDebugSettingsPage();
        XposedBridge.log(LOG + "hooks installed for " + DualViewConfig.TARGET_PACKAGE);
    }

    /**
     * BYD 910's PrepareLayerStyleMapImpl.getRouteStyleJsonPrimary only resolves route style JSON
     * for surfaceViewId 1, 2, and 4 — omitting EX_2 (3) and returning "EMPTY".
     * Intercepting surfaceViewId == 3 routes it through the main route style JSON with head-unit
     * day/night state so EX_2 renders full colored TMC navigation routes identically to MAIN.
     */
    private void hookPrepareLayerStyleForEx2() {
        try {
            Class<?> styleMapCls = XposedHelpers.findClass(
                    "com.autosdk.layerstyle.PrepareLayerStyleMapImpl", cl);
            Class<?> layerItemCls = XposedHelpers.findClass(
                    "com.autonavi.gbl.map.layer.LayerItem", cl);
            Class<?> colorModeCls = XposedHelpers.findClass("com.autonavi.skin.ColorModeGlobal", cl);
            Class<?> nightModeCls = XposedHelpers.findClass("com.autonavi.skin.NightModeGlobal", cl);
            Class<?> fileUtilsCls = XposedHelpers.findClass(
                    "com.autosdk.bussiness.common.utils.FileUtils", cl);
            Class<?> g0Cls = XposedHelpers.findClass("k.e.d.g0", cl);
            Class<?> styleUtilCls = XposedHelpers.findClass("k.e.l.f.e", cl);
            Class<?> drawParamCls = XposedHelpers.findClass(
                    "com.autonavi.gbl.map.layer.model.RouteLayerDrawParam", cl);

            final Method secondaryMethod = XposedHelpers.findMethodExact(
                    styleMapCls,
                    "getRouteStyleJsonSecondary",
                    styleUtilCls,
                    styleUtilCls,
                    drawParamCls,
                    boolean.class,
                    int.class);
            secondaryMethod.setAccessible(true);

            XposedHelpers.findAndHookMethod(
                    styleMapCls,
                    "getRouteStyleJsonPrimary",
                    layerItemCls,
                    int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                int surfaceId = XposedHelpers.getIntField(param.thisObject, "mSurfaceViewID");
                                if (surfaceId != SecondaryMapEngine.SURFACE_VIEW_ID_EX_2) {
                                    return;
                                }
                                int bizType = (Integer) param.args[1];
                                boolean isRoute = (bizType == 6009);
                                boolean isEagle = (bizType == 6011);
                                if (!isRoute && !isEagle) {
                                    return;
                                }

                                Object layerItem = param.args[0];
                                Object routeDrawParam = XposedHelpers.callMethod(layerItem, "getRouteDrawParam");
                                Object colorMgr = XposedHelpers.callStaticMethod(colorModeCls, "getInstance");
                                boolean colorOn = colorMgr != null
                                        && (Boolean) XposedHelpers.callMethod(colorMgr, "isColorOn");
                                boolean isNight = (Boolean) XposedHelpers.callStaticMethod(
                                        nightModeCls, "isNightMode");
                                Object appCtx = XposedHelpers.callStaticMethod(g0Cls, "a");

                                String mainField = colorOn ? "mRouteColorMainJsonUtil" : "mRouteNormalMainJsonUtil";
                                String eagleField = colorOn ? "mRouteColorEagleJsonUtil" : "mRouteNormalEagleJsonUtil";
                                String mainPath = colorOn
                                        ? "blRes/DefaultTheme/LayerAsset/Device_1/route_path_layer/Style_Color.json"
                                        : "blRes/DefaultTheme/LayerAsset/Device_1/route_path_layer/Style.json";
                                String eaglePath = colorOn
                                        ? "blRes/DefaultTheme/LayerAsset/Device_1/route_eagle_path_layer/Style_Color.json"
                                        : "blRes/DefaultTheme/LayerAsset/Device_1/route_eagle_path_layer/Style.json";

                                Object mainUtil = XposedHelpers.getObjectField(param.thisObject, mainField);
                                if (mainUtil == null && isRoute && appCtx != null) {
                                    String json = (String) XposedHelpers.callStaticMethod(
                                            fileUtilsCls, "getFileStringFromAssets", appCtx, mainPath);
                                    mainUtil = XposedHelpers.newInstance(styleUtilCls, json);
                                    XposedHelpers.setObjectField(param.thisObject, mainField, mainUtil);
                                }
                                Object eagleUtil = XposedHelpers.getObjectField(param.thisObject, eagleField);
                                if (eagleUtil == null && isEagle && appCtx != null) {
                                    String json = (String) XposedHelpers.callStaticMethod(
                                            fileUtilsCls, "getFileStringFromAssets", appCtx, eaglePath);
                                    eagleUtil = XposedHelpers.newInstance(styleUtilCls, json);
                                    XposedHelpers.setObjectField(param.thisObject, eagleField, eagleUtil);
                                }

                                Object result = secondaryMethod.invoke(
                                        param.thisObject, mainUtil, eagleUtil, routeDrawParam, isNight, surfaceId);
                                param.setResult(result);
                            } catch (Throwable error) {
                                XposedBridge.log(LOG + "EX_2 route style resolution failed");
                                XposedBridge.log(error);
                            }
                        }
                    });
        } catch (Throwable error) {
            XposedBridge.log(LOG + "hookPrepareLayerStyleForEx2 failed");
            XposedBridge.log(error);
        }
    }

    /**
     * Prevents EX_2 (engineId = 5) from overwriting RenderHub.sMeterEngine (which belongs to cluster EX_1).
     */
    private void hookRenderHubGuard() {
        try {
            Class<?> renderHubCls = XposedHelpers.findClassIfExists("com.byd.lane.RenderHub", cl);
            Class<?> mapViewCls = XposedHelpers.findClassIfExists("com.autonavi.gbl.map.MapView", cl);
            if (renderHubCls == null || mapViewCls == null) {
                return;
            }
            XposedHelpers.findAndHookMethod(
                    renderHubCls,
                    "onMeterMapViewCreated",
                    mapViewCls,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            Object mapView = param.args[0];
                            if (mapView == null) {
                                return;
                            }
                            try {
                                int engineId = (Integer) XposedHelpers.callMethod(mapView, "getEngineId");
                                if (engineId == SecondaryMapEngine.ENGINE_ID_EX_2) {
                                    param.setResult(null);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
        } catch (Throwable error) {
            XposedBridge.log(LOG + "hookRenderHubGuard skipped: " + error.getMessage());
        }
    }

    private void hookPhudGuard() {
        try {
            Class<?> phudCls = XposedHelpers.findClassIfExists("com.byd.automap.phud.PhudMapActivity", cl);
            if (phudCls == null) {
                return;
            }
            XposedHelpers.findAndHookMethod(phudCls, "onCreate", Bundle.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    PHUD_ACTIVE.set(true);
                    notifyCoordinatorLayoutChanged();
                }
            });
            XposedHelpers.findAndHookMethod(phudCls, "onDestroy", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    PHUD_ACTIVE.set(false);
                    notifyCoordinatorLayoutChanged();
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private void hookNaviInfoTracker() {
        try {
            Class<?> naviCtrlCls = XposedHelpers.findClass("com.autosdk.bussiness.navi.NaviController", cl);
            XposedHelpers.findAndHookMethod(
                    naviCtrlCls,
                    "onUpdateNaviInfo",
                    ArrayList.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object arg = param.args[0];
                            if (arg instanceof ArrayList) {
                                ArrayList<?> list = (ArrayList<?>) arg;
                                if (!list.isEmpty()) {
                                    latestNaviInfoList = new ArrayList<>(list);
                                }
                            }
                        }
                    });
        } catch (Throwable error) {
            XposedBridge.log(LOG + "hookNaviInfoTracker skipped: " + error.getMessage());
        }
    }

    /**
     * Keeps left-pane 3D lane rendering rects and camera projectionX aligned with the shrunk left pane.
     */
    private void hookLeftLaneGeometry() {
        try {
            Class<?> laneCtrlCls = XposedHelpers.findClassIfExists(
                    "com.autosdk.drive.navi.presenter.LaneControl", cl);
            if (laneCtrlCls != null) {
                XposedHelpers.findAndHookMethod(laneCtrlCls, "y", boolean.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        DualViewCoordinator coord = activeCoordinator;
                        if (coord != null && coord.isDualActive()) {
                            coord.applyLeftLaneLogicRects(
                                    coord.getCurrentLeftWidth(), coord.getCurrentTotalHeight());
                        }
                    }
                });
            }
        } catch (Throwable error) {
            XposedBridge.log(LOG + "LaneControl.y hook skipped: " + error.getMessage());
        }

        try {
            Class<?> projCls = XposedHelpers.findClassIfExists("k.e.g.g2.n.b", cl);
            if (projCls != null) {
                XC_MethodHook projAdjustHook = new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        DualViewCoordinator coord = activeCoordinator;
                        if (coord != null && coord.isDualActive()) {
                            Object res = param.getResult();
                            if (res instanceof float[]) {
                                param.setResult(DualViewLayoutMath.adjustLeftProjection((float[]) res, true));
                            }
                        }
                    }
                };
                XposedHelpers.findAndHookMethod(projCls, "f", projAdjustHook);
                XposedHelpers.findAndHookMethod(projCls, "d", int.class, projAdjustHook);
            }
        } catch (Throwable error) {
            XposedBridge.log(LOG + "projection hook skipped: " + error.getMessage());
        }
    }

    private void hookNightModeSync() {
        try {
            Class<?> nightModeCls = XposedHelpers.findClass("com.autonavi.skin.NightModeGlobal", cl);
            XposedHelpers.findAndHookMethod(
                    nightModeCls,
                    "setNightMode",
                    boolean.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            final boolean isNight = (Boolean) param.args[0];
                            MAIN_HANDLER.post(() -> {
                                DualViewCoordinator coord = activeCoordinator;
                                if (coord != null) {
                                    coord.onDayNightChanged(isNight);
                                }
                            });
                        }
                    });
        } catch (Throwable error) {
            XposedBridge.log(LOG + "NightModeGlobal hook skipped: " + error.getMessage());
        }
    }

    private void hookFragmentTransitions() {
        try {
            final Class<?> baseFragCls = XposedHelpers.findClassIfExists(
                    "com.autosdk.framework.fragmentcontainer.BaseFragment", cl);
            Class<?> androidFragCls = XposedHelpers.findClassIfExists(
                    "androidx.fragment.app.Fragment", cl);
            if (baseFragCls == null || androidFragCls == null) {
                return;
            }
            XC_MethodHook notifyHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!baseFragCls.isInstance(param.thisObject)) {
                        return;
                    }
                    DualViewCoordinator coord = activeCoordinator;
                    if (coord != null) {
                        coord.onFragmentStateChanged();
                    }
                }
            };
            XposedHelpers.findAndHookMethod(androidFragCls, "onResume", notifyHook);
            XposedHelpers.findAndHookMethod(androidFragCls, "onHiddenChanged", boolean.class, notifyHook);
            XposedHelpers.findAndHookMethod(androidFragCls, "onDestroy", notifyHook);
        } catch (Throwable error) {
            XposedBridge.log(LOG + "Fragment transition hooks skipped: " + error.getMessage());
        }
    }

    private void hookMainActivity() {
        Class<?> mainActCls = XposedHelpers.findClassIfExists("com.byd.automap.activity.MainActivity", cl);
        if (mainActCls == null) {
            XposedBridge.log(LOG + "MainActivity not found");
            return;
        }

        safeHook(mainActCls, "initMap", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Activity activity = (Activity) param.thisObject;
                DualViewCoordinator coord = getOrCreateCoordinator(activity);
                coord.onMapReady();
            }
        });

        safeHook(mainActCls, "permissionsResultSuccess", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Activity activity = (Activity) param.thisObject;
                DualViewCoordinator coord = getOrCreateCoordinator(activity);
                coord.onMapReady();
            }
        });

        safeHook(mainActCls, "onResume", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Activity activity = (Activity) param.thisObject;
                DualViewCoordinator coord = getOrCreateCoordinator(activity);
                activeCoordinator = coord;
                coord.onResume();
            }
        });

        safeHook(mainActCls, "onStop", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                DualViewCoordinator coord = getCoordinator((Activity) param.thisObject);
                if (coord != null) {
                    coord.onStop();
                }
            }
        });

        safeHook(mainActCls, "onConfigurationChanged", Configuration.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                DualViewCoordinator coord = getCoordinator((Activity) param.thisObject);
                if (coord != null) {
                    coord.onConfigurationOrLayoutChanged();
                }
            }
        });

        XC_MethodHook multiWindowHook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                DualViewCoordinator coord = getCoordinator((Activity) param.thisObject);
                if (coord != null) {
                    coord.onConfigurationOrLayoutChanged();
                }
            }
        };
        safeHook(mainActCls, "onMultiWindowModeChanged", boolean.class, multiWindowHook);
        safeHook(mainActCls, "onMultiWindowModeChanged", boolean.class, Configuration.class, multiWindowHook);

        safeHook(mainActCls, "onDestroy", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                Activity activity = (Activity) param.thisObject;
                DualViewCoordinator coord;
                synchronized (COORDINATORS) {
                    coord = COORDINATORS.remove(activity);
                }
                if (coord != null) {
                    if (activeCoordinator == coord) {
                        activeCoordinator = null;
                    }
                    coord.onDestroy();
                }
                latestNaviInfoList = null;
            }
        });
    }

    /**
     * Injects DualViewDebugCard directly into 910's built-in DebugSettingsPage (设置 -> Debug)
     * so users can toggle and tune dual-view navigation inside the map without switching apps.
     */
    private void hookDebugSettingsPage() {
        Class<?> debugCls = XposedHelpers.findClassIfExists("com.byd.lane.DebugSettingsPage", cl);
        if (debugCls == null) {
            XposedBridge.log(LOG + "com.byd.lane.DebugSettingsPage not found; in-map debug card skipped");
            return;
        }

        safeHook(debugCls, "ensureOverlay", View.class, Context.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    Object ov = XposedHelpers.getStaticObjectField(debugCls, "overlay");
                    if (ov instanceof View) {
                        DualViewDebugCard.installIntoOverlay((View) ov, cl);
                    }
                } catch (Throwable error) {
                    XposedBridge.log(LOG + "DebugSettingsPage.ensureOverlay inject failed: " + error.getMessage());
                }
            }
        });

        safeHook(debugCls, "show", Context.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    Object ov = XposedHelpers.getStaticObjectField(debugCls, "overlay");
                    if (ov instanceof View) {
                        DualViewDebugCard.installIntoOverlay((View) ov, cl);
                    }
                    DualViewDebugCard.refreshFromLiveConfig();
                } catch (Throwable ignored) {
                }
            }
        });

        safeHook(debugCls, "applyTheme", boolean.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.args != null && param.args.length > 0 && param.args[0] instanceof Boolean) {
                    DualViewDebugCard.applyTheme((Boolean) param.args[0]);
                }
            }
        });

        safeHook(debugCls, "reset", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                DualViewDebugCard.reset();
            }
        });
    }

    private static void safeHook(Class<?> cls, String methodName, Object... parameterTypesAndCallback) {
        try {
            XposedHelpers.findAndHookMethod(cls, methodName, parameterTypesAndCallback);
        } catch (Throwable error) {
            XposedBridge.log(LOG + "hook " + cls.getSimpleName() + "." + methodName + " skipped: " + error.getMessage());
        }
    }

    private DualViewCoordinator getOrCreateCoordinator(Activity activity) {
        synchronized (COORDINATORS) {
            DualViewCoordinator coord = COORDINATORS.get(activity);
            if (coord == null) {
                coord = new DualViewCoordinator(activity, cl);
                COORDINATORS.put(activity, coord);
            }
            activeCoordinator = coord;
            return coord;
        }
    }

    private static DualViewCoordinator getCoordinator(Activity activity) {
        synchronized (COORDINATORS) {
            return COORDINATORS.get(activity);
        }
    }

    private static void notifyCoordinatorLayoutChanged() {
        MAIN_HANDLER.post(() -> {
            DualViewCoordinator coord = activeCoordinator;
            if (coord != null) {
                coord.onConfigurationOrLayoutChanged();
            }
        });
    }
}
