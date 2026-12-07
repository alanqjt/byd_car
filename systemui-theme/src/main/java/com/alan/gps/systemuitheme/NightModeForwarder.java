package com.alan.gps.systemuitheme;

final class NightModeForwarder {
    interface ModeSetter {
        void setNightMode(int mode);
    }

    static boolean forward(int mode, ModeSetter setter) {
        if (mode < 0 || mode > 2 || setter == null) {
            return false;
        }
        setter.setNightMode(mode);
        return true;
    }
}
