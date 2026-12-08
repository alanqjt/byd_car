package com.qjt.dualviewnav;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;

import de.robv.android.xposed.XSharedPreferences;

/**
 * Persists and loads DualViewConfig across module Settings UI and hooked com.byd.launchermap.
 */
public final class DualViewConfigStore {
    private static final String KEY_PAYLOAD = "payload";
    private static final String KEY_IN_MAP_PAYLOAD = "in_map_full_payload";
    private static final String KEY_IN_MAP_OVERRIDE = "in_map_override_active";
    private static final String KEY_LAST_MODULE_PAYLOAD = "last_module_payload";

    private DualViewConfigStore() {
    }

    @SuppressLint("WorldReadableFiles")
    public static SharedPreferences openModulePrefs(Context context) {
        try {
            return context.getSharedPreferences(DualViewConfig.PREFS_NAME, Context.MODE_WORLD_READABLE);
        } catch (SecurityException ignored) {
            return context.getSharedPreferences(DualViewConfig.PREFS_NAME, Context.MODE_PRIVATE);
        }
    }

    /** Returns raw saved payload from standalone module app, or null if user never explicitly saved there. */
    public static String loadRawModulePayload(Context context) {
        return openModulePrefs(context).getString(KEY_PAYLOAD, null);
    }

    public static DualViewConfig loadInModuleApp(Context context) {
        return DualViewConfig.deserialize(loadRawModulePayload(context));
    }

    public static void saveInModuleApp(Context context, DualViewConfig config) {
        String payload = config.serialize();
        openModulePrefs(context).edit().putString(KEY_PAYLOAD, payload).apply();

        Intent intent = new Intent(DualViewConfig.ACTION_CONFIG_CHANGED);
        intent.setPackage(DualViewConfig.TARGET_PACKAGE);
        intent.putExtra(DualViewConfig.EXTRA_CONFIG_PAYLOAD, payload);
        try {
            context.sendBroadcast(intent);
        } catch (Throwable ignored) {
            // Target map may not be installed on a non-head-unit device.
        }
    }

    /**
     * Loads config inside com.byd.launchermap.
     * Supports editing either inside 910's built-in Debug panel (stored locally in target prefs)
     * or via the standalone module app (synced when its saved payload changes).
     */
    public static DualViewConfig loadInTargetApp(Context context) {
        String modulePayload = queryModuleProvider(context);
        if (modulePayload == null) {
            modulePayload = readXSharedPrefs();
        }

        SharedPreferences local = context.getSharedPreferences(
                DualViewConfig.LOCAL_CACHE_PREFS, Context.MODE_PRIVATE);
        String lastModulePayload = local.getString(KEY_LAST_MODULE_PAYLOAD, null);

        if (modulePayload != null && !modulePayload.equals(lastModulePayload)) {
            local.edit()
                    .putString(KEY_LAST_MODULE_PAYLOAD, modulePayload)
                    .putBoolean(KEY_IN_MAP_OVERRIDE, false)
                    .apply();
            return DualViewConfig.deserialize(modulePayload);
        }

        if (local.getBoolean(KEY_IN_MAP_OVERRIDE, false)) {
            String inMapPayload = local.getString(KEY_IN_MAP_PAYLOAD, null);
            if (inMapPayload != null && !inMapPayload.isEmpty()) {
                return DualViewConfig.deserialize(inMapPayload);
            }
        }

        if (modulePayload != null) {
            return DualViewConfig.deserialize(modulePayload);
        }
        if (lastModulePayload != null) {
            return DualViewConfig.deserialize(lastModulePayload);
        }
        return DualViewConfig.defaults();
    }

    public static void applyBroadcastPayloadInTarget(Context context, String payload) {
        if (payload == null || payload.isEmpty()) {
            return;
        }
        context.getSharedPreferences(DualViewConfig.LOCAL_CACHE_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_MODULE_PAYLOAD, payload)
                .putBoolean(KEY_IN_MAP_OVERRIDE, false)
                .apply();
    }

    public static void saveFullInTargetApp(Context context, DualViewConfig config) {
        if (context == null || config == null) {
            return;
        }
        context.getSharedPreferences(DualViewConfig.LOCAL_CACHE_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_IN_MAP_PAYLOAD, config.serialize())
                .putBoolean(KEY_IN_MAP_OVERRIDE, true)
                .apply();
    }

    private static String queryModuleProvider(Context context) {
        try {
            Uri uri = Uri.parse("content://" + DualViewConfig.PROVIDER_AUTHORITY);
            Bundle result = context.getContentResolver().call(
                    uri, DualViewConfigProvider.METHOD_GET_CONFIG, null, null);
            if (result != null) {
                return result.getString(DualViewConfig.EXTRA_CONFIG_PAYLOAD);
            }
        } catch (Throwable ignored) {
            // Provider unavailable or blocked by package visibility; fall back to XSharedPreferences.
        }
        return null;
    }

    private static String readXSharedPrefs() {
        try {
            XSharedPreferences xsp = new XSharedPreferences(
                    DualViewConfig.MODULE_PACKAGE, DualViewConfig.PREFS_NAME);
            xsp.reload();
            return xsp.getString(KEY_PAYLOAD, null);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
