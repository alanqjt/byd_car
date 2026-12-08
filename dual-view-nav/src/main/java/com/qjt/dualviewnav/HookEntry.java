package com.qjt.dualviewnav;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * LSPosed entry point for BYD 910 Dual-View Navigation module.
 */
public final class HookEntry implements IXposedHookLoadPackage {
    private static final String LOG = "DualViewNav: ";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || lpparam.packageName == null) {
            return;
        }
        if (DualViewConfig.MODULE_PACKAGE.equals(lpparam.packageName)) {
            hookSelfActivationCheck(lpparam.classLoader);
            return;
        }
        if (DualViewConfig.TARGET_PACKAGE.equals(lpparam.packageName)
                && DualViewConfig.TARGET_PACKAGE.equals(lpparam.processName)) {
            DualViewHook.install(lpparam.classLoader);
        }
    }

    private static void hookSelfActivationCheck(ClassLoader classLoader) {
        try {
            XposedHelpers.findAndHookMethod(
                    MainActivity.class.getName(),
                    classLoader,
                    "isModuleActive",
                    XC_MethodReplacement.returnConstant(Boolean.TRUE));
        } catch (Throwable error) {
            XposedBridge.log(LOG + "self activation hook failed: " + error.getMessage());
        }
    }
}
