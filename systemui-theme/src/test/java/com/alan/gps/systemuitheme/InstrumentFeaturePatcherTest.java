package com.alan.gps.systemuitheme;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertSame;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

public class InstrumentFeaturePatcherTest {
    @Test
    public void appendsBothMeterFeaturesWhenSupportedAndMissing() {
        int[] existing = {0x40C03032, 0x1000};
        Set<Integer> allowed = new HashSet<>(Arrays.asList(
                InstrumentFeaturePatcher.FEATURE_METER_DAY_NIGHT,
                InstrumentFeaturePatcher.FEATURE_METER_SMALL_SCREEN_MASK));

        int[] result = InstrumentFeaturePatcher.appendSupportedFeatures(existing, allowed);

        assertArrayEquals(new int[] {
            0x40C03032,
            0x1000,
            InstrumentFeaturePatcher.FEATURE_METER_DAY_NIGHT,
            InstrumentFeaturePatcher.FEATURE_METER_SMALL_SCREEN_MASK
        }, result);
    }

    @Test
    public void doesNotDuplicateAlreadyRegisteredFeatures() {
        int[] existing = {
            0x40C03032,
            InstrumentFeaturePatcher.FEATURE_METER_DAY_NIGHT,
            InstrumentFeaturePatcher.FEATURE_METER_SMALL_SCREEN_MASK
        };
        Set<Integer> allowed = new HashSet<>(Arrays.asList(
                InstrumentFeaturePatcher.FEATURE_METER_DAY_NIGHT,
                InstrumentFeaturePatcher.FEATURE_METER_SMALL_SCREEN_MASK));

        int[] result = InstrumentFeaturePatcher.appendSupportedFeatures(existing, allowed);

        assertSame(existing, result);
    }

    @Test
    public void skipsUnsupportedFeaturesToAvoidRegisterRejection() {
        int[] existing = {0x40C03032};
        Set<Integer> allowed = Collections.singleton(InstrumentFeaturePatcher.FEATURE_METER_SMALL_SCREEN_MASK);

        int[] result = InstrumentFeaturePatcher.appendSupportedFeatures(existing, allowed);

        assertArrayEquals(new int[] {
            0x40C03032,
            InstrumentFeaturePatcher.FEATURE_METER_SMALL_SCREEN_MASK
        }, result);
    }

    @Test
    public void leavesNullOrEmptyInputsUntouched() {
        Set<Integer> allowed = Collections.singleton(InstrumentFeaturePatcher.FEATURE_METER_SMALL_SCREEN_MASK);
        int[] empty = new int[0];

        assertSame(null, InstrumentFeaturePatcher.appendSupportedFeatures(null, allowed));
        assertSame(empty, InstrumentFeaturePatcher.appendSupportedFeatures(empty, allowed));
        int[] existing = {1};
        assertSame(existing, InstrumentFeaturePatcher.appendSupportedFeatures(existing, null));
        assertSame(existing, InstrumentFeaturePatcher.appendSupportedFeatures(existing, Collections.emptySet()));
    }
}
