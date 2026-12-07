package com.alan.gps.systemuitheme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MeterDayNightPolicyTest {
    @Test
    public void resolvesKnownMeterStatusesAndRejectsUnknown() {
        assertEquals(Boolean.FALSE, MeterDayNightPolicy.resolveMeterNight(1));
        assertEquals(Boolean.TRUE, MeterDayNightPolicy.resolveMeterNight(2));
        assertNull(MeterDayNightPolicy.resolveMeterNight(0));
        assertNull(MeterDayNightPolicy.resolveMeterNight(-1));
        assertNull(MeterDayNightPolicy.resolveMeterNight(3));
    }

    @Test
    public void validatesMaskIdBounds() {
        assertFalse(MeterDayNightPolicy.isValidMaskId(0));
        assertTrue(MeterDayNightPolicy.isValidMaskId(1));
        assertTrue(MeterDayNightPolicy.isValidMaskId(42));
        assertFalse(MeterDayNightPolicy.isValidMaskId(43));
    }

    @Test
    public void syncStateTracksChangesAndSkipsRedundantStartupRefresh() {
        MeterDayNightPolicy.SyncState state = new MeterDayNightPolicy.SyncState();

        // Initial daytime sync before MeterMapControl exists (controlId = 0)
        MeterDayNightPolicy.SyncDecision first = state.planSync(1, 1, 0, null);
        assertTrue(first.updateMask);
        assertEquals(1, first.maskId);
        assertTrue(first.updateNight);
        assertFalse(first.night);
        state.recordMaskApplied(1);
        state.recordNightApplied(false, 0);

        // MeterMapControl attaches already matching daytime -> no redundant GL style reload
        MeterDayNightPolicy.SyncDecision controlBoundMatching = state.planSync(1, 1, 101, Boolean.FALSE);
        assertFalse(controlBoundMatching.updateMask);
        assertFalse(controlBoundMatching.updateNight);

        // Steady daytime poll -> no redundant updates
        MeterDayNightPolicy.SyncDecision steadyDay = state.planSync(1, 1, 101, Boolean.FALSE);
        assertFalse(steadyDay.updateMask);
        assertFalse(steadyDay.updateNight);

        // Cluster transitions to night: status 2 and dark mask 2
        MeterDayNightPolicy.SyncDecision duskNight = state.planSync(2, 2, 101, Boolean.FALSE);
        assertTrue(duskNight.updateMask);
        assertEquals(2, duskNight.maskId);
        assertTrue(duskNight.updateNight);
        assertTrue(duskNight.night);
        state.recordMaskApplied(2);
        state.recordNightApplied(true, 101);

        // Steady nighttime poll -> no redundant updates
        MeterDayNightPolicy.SyncDecision steadyNight = state.planSync(2, 2, 101, Boolean.TRUE);
        assertFalse(steadyNight.updateMask);
        assertFalse(steadyNight.updateNight);

        // Unknown meter status does not flip night state
        MeterDayNightPolicy.SyncDecision unknownStatus = state.planSync(2, 0, 101, Boolean.TRUE);
        assertFalse(unknownStatus.updateMask);
        assertFalse(unknownStatus.updateNight);
    }

    @Test
    public void syncStateCorrectsMismatchedMeterMapControl() {
        MeterDayNightPolicy.SyncState state = new MeterDayNightPolicy.SyncState();
        state.recordMaskApplied(1);
        state.recordNightApplied(false, 0);

        // MeterMapControl accidentally started in night mode while cluster is still daytime
        MeterDayNightPolicy.SyncDecision mismatched = state.planSync(1, 1, 101, Boolean.TRUE);
        assertFalse(mismatched.updateMask);
        assertTrue(mismatched.updateNight);
        assertFalse(mismatched.night);
    }

    @Test
    public void syncStateResyncsWhenControlNightCannotBeRead() {
        MeterDayNightPolicy.SyncState state = new MeterDayNightPolicy.SyncState();
        state.recordMaskApplied(2);
        state.recordNightApplied(true, 101);

        MeterDayNightPolicy.SyncDecision recreated = state.planSync(2, 2, 202, null);
        assertFalse(recreated.updateMask);
        assertTrue(recreated.updateNight);
        assertTrue(recreated.night);
    }
}
