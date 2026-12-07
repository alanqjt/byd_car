package com.alan.gps.systemuitheme;

/** Pure policy and per-activity sync state for BYD MeterSmallScreenActivity day/night and mask. */
final class MeterDayNightPolicy {
    static final int METER_STATUS_DAY = 1;
    static final int METER_STATUS_NIGHT = 2;
    static final int MIN_MASK_ID = 1;
    static final int MAX_MASK_ID = 42;

    private MeterDayNightPolicy() {
    }

    static Boolean resolveMeterNight(int meterDayNightStatus) {
        if (meterDayNightStatus == METER_STATUS_NIGHT) {
            return Boolean.TRUE;
        }
        if (meterDayNightStatus == METER_STATUS_DAY) {
            return Boolean.FALSE;
        }
        return null;
    }

    static boolean isValidMaskId(int maskId) {
        return maskId >= MIN_MASK_ID && maskId <= MAX_MASK_ID;
    }

    static final class SyncDecision {
        final boolean updateMask;
        final int maskId;
        final boolean updateNight;
        final boolean night;

        SyncDecision(boolean updateMask, int maskId, boolean updateNight, boolean night) {
            this.updateMask = updateMask;
            this.maskId = maskId;
            this.updateNight = updateNight;
            this.night = night;
        }
    }

    static final class SyncState {
        private int lastAppliedMaskId;
        private Boolean lastAppliedNight;
        private int lastAppliedControlId;

        SyncDecision planSync(
                int currentMaskId,
                int currentMeterStatus,
                int currentControlId,
                Boolean controlCurrentNight) {
            boolean updateMask = isValidMaskId(currentMaskId) && currentMaskId != lastAppliedMaskId;
            Boolean resolvedNight = resolveMeterNight(currentMeterStatus);
            boolean updateNight = false;
            boolean nightValue = false;
            if (resolvedNight != null) {
                nightValue = resolvedNight;
                if (currentControlId != 0 && controlCurrentNight != null) {
                    boolean controlMatches = resolvedNight.equals(controlCurrentNight);
                    if (controlMatches && currentControlId != lastAppliedControlId) {
                        lastAppliedControlId = currentControlId;
                        lastAppliedNight = resolvedNight;
                    }
                    updateNight = !controlMatches || !resolvedNight.equals(lastAppliedNight);
                } else {
                    boolean controlChanged = currentControlId != 0 && currentControlId != lastAppliedControlId;
                    updateNight = !resolvedNight.equals(lastAppliedNight) || controlChanged;
                }
            }
            return new SyncDecision(updateMask, currentMaskId, updateNight, nightValue);
        }

        void recordMaskApplied(int maskId) {
            if (isValidMaskId(maskId)) {
                lastAppliedMaskId = maskId;
            }
        }

        void recordNightApplied(boolean isNight, int controlId) {
            lastAppliedNight = isNight;
            if (controlId != 0) {
                lastAppliedControlId = controlId;
            }
        }
    }
}
