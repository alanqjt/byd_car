package com.alan.gps.systemuitheme;

import java.util.Arrays;
import java.util.Set;

/** Appends instrument day/night and small-screen mask feature IDs when supported by the device. */
final class InstrumentFeaturePatcher {
    static final int DEVICE_TYPE_INSTRUMENT = 1007;
    static final int FEATURE_METER_DAY_NIGHT = 0x40C0B02C;
    static final int FEATURE_METER_SMALL_SCREEN_MASK = 0x40C0B030;

    private static final int[] REQUIRED_FEATURES = {
        FEATURE_METER_DAY_NIGHT,
        FEATURE_METER_SMALL_SCREEN_MASK
    };

    private InstrumentFeaturePatcher() {
    }

    static int[] appendSupportedFeatures(int[] existing, Set<Integer> allowedFeatures) {
        if (existing == null || existing.length == 0 || allowedFeatures == null || allowedFeatures.isEmpty()) {
            return existing;
        }

        int[] toAppend = new int[REQUIRED_FEATURES.length];
        int appendCount = 0;
        for (int featureId : REQUIRED_FEATURES) {
            if (allowedFeatures.contains(featureId) && !contains(existing, featureId)) {
                toAppend[appendCount++] = featureId;
            }
        }
        if (appendCount == 0) {
            return existing;
        }

        int[] merged = Arrays.copyOf(existing, existing.length + appendCount);
        System.arraycopy(toAppend, 0, merged, existing.length, appendCount);
        return merged;
    }

    private static boolean contains(int[] values, int target) {
        for (int value : values) {
            if (value == target) {
                return true;
            }
        }
        return false;
    }
}
