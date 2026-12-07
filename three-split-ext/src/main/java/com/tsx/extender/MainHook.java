package com.tsx.extender;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * DiLink 5.0 三分屏可选应用列表扩展 Hook。
 * 在系统框架（android）中拦截 BydSmartWmPolicy.getPrimaryActivityList()，
 * 将 /data/system/three_split_apps.txt 中勾选的自定义应用包名合并进去。
 */
public class MainHook implements IXposedHookLoadPackage {

    private static final String CONF_PATH = ThreeSplitApps.CONF_PATH;
    private static final String POLICY_CLASS = "com.android.server.wm.BydSmartWmPolicy";
    private static final String TAG = "ThreeSplitExt";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (!"android".equals(lpparam.packageName)) {
            return;
        }
        XposedBridge.log("[" + TAG + "] loaded in system framework, hooking " + POLICY_CLASS);
        try {
            Class<?> policyClass = lpparam.classLoader.loadClass(POLICY_CLASS);
            XposedHelpers.findAndHookMethod(policyClass, "getPrimaryActivityList", new XC_MethodHook() {
                @Override
                @SuppressWarnings("unchecked")
                protected void afterHookedMethod(MethodHookParam param) {
                    List<String> original = (List<String>) param.getResult();
                    if (original == null) {
                        return;
                    }
                    List<String> conf = readConf();
                    if (conf.isEmpty()) {
                        XposedBridge.log("[" + TAG + "] no extra apps in conf, keep default list");
                        return;
                    }
                    List<String> merged = ThreeSplitApps.mergeApps(original, conf);
                    int added = merged.size() - new LinkedHashSet<>(original).size();
                    if (added > 0) {
                        Set<String> originalSet = new LinkedHashSet<>(original);
                        for (String pkg : conf) {
                            if (originalSet.add(pkg)) {
                                XposedBridge.log("[" + TAG + "] add 3-split app: " + pkg);
                            }
                        }
                        XposedBridge.log("[" + TAG + "] primary list "
                                + original.size() + " -> " + merged.size() + " (+" + added + ")");
                    }
                    param.setResult(merged);
                }
            });
        } catch (Throwable th) {
            XposedBridge.log("[" + TAG + "] policy class not found, module inactive: " + th);
        }
    }

    private static List<String> readConf() {
        File file = new File(CONF_PATH);
        if (!file.exists()) {
            XposedBridge.log("[" + TAG + "] conf not found: " + CONF_PATH);
            return new ArrayList<>();
        }
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            return ThreeSplitApps.parseLines(reader);
        } catch (Throwable th) {
            XposedBridge.log("[" + TAG + "] read conf failed: " + th);
            return new ArrayList<>();
        }
    }
}
