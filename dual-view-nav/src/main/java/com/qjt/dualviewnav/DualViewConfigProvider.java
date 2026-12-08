package com.qjt.dualviewnav;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/**
 * Read-only exported ContentProvider allowing com.byd.launchermap to read module config live.
 */
public final class DualViewConfigProvider extends ContentProvider {
    public static final String METHOD_GET_CONFIG = "getConfig";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!METHOD_GET_CONFIG.equals(method)) {
            return null;
        }
        Context context = getContext();
        if (context == null) {
            return null;
        }
        Bundle result = new Bundle();
        result.putString(
                DualViewConfig.EXTRA_CONFIG_PAYLOAD,
                DualViewConfigStore.loadRawModulePayload(context));
        return result;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
