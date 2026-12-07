package com.alan.gps.systemuitheme;

import android.app.UiModeManager;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class SystemUiThemeHook implements IXposedHookLoadPackage {
    private static final String SYSTEM_UI = "com.android.systemui";
    private static final String USER_BRIGHTNESS = "com.android.systemui.user.UserBrightness";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam packageParam) {
        if (LauncherMapMeterHook.LAUNCHER_MAP.equals(packageParam.packageName)) {
            LauncherMapMeterHook.install(packageParam);
            return;
        }
        if (!SYSTEM_UI.equals(packageParam.packageName)
                || !SYSTEM_UI.equals(packageParam.processName)) {
            return;
        }

        try {
            XposedHelpers.findAndHookMethod(
                    USER_BRIGHTNESS,
                    packageParam.classLoader,
                    "switchThemeWhenNightModeChanged",
                    int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                int mode = (Integer) param.args[0];
                                UiModeManager manager = (UiModeManager) XposedHelpers.getObjectField(
                                        param.thisObject, "mUiModeManager");
                                if (manager != null && NightModeForwarder.forward(
                                        mode, manager::setNightMode)) {
                                    XposedBridge.log("SystemUiThemeHook: forwarded night mode " + mode);
                                    param.setResult(null);
                                }
                            } catch (Throwable error) {
                                XposedBridge.log("SystemUiThemeHook: mode forwarding failed");
                                XposedBridge.log(error);
                            }
                        }
                    });
            XposedBridge.log("SystemUiThemeHook: UserBrightness hook installed");
        } catch (Throwable error) {
            XposedBridge.log("SystemUiThemeHook: hook installation failed");
            XposedBridge.log(error);
        }
    }
}
