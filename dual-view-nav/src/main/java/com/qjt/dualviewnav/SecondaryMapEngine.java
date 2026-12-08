package com.qjt.dualviewnav;

import android.app.Activity;
import android.content.Context;
import android.location.Location;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Owns the independent EX_2 (surfaceViewId = 3, deviceId = 2, engineId = 5) secondary MapSurfaceView
 * rendered on the right half of MainActivity for 2D lookahead / full-route overview navigation.
 *
 * Intentionally avoids MeterMapView/MeterMapControl (which store a static surfaceId = 2) so the
 * instrument cluster EX_1 engine remains 100% isolated.
 */
final class SecondaryMapEngine {
    static final int SURFACE_VIEW_ID_EX_2 = 3;
    static final int DEVICE_ID_EX_2 = 2;
    static final int ENGINE_ID_EX_2 = 5;

    private static final String LOG = "DualViewNav[EX2]: ";
    private static final long OVERVIEW_REFRESH_MS = 15_000L;
    private static final float[] CAR_SCALE_2D = {
            0.84f, 0.84f, 0.84f, 0.84f, 0.84f, 0.84f, 0.84f,
            0.84f, 0.84f, 0.84f, 0.84f, 0.84f, 0.84f, 0.84f,
            0.84f, 0.84f, 0.84f, 0.84f, 0.84f, 0.84f, 0.84f
    };

    interface Listener {
        void onNaviStateChanged(boolean inNavi);
        void onUserInteractionChanged(boolean userExploring);
        void onModeChangedByGesture(int newMode);
    }

    private final Activity activity;
    private final ClassLoader cl;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Listener listener;

    private SurfaceView surfaceView;
    private Object mapView;
    private Object mapDevice;
    private Object meterDeviceObserver;
    private Object mapLayer;
    private Object drivingLayer;
    private Object routeListenerProxy;
    private Object navStopListenerProxy;

    private Object cachedRouteData;
    private long lastPathId = -1L;
    private int currentMode = DualViewConfig.MODE_2D_FOLLOW;
    private float currentZoom = DualViewConfig.DEFAULT_RIGHT_ZOOM;
    private int currentFps = DualViewConfig.DEFAULT_RIGHT_FPS;
    private int recenterDelaySec = DualViewConfig.DEFAULT_RECENTER_SEC;
    private int surfaceWidth;
    private int surfaceHeight;
    private boolean initialized;
    private boolean paused;
    private boolean userExploring;
    private boolean lastIsNight;
    private GestureDetector doubleTapDetector;

    private final Runnable recenterTask = this::onRecenterTimeout;

    private void onRecenterTimeout() {
        userExploring = false;
        if (listener != null) {
            listener.onUserInteractionChanged(false);
        }
        applyCameraMode(true);
    }

    private final Runnable overviewRefreshTask = new Runnable() {
        @Override
        public void run() {
            if (!initialized || paused) {
                return;
            }
            if (currentMode == DualViewConfig.MODE_OVERVIEW && !userExploring && isNaviActive()) {
                applyOverviewCamera(true);
                mainHandler.postDelayed(this, OVERVIEW_REFRESH_MS);
            }
        }
    };

    SecondaryMapEngine(Activity activity, ClassLoader cl, Listener listener) {
        this.activity = activity;
        this.cl = cl;
        this.listener = listener;
    }

    boolean isInitialized() {
        return initialized && surfaceView != null;
    }

    boolean isUserExploring() {
        return userExploring;
    }

    int getCurrentMode() {
        return currentMode;
    }

    float getCurrentZoom() {
        return currentZoom;
    }

    /**
     * Checks whether EX_2 is already occupied by an active PhudMapActivity.
     */
    boolean hasExternalPhudConflict() {
        return DualViewHook.isPhudActive();
    }

    boolean attachTo(FrameLayout container, int width, int height, DualViewConfig config) {
        if (container == null || width <= 0 || height <= 0 || hasExternalPhudConflict()) {
            return false;
        }
        currentMode = config.rightMode;
        currentZoom = config.rightZoomLevel;
        currentFps = config.rightFps;
        recenterDelaySec = config.recenterDelaySec;
        surfaceWidth = width;
        surfaceHeight = height;

        if (initialized && surfaceView != null) {
            if (surfaceView.getParent() != container) {
                ViewGroup oldParent = (ViewGroup) surfaceView.getParent();
                if (oldParent != null) {
                    oldParent.removeView(surfaceView);
                }
                container.addView(surfaceView, 0, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            resumeRendering();
            updateViewportAndScale(width, height);
            syncDayNightStyle(readMainNightMode(), isNaviActive());
            syncActiveRouteIfNeeded(false);
            applyCameraMode(false);
            return true;
        }

        try {
            Object mapController = getMapController();
            if (mapController == null) {
                XposedBridge.log(LOG + "MapController unavailable");
                return false;
            }

            Class<?> surfaceViewCls = XposedHelpers.findClass(
                    "com.autonavi.gbl.map.adapter.MapSurfaceView", cl);
            SurfaceView sv = (SurfaceView) XposedHelpers.newInstance(surfaceViewCls, activity);

            lastIsNight = readMainNightMode();
            Object glAttr = XposedHelpers.callMethod(sv, "getGLSurfaceAttribute");
            if (glAttr != null) {
                XposedHelpers.setIntField(glAttr, "initColor", lastIsNight ? 0xFF141B24 : 0xFFE8EDF2);
                XposedHelpers.setBooleanField(glAttr, "isNeedInitDraw", true);
            }

            // Initialize MapDevice (deviceId=2) + MapView (engineId=5) before adding to ViewGroup
            // so MapSurfaceView.surfaceCreated sees mDefaultDevice != null immediately.
            initDeviceAndMapView(mapController, sv, width, height);
            mapView = XposedHelpers.callMethod(mapController, "getMapView", SURFACE_VIEW_ID_EX_2);
            if (mapView == null) {
                XposedBridge.log(LOG + "getMapView(EX_2) returned null after init");
                return false;
            }
            mapDevice = XposedHelpers.callMethod(mapController, "getMapDevice", mapView);
            if (mapDevice == null) {
                XposedBridge.log(LOG + "getMapDevice(EX_2) returned null");
                return false;
            }

            ensureLayerControllerInitialized();
            attachDeviceObserver(mapDevice, mapView);
            applyFpsBudget(currentFps);
            configure2dBaseMap(mapController, width, height);
            applyMapTheme(mapController);
            initLayersAndCar();
            registerNavigationListeners();

            doubleTapDetector = new GestureDetector(activity, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDoubleTap(MotionEvent e) {
                    if (!initialized) {
                        return false;
                    }
                    // Official minimalist UX: double-tapping the right pane toggles 2D lookahead <-> full overview.
                    currentMode = (currentMode == DualViewConfig.MODE_OVERVIEW)
                            ? DualViewConfig.MODE_2D_FOLLOW
                            : DualViewConfig.MODE_OVERVIEW;
                    userExploring = false;
                    mainHandler.removeCallbacks(recenterTask);
                    if (listener != null) {
                        listener.onUserInteractionChanged(false);
                        listener.onModeChangedByGesture(currentMode);
                    }
                    applyCameraMode(true);
                    return true;
                }
            });

            sv.setOnTouchListener((v, event) -> {
                if (doubleTapDetector != null) {
                    doubleTapDetector.onTouchEvent(event);
                }
                handleTouchEvent(event);
                return false; // Let MapSurfaceView.onTouchEvent drive native pan/pinch gestures.
            });

            sv.getHolder().addCallback(new SurfaceHolder.Callback() {
                @Override
                public void surfaceCreated(SurfaceHolder holder) {
                    mainHandler.postDelayed(() -> {
                        if (!initialized || paused) {
                            return;
                        }
                        applyFpsBudget(currentFps);
                        syncDayNightStyle(readMainNightMode(), isNaviActive());
                        syncActiveRouteIfNeeded(true);
                        applyCameraMode(false);
                    }, 180L);
                }

                @Override
                public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
                    if (w > 0 && h > 0) {
                        surfaceWidth = w;
                        surfaceHeight = h;
                        mainHandler.postDelayed(() -> {
                            if (!initialized || paused) {
                                return;
                            }
                            updateViewportAndScale(w, h);
                            applyCameraMode(false);
                        }, 150L);
                    }
                }

                @Override
                public void surfaceDestroyed(SurfaceHolder holder) {
                    // MapSurfaceView handles detachSurfaceFromDevice automatically.
                }
            });

            surfaceView = sv;
            container.removeAllViews();
            container.addView(sv, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            XposedHelpers.callMethod(mapDevice, "renderResume");
            initialized = true;
            paused = false;

            boolean inNavi = isNaviActive();
            syncDayNightStyle(lastIsNight, inNavi);
            syncActiveRouteIfNeeded(true);
            applyCameraMode(false);
            XposedBridge.log(LOG + "EX_2 initialized (" + width + "x" + height + ", inNavi=" + inNavi + ")");
            return true;
        } catch (Throwable error) {
            XposedBridge.log(LOG + "attachTo failed");
            XposedBridge.log(error);
            return false;
        }
    }

    void updateConfig(DualViewConfig config) {
        if (config == null) {
            return;
        }
        boolean modeChanged = (currentMode != config.rightMode);
        boolean zoomChanged = Math.abs(currentZoom - config.rightZoomLevel) > 0.05f;
        boolean fpsChanged = (currentFps != config.rightFps);

        currentMode = config.rightMode;
        currentZoom = config.rightZoomLevel;
        currentFps = config.rightFps;
        recenterDelaySec = config.recenterDelaySec;

        if (!initialized) {
            return;
        }
        if (fpsChanged) {
            applyFpsBudget(currentFps);
        }
        if (modeChanged || zoomChanged) {
            userExploring = false;
            mainHandler.removeCallbacks(recenterTask);
            if (listener != null) {
                listener.onUserInteractionChanged(false);
            }
            applyCameraMode(true);
        }
    }

    void cycleMode() {
        currentMode = DualViewConfig.nextRightMode(currentMode);
        userExploring = false;
        mainHandler.removeCallbacks(recenterTask);
        if (listener != null) {
            listener.onUserInteractionChanged(false);
        }
        applyCameraMode(true);
    }

    void recenterNow() {
        userExploring = false;
        mainHandler.removeCallbacks(recenterTask);
        if (listener != null) {
            listener.onUserInteractionChanged(false);
        }
        applyCameraMode(true);
    }

    void zoomBy(float delta) {
        if (!initialized) {
            return;
        }
        try {
            Object mapController = getMapController();
            if (mapController == null) {
                return;
            }
            if (currentMode == DualViewConfig.MODE_OVERVIEW) {
                // Switch out of overview lock if user manually zooms with +/- buttons.
                exitPreviewIfNeeded();
                Object rawLevel = XposedHelpers.callMethod(mapController, "getZoomLevel", SURFACE_VIEW_ID_EX_2);
                float level = rawLevel instanceof Number ? ((Number) rawLevel).floatValue() : currentZoom;
                float next = DualViewConfig.clampFloat(
                        level + delta, DualViewConfig.MIN_RIGHT_ZOOM, DualViewConfig.MAX_RIGHT_ZOOM, currentZoom);
                XposedHelpers.callMethod(mapController, "setZoomLevel", SURFACE_VIEW_ID_EX_2, next);
                scheduleAutoRecenter();
            } else {
                currentZoom = DualViewConfig.clampFloat(
                        currentZoom + delta, DualViewConfig.MIN_RIGHT_ZOOM, DualViewConfig.MAX_RIGHT_ZOOM, currentZoom);
                XposedHelpers.callMethod(mapController, "setZoomLevel", SURFACE_VIEW_ID_EX_2, currentZoom);
                XposedHelpers.callMethod(mapController, "refresh", SURFACE_VIEW_ID_EX_2);
            }
        } catch (Throwable error) {
            XposedBridge.log(LOG + "zoomBy failed: " + error.getMessage());
        }
    }

    void onDayNightChanged(boolean isNight) {
        if (!initialized) {
            return;
        }
        lastIsNight = isNight;
        syncDayNightStyle(isNight, isNaviActive());
    }

    void pauseRendering() {
        paused = true;
        mainHandler.removeCallbacks(recenterTask);
        mainHandler.removeCallbacks(overviewRefreshTask);
        if (!initialized || mapDevice == null) {
            return;
        }
        try {
            XposedHelpers.callMethod(mapDevice, "setRenderFpsByMode", 0, 1);
            XposedHelpers.callMethod(mapDevice, "setRenderFpsByMode", 1, 1);
            XposedHelpers.callMethod(mapDevice, "renderPause");
        } catch (Throwable ignored) {
        }
    }

    void resumeRendering() {
        paused = false;
        if (!initialized || mapDevice == null) {
            return;
        }
        try {
            applyFpsBudget(currentFps);
            XposedHelpers.callMethod(mapDevice, "renderResume");
            Object mapController = getMapController();
            if (mapController != null) {
                XposedHelpers.callMethod(mapController, "refresh", SURFACE_VIEW_ID_EX_2);
            }
            if (currentMode == DualViewConfig.MODE_OVERVIEW && !userExploring && isNaviActive()) {
                mainHandler.removeCallbacks(overviewRefreshTask);
                mainHandler.postDelayed(overviewRefreshTask, OVERVIEW_REFRESH_MS);
            }
        } catch (Throwable ignored) {
        }
    }

    void destroy() {
        mainHandler.removeCallbacksAndMessages(null);
        paused = true;
        initialized = false;
        unregisterNavigationListeners();

        try {
            if (drivingLayer != null) {
                XposedHelpers.callMethod(drivingLayer, "setGuideRouteControlVisible", false);
                XposedHelpers.callMethod(drivingLayer, "setAreaControlVisible", false);
                XposedHelpers.callMethod(drivingLayer, "clearPathsCacheData");
            }
        } catch (Throwable ignored) {
        }

        try {
            if (mapDevice != null && meterDeviceObserver != null) {
                XposedHelpers.callMethod(mapDevice, "removeDeviceObserver", meterDeviceObserver);
                XposedHelpers.callMethod(meterDeviceObserver, "cleanup");
            }
        } catch (Throwable ignored) {
        }
        meterDeviceObserver = null;

        try {
            if (mapDevice != null) {
                XposedHelpers.callMethod(mapDevice, "renderPause");
            }
        } catch (Throwable ignored) {
        }

        try {
            if (surfaceView != null) {
                Object dev = XposedHelpers.callMethod(surfaceView, "getDefaultDevice");
                if (dev != null) {
                    XposedHelpers.callMethod(dev, "detachSurfaceFromDevice");
                }
                XposedHelpers.callMethod(surfaceView, "setDefaultDevice", new Class<?>[] {
                        XposedHelpers.findClass("com.autonavi.gbl.map.MapDevice", cl)}, new Object[] {null});
                XposedHelpers.callMethod(surfaceView, "setDefaultMapView", new Class<?>[] {
                        XposedHelpers.findClass("com.autonavi.gbl.map.MapView", cl)}, new Object[] {null});
                Object mapController = getMapController();
                if (mapController != null) {
                    XposedHelpers.callMethod(mapController, "removeSurfaceViewFromList", surfaceView);
                }
                ViewGroup parent = (ViewGroup) surfaceView.getParent();
                if (parent != null) {
                    parent.removeView(surfaceView);
                }
            }
        } catch (Throwable error) {
            XposedBridge.log(LOG + "destroy surface cleanup error: " + error.getMessage());
        }

        surfaceView = null;
        mapView = null;
        mapDevice = null;
        mapLayer = null;
        drivingLayer = null;
        cachedRouteData = null;
        lastPathId = -1L;
    }

    private void initDeviceAndMapView(Object mapController, SurfaceView sv, int width, int height) {
        Class<?> svParamCls = XposedHelpers.findClass("com.autosdk.bussiness.map.SurfaceViewParam", cl);
        Object svParam = XposedHelpers.newInstance(svParamCls);
        XposedHelpers.setLongField(svParam, "x", 0L);
        XposedHelpers.setLongField(svParam, "y", 0L);
        XposedHelpers.setLongField(svParam, "width", width);
        XposedHelpers.setLongField(svParam, "height", height);
        XposedHelpers.setLongField(svParam, "screenWidth", width);
        XposedHelpers.setLongField(svParam, "screenHeight", height);
        XposedHelpers.setObjectField(svParam, "glMapSurface", sv);

        ArrayList<Object> svList = new ArrayList<>(1);
        svList.add(svParam);

        Class<?> initParamCls = XposedHelpers.findClass("com.autosdk.bussiness.map.MapControllerInitParam", cl);
        Object initParam = XposedHelpers.newInstance(initParamCls);
        Context appCtx = activity.getApplicationContext();
        XposedHelpers.setObjectField(initParam, "mContext", appCtx);
        XposedHelpers.setObjectField(initParam, "mStrDataPath", resolveDataPath(appCtx));
        XposedHelpers.setObjectField(initParam, "mSurfaceViewParamArrayList", svList);

        XposedHelpers.callMethod(mapController, "initMeterDeviceMapView", initParam, SURFACE_VIEW_ID_EX_2);
    }

    private void ensureLayerControllerInitialized() {
        Object layerController = getLayerController();
        if (layerController == null) {
            return;
        }
        Object existingDriving = XposedHelpers.callMethod(layerController, "getDrivingLayer", SURFACE_VIEW_ID_EX_2);
        if (existingDriving != null) {
            return;
        }

        Context appCtx = activity.getApplicationContext();
        Class<?> fileUtilsCls = XposedHelpers.findClass("com.autosdk.bussiness.common.utils.FileUtils", cl);
        String styleJson = (String) XposedHelpers.callStaticMethod(
                fileUtilsCls, "getFileStringFromAssets", appCtx, "blRes/DefaultTheme/style_1.json");
        Class<?> styleAnalysisCls = XposedHelpers.findClass("k.e.l.f.e", cl);
        Object styleAnalysis = XposedHelpers.newInstance(styleAnalysisCls, styleJson);

        Class<?> paramImplCls = XposedHelpers.findClass("com.autosdk.layerstyle.PrepareLayerParamImpl", cl);
        Object prepareParam = XposedHelpers.newInstance(
                paramImplCls, 0, ENGINE_ID_EX_2, SURFACE_VIEW_ID_EX_2);

        Class<?> styleMapCls = XposedHelpers.findClass("com.autosdk.layerstyle.PrepareLayerStyleMapImpl", cl);
        Class<?> mapViewCls = XposedHelpers.findClass("com.autonavi.gbl.map.MapView", cl);
        Class<?> prepareParamIface = XposedHelpers.findClass(
                "com.autonavi.gbl.layer.observer.PrepareLayerParam", cl);
        Constructor<?> ctor = XposedHelpers.findConstructorExact(
                styleMapCls, mapViewCls, prepareParamIface, Integer.class, styleAnalysisCls, int.class);
        Object prepareStyle;
        try {
            prepareStyle = ctor.newInstance(mapView, prepareParam, SURFACE_VIEW_ID_EX_2, styleAnalysis, 0);
        } catch (Throwable error) {
            throw new RuntimeException("PrepareLayerStyleMapImpl ctor failed", error);
        }

        Class<?> initParamCls = XposedHelpers.findClass(
                "com.autosdk.bussiness.layer.LayerControllerInitParam", cl);
        Object layerInitParam = XposedHelpers.newInstance(initParamCls);
        XposedHelpers.setObjectField(layerInitParam, "prepareLayerStyle", prepareStyle);
        XposedHelpers.setIntField(layerInitParam, "mSurfaceViewID", SURFACE_VIEW_ID_EX_2);

        ArrayList<Object> params = new ArrayList<>(1);
        params.add(layerInitParam);
        XposedHelpers.callMethod(layerController, "init", params);

        initDynamicLayerOptional(layerController);
        XposedBridge.log(LOG + "LayerController initialized for EX_2");
    }

    private void initDynamicLayerOptional(Object layerController) {
        try {
            Object dynLayer = XposedHelpers.callMethod(layerController, "getDynamicLayer", SURFACE_VIEW_ID_EX_2);
            if (dynLayer == null) {
                return;
            }
            Class<?> helperCls = XposedHelpers.findClass("n.a.d.d", cl);
            Object dynInitParam = XposedHelpers.callStaticMethod(helperCls, "b", 0, SURFACE_VIEW_ID_EX_2);
            if (dynInitParam != null) {
                XposedHelpers.callMethod(dynLayer, "init", dynInitParam);
            }
        } catch (Throwable ignored) {
            // DynamicLayer is optional; route/car/TMC layers do not depend on it.
        }
    }

    private void attachDeviceObserver(Object device, Object view) {
        try {
            Class<?> observerCls = XposedHelpers.findClass(
                    "com.autosdk.bussiness.map.meter.MeterDeviceObserver", cl);
            float[] proj = new float[] {
                    DualViewLayoutMath.RIGHT_FOLLOW_PROJECTION_X,
                    DualViewLayoutMath.RIGHT_FOLLOW_PROJECTION_Y
            };
            meterDeviceObserver = XposedHelpers.newInstance(observerCls, device, view, proj);
            XposedHelpers.callMethod(device, "addDeviceObserver", meterDeviceObserver);
        } catch (Throwable error) {
            XposedBridge.log(LOG + "attachDeviceObserver failed: " + error.getMessage());
        }
    }

    private void applyFpsBudget(int fps) {
        if (mapDevice == null) {
            return;
        }
        int clamped = DualViewConfig.clampInt(fps, DualViewConfig.MIN_RIGHT_FPS, DualViewConfig.MAX_RIGHT_FPS);
        int gestureFps = Math.min(30, Math.max(20, clamped * 2));
        try {
            XposedHelpers.callMethod(mapDevice, "setRenderFpsByMode", 0, clamped);
            XposedHelpers.callMethod(mapDevice, "setRenderFpsByMode", 1, clamped);
            XposedHelpers.callMethod(mapDevice, "setRenderFpsByMode", 2, gestureFps);
            XposedHelpers.callMethod(mapDevice, "setRenderFpsByMode", 3, Math.min(8, clamped));
            XposedHelpers.callMethod(mapDevice, "setMaxFps", (long) gestureFps);
        } catch (Throwable ignored) {
        }
    }

    private void configure2dBaseMap(Object mapController, int width, int height) {
        try {
            XposedHelpers.callMethod(mapController, "setBaseMapPOIVisible", SURFACE_VIEW_ID_EX_2, true);
            XposedHelpers.callMethod(mapController, "setBaseMapSample3DVisible", SURFACE_VIEW_ID_EX_2, false);
            XposedHelpers.callMethod(mapController, "set3Dobj", SURFACE_VIEW_ID_EX_2, false);
            XposedHelpers.callMethod(mapController, "setBaseMapIconVisible", SURFACE_VIEW_ID_EX_2, 9005, false);
            XposedHelpers.callMethod(mapController, "setBaseMapIconVisible", SURFACE_VIEW_ID_EX_2, 200001, false);
            XposedHelpers.callMethod(mapController, "setBaseMapRoadNameVisible", SURFACE_VIEW_ID_EX_2, true);
            XposedHelpers.callMethod(mapController, "setTmcVisible", SURFACE_VIEW_ID_EX_2, true);

            Class<?> mapParamCls = XposedHelpers.findClass("com.autonavi.gbl.map.model.MapParameter", cl);
            Object mapParam = XposedHelpers.newInstance(mapParamCls);
            XposedHelpers.setIntField(mapParam, "value1", 1);
            XposedHelpers.setIntField(mapParam, "value2", 15);
            XposedHelpers.callMethod(mapController, "setMapBusinessDataPara", SURFACE_VIEW_ID_EX_2, 66, mapParam);

            Object opGesture = XposedHelpers.callMethod(mapView, "getOperatorGesture");
            if (opGesture != null) {
                XposedHelpers.callMethod(opGesture, "lockMapPitchAngle", true);
                XposedHelpers.callMethod(opGesture, "enableSliding", true);
            }
            updateViewportAndScale(width, height);
        } catch (Throwable error) {
            XposedBridge.log(LOG + "configure2dBaseMap error: " + error.getMessage());
        }
    }

    private void updateViewportAndScale(int width, int height) {
        if (mapView == null || width <= 0 || height <= 0) {
            return;
        }
        try {
            Class<?> vpCls = XposedHelpers.findClass("com.autonavi.gbl.map.model.MapViewPortParam", cl);
            Object vp = XposedHelpers.newInstance(
                    vpCls, 0L, 0L, (long) width, (long) height, (long) width, (long) height);
            Object mapController = getMapController();
            if (mapController != null) {
                XposedHelpers.callMethod(mapController, "setMapViewPort", SURFACE_VIEW_ID_EX_2, vp, false);
            }
            Object opBiz = XposedHelpers.callMethod(mapView, "getOperatorBusiness");
            if (opBiz != null) {
                float dpi = activity.getResources().getDisplayMetrics().densityDpi;
                XposedHelpers.callMethod(opBiz, "setMapZoomScaleAdaptive", width, height, dpi > 0 ? dpi : 240f);
                XposedHelpers.callMethod(opBiz, "setMapTextScale", 1.05f);
            }
            Object layerMgr = XposedHelpers.callMethod(mapView, "getLayerMgr");
            if (layerMgr != null) {
                Class<?> scaleInfoCls = XposedHelpers.findClass(
                        "com.autonavi.gbl.map.layer.model.ScaleInfo", cl);
                Object scaleInfo = XposedHelpers.newInstance(scaleInfoCls);
                XposedHelpers.setDoubleField(scaleInfo, "poiScale", 0.78d);
                XposedHelpers.setDoubleField(scaleInfo, "bgScale", 0.78d);
                XposedHelpers.setDoubleField(scaleInfo, "bubbleScale", 0.78d);
                XposedHelpers.callMethod(layerMgr, "setAllPointLayerItemsScale", scaleInfo);
            }
        } catch (Throwable error) {
            XposedBridge.log(LOG + "updateViewportAndScale error: " + error.getMessage());
        }
    }

    private void applyMapTheme(Object mapController) {
        try {
            Class<?> themeHelperCls = XposedHelpers.findClass("n.a.d.f", cl);
            Object theme = XposedHelpers.callStaticMethod(themeHelperCls, "a");
            if (theme != null) {
                String path = (String) XposedHelpers.getObjectField(theme, "filePath");
                String name = (String) XposedHelpers.getObjectField(theme, "name");
                if (path != null && !path.isEmpty()) {
                    XposedHelpers.callMethod(
                            mapController,
                            "setMapStylePathByMapTheme",
                            path,
                            name != null ? name : "style",
                            SURFACE_VIEW_ID_EX_2);
                }
            }
        } catch (Throwable error) {
            XposedBridge.log(LOG + "applyMapTheme error: " + error.getMessage());
        }
    }

    private void initLayersAndCar() {
        try {
            Object layerController = getLayerController();
            if (layerController == null) {
                return;
            }
            mapLayer = XposedHelpers.callMethod(layerController, "getMapLayer", SURFACE_VIEW_ID_EX_2);
            drivingLayer = XposedHelpers.callMethod(layerController, "getDrivingLayer", SURFACE_VIEW_ID_EX_2);

            if (mapLayer != null) {
                XposedHelpers.callMethod(mapLayer, "setCarScaleByMapLevel", (Object) CAR_SCALE_2D);
                XposedHelpers.callMethod(mapLayer, "setFollowMode", true);
                XposedHelpers.callMethod(mapLayer, "setCarVisible", true);
                XposedHelpers.callMethod(mapLayer, "setCarAnimationSwitch", false);
                XposedHelpers.callMethod(mapLayer, "setCarMode", 0, true);
                XposedHelpers.callMethod(mapLayer, "updateCarStyle", isNaviActive() ? 2001 : 2002);
                seedInitialCarPosition();
            }
        } catch (Throwable error) {
            XposedBridge.log(LOG + "initLayersAndCar error: " + error.getMessage());
        }
    }

    private void seedInitialCarPosition() {
        try {
            Class<?> locUtilCls = XposedHelpers.findClass(
                    "com.autosdk.bussiness.location.utils.LocationUtil", cl);
            Object locUtil = XposedHelpers.callStaticMethod(locUtilCls, "getInstance");
            Object locInfo = locUtil != null ? XposedHelpers.callMethod(locUtil, "getLocInfo") : null;
            if (locInfo != null && mapLayer != null) {
                XposedHelpers.callMethod(mapLayer, "setCarPosition", locInfo);
            }
            Location location = locUtil != null && locInfo != null
                    ? (Location) XposedHelpers.callMethod(locUtil, "convertLocInfo2Location", locInfo)
                    : null;
            if (location == null) {
                Class<?> locCtrlCls = XposedHelpers.findClass(
                        "com.autosdk.bussiness.location.LocationController", cl);
                Object locCtrl = XposedHelpers.callStaticMethod(locCtrlCls, "getInstance");
                location = locCtrl != null ? (Location) XposedHelpers.callMethod(locCtrl, "getLastLocation") : null;
            }
            if (location != null) {
                if (locInfo == null && mapLayer != null) {
                    XposedHelpers.callMethod(
                            mapLayer, "setCarPosition",
                            location.getLongitude(), location.getLatitude(), location.getBearing());
                }
                Object mapController = getMapController();
                if (mapController != null) {
                    Class<?> coord3dCls = XposedHelpers.findClass(
                            "com.autonavi.gbl.common.model.Coord3DDouble", cl);
                    Object center = XposedHelpers.newInstance(
                            coord3dCls, location.getLongitude(), location.getLatitude(), 0.0d);
                    XposedHelpers.callMethod(mapController, "setMapCenter", SURFACE_VIEW_ID_EX_2, center);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void syncDayNightStyle(boolean isNight, boolean inNavi) {
        if (mapView == null) {
            return;
        }
        try {
            Object mapController = getMapController();
            if (mapController != null) {
                applyMapTheme(mapController);
            }
            Class<?> helperCls = XposedHelpers.findClass("n.a.d.d", cl);
            XposedHelpers.callStaticMethod(helperCls, "g", mapView, isNight, inNavi ? 2 : 0, true);
            Object layerController = getLayerController();
            if (layerController != null) {
                XposedHelpers.callMethod(layerController, "updateStyle", SURFACE_VIEW_ID_EX_2, isNight);
            }
            if (mapController != null) {
                XposedHelpers.callMethod(mapController, "refresh", SURFACE_VIEW_ID_EX_2);
            }
        } catch (Throwable error) {
            XposedBridge.log(LOG + "syncDayNightStyle error: " + error.getMessage());
        }
    }

    private void syncActiveRouteIfNeeded(boolean forceRedraw) {
        if (!isNaviActive()) {
            return;
        }
        Object routeData = cachedRouteData != null ? cachedRouteData : queryCurrentRouteData();
        if (routeData != null) {
            cachedRouteData = routeData;
            drawRouteData(routeData, forceRedraw);
        }
    }

    private Object queryCurrentRouteData() {
        try {
            Class<?> signalCls = XposedHelpers.findClass("com.byd.map.signal.GaoDeSignalManager", cl);
            Object signalMgr = XposedHelpers.callStaticMethod(signalCls, "getInstance");
            if (signalMgr != null) {
                Object data = XposedHelpers.callMethod(signalMgr, "getRouteCarResultData");
                if (data != null) {
                    return data;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void drawRouteData(Object routeCarResultData, boolean force) {
        if (drivingLayer == null || routeCarResultData == null) {
            return;
        }
        try {
            Object toPoi = XposedHelpers.callMethod(routeCarResultData, "getToPOI");
            List<?> pathInfos = (List<?>) XposedHelpers.callMethod(routeCarResultData, "getPathInfos");
            if (toPoi == null || pathInfos == null || pathInfos.isEmpty()) {
                return;
            }
            int focusIndex = (Integer) XposedHelpers.callMethod(routeCarResultData, "getFocusIndex");
            if (focusIndex < 0 || focusIndex >= pathInfos.size()) {
                focusIndex = 0;
            }
            long pathId = (Long) XposedHelpers.callMethod(pathInfos.get(focusIndex), "getPathID");
            if (!force && lastPathId == pathId) {
                return;
            }
            lastPathId = pathId;

            Class<?> logicRouteCls = XposedHelpers.findClass("k.e.g.e2.m", cl);
            Object routePoints = XposedHelpers.callStaticMethod(logicRouteCls, "f", routeCarResultData);
            boolean isOffline = (Boolean) XposedHelpers.callMethod(routeCarResultData, "isOffline");

            XposedHelpers.callMethod(
                    drivingLayer, "drawRouteExt", routePoints, pathInfos, focusIndex, false, isOffline);
            XposedHelpers.callMethod(drivingLayer, "updatePathArrow");
            XposedHelpers.callMethod(drivingLayer, "setGuideRouteControlVisible", true);
            XposedHelpers.callMethod(drivingLayer, "setGuideRouteControlVisible", 6032L, false);
            XposedHelpers.callMethod(drivingLayer, "setGuideRouteControlVisible", 6020L, false);
            XposedHelpers.callMethod(drivingLayer, "setGuideRouteControlVisible", 6021L, false);
            XposedHelpers.callMethod(drivingLayer, "setAreaControlVisible", true);
            try {
                boolean showLiveFacilities = !isSimulateNavi();
                XposedHelpers.callMethod(drivingLayer, "setRoadFacilityControlVisible", true);
                XposedHelpers.callMethod(drivingLayer, "enableTrafficSignalLight", showLiveFacilities);
                XposedHelpers.callMethod(drivingLayer, "setVisibleTrafficSignalLight", showLiveFacilities);
            } catch (Throwable ignored) {
            }
            XposedHelpers.callMethod(drivingLayer, "openDynamicLevel", false, 0);
            XposedHelpers.callMethod(drivingLayer, "openDynamicLevel", false, 1);
            XposedHelpers.callMethod(drivingLayer, "openDynamicCenter", false);

            if (mapLayer != null) {
                XposedHelpers.callMethod(mapLayer, "updateCarStyle", 2001);
            }

            List<?> aoiBounds = (List<?>) XposedHelpers.callMethod(toPoi, "getPoiAoiBounds");
            if (aoiBounds != null && !aoiBounds.isEmpty()) {
                Class<?> rectIntCls = XposedHelpers.findClass("com.autonavi.gbl.common.model.RectInt", cl);
                Object rect = XposedHelpers.newInstance(rectIntCls, 100, 1100, 100, 600);
                XposedHelpers.callMethod(drivingLayer, "updateRouteEndAreaAndParentPoint", true, toPoi, rect);
            }

            Object mapController = getMapController();
            if (mapController != null) {
                XposedHelpers.callMethod(mapController, "refresh", SURFACE_VIEW_ID_EX_2);
            }
        } catch (Throwable error) {
            XposedBridge.log(LOG + "drawRouteData failed");
            XposedBridge.log(error);
        }
    }

    private void clearRouteDisplay() {
        lastPathId = -1L;
        cachedRouteData = null;
        try {
            if (drivingLayer != null) {
                XposedHelpers.callMethod(drivingLayer, "setGuideRouteControlVisible", false);
                XposedHelpers.callMethod(drivingLayer, "setAreaControlVisible", false);
                XposedHelpers.callMethod(drivingLayer, "clearPathsCacheData");
                XposedHelpers.callMethod(drivingLayer, "clearAllItems");
            }
            if (mapLayer != null) {
                XposedHelpers.callMethod(mapLayer, "updateCarStyle", 2002);
            }
        } catch (Throwable ignored) {
        }
    }

    private void applyCameraMode(boolean animate) {
        if (!initialized || mapView == null) {
            return;
        }
        mainHandler.removeCallbacks(overviewRefreshTask);

        boolean inNavi = isNaviActive();
        if (currentMode == DualViewConfig.MODE_OVERVIEW && inNavi) {
            applyOverviewCamera(animate);
            if (!paused) {
                mainHandler.postDelayed(overviewRefreshTask, OVERVIEW_REFRESH_MS);
            }
            return;
        }

        try {
            exitPreviewIfNeeded();
            if (mapLayer != null) {
                XposedHelpers.callMethod(mapLayer, "setFollowMode", true);
            }
            int mapviewMode = (currentMode == DualViewConfig.MODE_2D_NORTH
                    || (currentMode == DualViewConfig.MODE_OVERVIEW && !inNavi))
                    ? 0 /* MapviewModeNorth */
                    : 1 /* MapviewModeCar (2D heading-up) */;
            float projX = mapviewMode == 0
                    ? DualViewLayoutMath.RIGHT_NORTH_PROJECTION_X
                    : DualViewLayoutMath.RIGHT_FOLLOW_PROJECTION_X;
            float projY = mapviewMode == 0
                    ? DualViewLayoutMath.RIGHT_NORTH_PROJECTION_Y
                    : DualViewLayoutMath.RIGHT_FOLLOW_PROJECTION_Y;

            Object opGesture = XposedHelpers.callMethod(mapView, "getOperatorGesture");
            if (opGesture != null) {
                XposedHelpers.callMethod(opGesture, "lockMapPitchAngle", true);
                XposedHelpers.callMethod(opGesture, "lockMapRollAngle", mapviewMode == 0);
            }

            Object mapController = getMapController();
            if (mapController != null) {
                XposedHelpers.callMethod(mapController, "setMapProjectionCenter", SURFACE_VIEW_ID_EX_2, projX, projY);
            }
            Object opPosture = XposedHelpers.callMethod(mapView, "getOperatorPosture");
            if (opPosture != null) {
                Object builder = XposedHelpers.callMethod(opPosture, "cameraBuilder");
                builder = XposedHelpers.callMethod(builder, "setMapviewMode", mapviewMode);
                builder = XposedHelpers.callMethod(builder, "setZoomLevel", currentZoom);
                builder = XposedHelpers.callMethod(builder, "setPitch", 0.0f);
                builder = XposedHelpers.callMethod(builder, "enableAnimate", animate);
                XposedHelpers.callMethod(builder, "commit");
                XposedHelpers.callMethod(opPosture, "setPitchAngle", 0.0f);
            }
            if (mapController != null) {
                XposedHelpers.callMethod(mapController, "refresh", SURFACE_VIEW_ID_EX_2);
            }
        } catch (Throwable error) {
            XposedBridge.log(LOG + "applyCameraMode failed: " + error.getMessage());
        }
    }

    private void applyOverviewCamera(boolean animate) {
        if (!initialized || mapView == null) {
            return;
        }
        Object routeData = cachedRouteData != null ? cachedRouteData : queryCurrentRouteData();
        if (routeData == null) {
            return;
        }
        cachedRouteData = routeData;
        try {
            Object bound = computeRoutePreviewBound(routeData);
            if (bound == null) {
                return;
            }
            if (mapLayer != null) {
                XposedHelpers.callMethod(mapLayer, "setFollowMode", false);
            }
            if (drivingLayer != null) {
                XposedHelpers.callMethod(drivingLayer, "setPreviewMode", true);
            }
            Object opGesture = XposedHelpers.callMethod(mapView, "getOperatorGesture");
            if (opGesture != null) {
                XposedHelpers.callMethod(opGesture, "lockMapPitchAngle", true);
                XposedHelpers.callMethod(opGesture, "lockMapRollAngle", true);
            }

            DualViewLayoutMath.OverviewPadding pad = DualViewLayoutMath.computeOverviewPadding(
                    surfaceWidth > 0 ? surfaceWidth : 640,
                    surfaceHeight > 0 ? surfaceHeight : 720,
                    activity.getResources().getDisplayMetrics().density);

            Class<?> previewParamCls = XposedHelpers.findClass(
                    "com.autonavi.gbl.map.model.PreviewParam", cl);
            Object previewParam = XposedHelpers.newInstance(previewParamCls);
            XposedHelpers.setObjectField(previewParam, "mapBound", bound);
            XposedHelpers.setBooleanField(previewParam, "bUseRect", true);
            XposedHelpers.setBooleanField(previewParam, "bAdjustHeaderAngle", true);
            XposedHelpers.setIntField(previewParam, "targetMapRollAngle", 0);
            XposedHelpers.setIntField(previewParam, "screenLeft", pad.left);
            XposedHelpers.setIntField(previewParam, "screenTop", pad.top);
            XposedHelpers.setIntField(previewParam, "screenRight", pad.right);
            XposedHelpers.setIntField(previewParam, "screenBottom", pad.bottom);

            XposedHelpers.callMethod(mapView, "showPreview", previewParam, animate, animate ? 350 : 0, -1);
            Object mapController = getMapController();
            if (mapController != null) {
                XposedHelpers.callMethod(mapController, "refresh", SURFACE_VIEW_ID_EX_2);
            }
        } catch (Throwable error) {
            XposedBridge.log(LOG + "applyOverviewCamera failed: " + error.getMessage());
        }
    }

    private Object computeRoutePreviewBound(Object routeData) {
        try {
            Class<?> rectUtilsCls = XposedHelpers.findClass("k.e.g.j2.f.f1", cl);
            ArrayList<?> naviInfos = DualViewHook.getLatestNaviInfoList();
            Object carCoord = resolveCurrentCarCoord2D();
            if (naviInfos != null && !naviInfos.isEmpty() && carCoord != null) {
                Object rect = XposedHelpers.callStaticMethod(
                        rectUtilsCls, "e", routeData, naviInfos, true, carCoord);
                if (rect != null) {
                    return rect;
                }
            }
            Object pathInfos = XposedHelpers.callMethod(routeData, "getPathInfos");
            Object toPoi = XposedHelpers.callMethod(routeData, "getToPOI");
            return XposedHelpers.callStaticMethod(rectUtilsCls, "f", pathInfos, toPoi);
        } catch (Throwable error) {
            XposedBridge.log(LOG + "computeRoutePreviewBound failed: " + error.getMessage());
            return null;
        }
    }

    private Object resolveCurrentCarCoord2D() {
        try {
            Class<?> locUtilCls = XposedHelpers.findClass(
                    "com.autosdk.bussiness.location.utils.LocationUtil", cl);
            Object locUtil = XposedHelpers.callStaticMethod(locUtilCls, "getInstance");
            Object locInfo = locUtil != null ? XposedHelpers.callMethod(locUtil, "getLocInfo") : null;
            Location loc = (locUtil != null && locInfo != null)
                    ? (Location) XposedHelpers.callMethod(locUtil, "convertLocInfo2Location", locInfo)
                    : null;
            if (loc == null) {
                Class<?> locCtrlCls = XposedHelpers.findClass(
                        "com.autosdk.bussiness.location.LocationController", cl);
                Object locCtrl = XposedHelpers.callStaticMethod(locCtrlCls, "getInstance");
                loc = locCtrl != null ? (Location) XposedHelpers.callMethod(locCtrl, "getLastLocation") : null;
            }
            if (loc != null) {
                Class<?> coord2dCls = XposedHelpers.findClass(
                        "com.autonavi.gbl.common.model.Coord2DDouble", cl);
                return XposedHelpers.newInstance(coord2dCls, loc.getLongitude(), loc.getLatitude());
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void exitPreviewIfNeeded() {
        try {
            if (mapView != null) {
                XposedHelpers.callMethod(mapView, "exitPreview", false);
            }
            if (drivingLayer != null) {
                XposedHelpers.callMethod(drivingLayer, "setPreviewMode", false);
            }
        } catch (Throwable ignored) {
        }
    }

    private void handleTouchEvent(MotionEvent event) {
        if (event == null || !initialized) {
            return;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            mainHandler.removeCallbacks(recenterTask);
            mainHandler.removeCallbacks(overviewRefreshTask);
            if (!userExploring) {
                userExploring = true;
                try {
                    if (mapLayer != null) {
                        XposedHelpers.callMethod(mapLayer, "setFollowMode", false);
                    }
                } catch (Throwable ignored) {
                }
                if (listener != null) {
                    listener.onUserInteractionChanged(true);
                }
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            scheduleAutoRecenter();
        }
    }

    private void scheduleAutoRecenter() {
        mainHandler.removeCallbacks(recenterTask);
        mainHandler.postDelayed(recenterTask, recenterDelaySec * 1000L);
    }

    private void registerNavigationListeners() {
        try {
            Class<?> naviCfgCls = XposedHelpers.findClass("k.e.g.g2.l", cl);
            Class<?> routeListenerIface = XposedHelpers.findClass("n.a.a.a.g", cl);
            Object naviCfg = XposedHelpers.callStaticMethod(naviCfgCls, "f");
            if (naviCfg != null) {
                routeListenerProxy = Proxy.newProxyInstance(
                        cl,
                        new Class<?>[] {routeListenerIface},
                        new RouteSyncInvocationHandler());
                XposedHelpers.callMethod(naviCfg, "a", routeListenerProxy);
            }
        } catch (Throwable error) {
            XposedBridge.log(LOG + "register route listener failed: " + error.getMessage());
        }

        try {
            Class<?> naviCtrlCls = XposedHelpers.findClass("com.autosdk.bussiness.navi.NaviController", cl);
            Class<?> navStopIface = XposedHelpers.findClass(
                    "com.autosdk.bussiness.navi.NavStopForEHPListener", cl);
            Object naviCtrl = XposedHelpers.callStaticMethod(naviCtrlCls, "getInstance");
            if (naviCtrl != null) {
                navStopListenerProxy = Proxy.newProxyInstance(
                        cl,
                        new Class<?>[] {navStopIface},
                        new NavLifecycleInvocationHandler());
                XposedHelpers.callMethod(naviCtrl, "registerNavStopListener", navStopListenerProxy);
            }
        } catch (Throwable error) {
            XposedBridge.log(LOG + "register navStop listener failed: " + error.getMessage());
        }
    }

    private void unregisterNavigationListeners() {
        if (routeListenerProxy != null) {
            try {
                Class<?> naviCfgCls = XposedHelpers.findClass("k.e.g.g2.l", cl);
                Object naviCfg = XposedHelpers.callStaticMethod(naviCfgCls, "f");
                if (naviCfg != null) {
                    XposedHelpers.callMethod(naviCfg, "n", routeListenerProxy);
                }
            } catch (Throwable ignored) {
            }
            routeListenerProxy = null;
        }
        if (navStopListenerProxy != null) {
            try {
                Class<?> naviCtrlCls = XposedHelpers.findClass("com.autosdk.bussiness.navi.NaviController", cl);
                Object naviCtrl = XposedHelpers.callStaticMethod(naviCtrlCls, "getInstance");
                if (naviCtrl != null) {
                    XposedHelpers.callMethod(naviCtrl, "unregisterNavStopListener", navStopListenerProxy);
                }
            } catch (Throwable ignored) {
            }
            navStopListenerProxy = null;
        }
    }

    private Object getMapController() {
        try {
            Class<?> cls = XposedHelpers.findClass("com.autosdk.bussiness.map.MapController", cl);
            return XposedHelpers.callStaticMethod(cls, "getInstance");
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Object getLayerController() {
        try {
            Class<?> cls = XposedHelpers.findClass("com.autosdk.bussiness.layer.LayerController", cl);
            return XposedHelpers.callStaticMethod(cls, "getInstance");
        } catch (Throwable ignored) {
            return null;
        }
    }

    boolean isNaviActive() {
        try {
            Class<?> naviCtrlCls = XposedHelpers.findClass("com.autosdk.bussiness.navi.NaviController", cl);
            Object naviCtrl = XposedHelpers.callStaticMethod(naviCtrlCls, "getInstance");
            if (naviCtrl != null) {
                return (Boolean) XposedHelpers.callMethod(naviCtrl, "isInNaviStatus");
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private boolean isSimulateNavi() {
        try {
            Class<?> naviCtrlCls = XposedHelpers.findClass("com.autosdk.bussiness.navi.NaviController", cl);
            Object naviCtrl = XposedHelpers.callStaticMethod(naviCtrlCls, "getInstance");
            if (naviCtrl != null) {
                return (Boolean) XposedHelpers.callMethod(naviCtrl, "isSimulateNavi");
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    boolean readMainNightMode() {
        try {
            Class<?> nightCls = XposedHelpers.findClass("com.autonavi.skin.NightModeGlobal", cl);
            return (Boolean) XposedHelpers.callStaticMethod(nightCls, "isNightMode");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private String resolveDataPath(Context appCtx) {
        try {
            Class<?> pathHelper = XposedHelpers.findClass("k.e.d.x", cl);
            String path = (String) XposedHelpers.callStaticMethod(pathHelper, "B", appCtx);
            if (path != null && !path.isEmpty()) {
                return path;
            }
        } catch (Throwable ignored) {
        }
        return appCtx.getFilesDir().getAbsolutePath() + "/BydAutoMap/";
    }

    private final class RouteSyncInvocationHandler implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName();
            if ("getListenerBizHandler".equals(name)) {
                return mainHandler;
            }
            if ("equals".equals(name)) {
                return proxy == (args != null && args.length > 0 ? args[0] : null);
            }
            if ("hashCode".equals(name)) {
                return System.identityHashCode(proxy);
            }
            if ("toString".equals(name)) {
                return "DualViewRouteSyncListener";
            }
            if (!initialized) {
                return null;
            }
            try {
                switch (name) {
                    case "setRoute":
                        if (args != null && args.length >= 2 && args[1] != null) {
                            cachedRouteData = args[1];
                            drawRouteData(cachedRouteData, true);
                            if (currentMode == DualViewConfig.MODE_OVERVIEW && !userExploring) {
                                applyOverviewCamera(true);
                            }
                        }
                        break;
                    case "changeMainNaviPath":
                    case "setDeletePath":
                        if (cachedRouteData != null) {
                            drawRouteData(cachedRouteData, true);
                        }
                        break;
                    case "onShowNaviManeuver":
                        if (drivingLayer != null && args != null && args.length >= 1 && args[0] != null) {
                            XposedHelpers.callMethod(drivingLayer, "setPathArrowSegment", args[0]);
                            XposedHelpers.callMethod(drivingLayer, "updatePathArrow");
                        }
                        break;
                    case "updateTMCLightBar":
                    case "updatePaths":
                        if (drivingLayer != null) {
                            XposedHelpers.callMethod(drivingLayer, "updateStyle");
                            XposedHelpers.callMethod(drivingLayer, "updatePaths");
                        }
                        break;
                    case "updateViaPass":
                        if (drivingLayer != null && args != null && args.length >= 1) {
                            int idx = (Integer) args[0];
                            Object routeLayer = XposedHelpers.callMethod(drivingLayer, "getRouteLayer", 6047);
                            if (routeLayer != null) {
                                List<?> items = (List<?>) XposedHelpers.callMethod(routeLayer, "getAllItems");
                                if (items != null && idx >= 0 && idx < items.size()) {
                                    XposedHelpers.callMethod(items.get(idx), "setVisible", false);
                                }
                            }
                        }
                        break;
                    case "updateRouteEndAreaAndParentPoint":
                        if (drivingLayer != null && args != null) {
                            Class<?> rectIntCls = XposedHelpers.findClass(
                                    "com.autonavi.gbl.common.model.RectInt", cl);
                            Object rect = XposedHelpers.newInstance(rectIntCls, 100, 1100, 100, 600);
                            if (args.length == 2 && args[0] != null) {
                                XposedHelpers.callMethod(
                                        drivingLayer, "updateRouteEndAreaAndParentPoint",
                                        true, args[0], rect, args[1]);
                            } else if (args.length == 1 && args[0] != null) {
                                XposedHelpers.callMethod(
                                        drivingLayer, "updateRouteEndAreaAndParentPoint",
                                        true, args[0], rect);
                            }
                        }
                        break;
                    default:
                        break;
                }
            } catch (Throwable error) {
                XposedBridge.log(LOG + "route callback " + name + " error: " + error.getMessage());
            }
            return null;
        }
    }

    private final class NavLifecycleInvocationHandler implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName();
            if ("equals".equals(name)) {
                return proxy == (args != null && args.length > 0 ? args[0] : null);
            }
            if ("hashCode".equals(name)) {
                return System.identityHashCode(proxy);
            }
            if ("toString".equals(name)) {
                return "DualViewNavLifecycleListener";
            }
            mainHandler.post(() -> {
                if ("onNavStart".equals(name) || "onNaviSimStart".equals(name)) {
                    syncDayNightStyle(readMainNightMode(), true);
                    syncActiveRouteIfNeeded(true);
                    userExploring = false;
                    applyCameraMode(false);
                    if (listener != null) {
                        listener.onNaviStateChanged(true);
                    }
                } else if ("onNavStop".equals(name)) {
                    DualViewHook.clearLatestNaviInfoList();
                    clearRouteDisplay();
                    syncDayNightStyle(readMainNightMode(), false);
                    applyCameraMode(false);
                    if (listener != null) {
                        listener.onNaviStateChanged(false);
                    }
                } else if ("onCruiseStart".equals(name) || "onCruiseStop".equals(name)) {
                    if (listener != null) {
                        listener.onNaviStateChanged(isNaviActive());
                    }
                }
            });
            return null;
        }
    }
}
