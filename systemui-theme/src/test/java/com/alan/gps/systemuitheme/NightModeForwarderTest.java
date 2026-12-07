package com.alan.gps.systemuitheme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NightModeForwarderTest {
    @Test
    public void forwardsEachSupportedModeWithoutChangingItsValue() {
        for (int mode = 0; mode <= 2; mode++) {
            RecordingSetter setter = new RecordingSetter();

            assertTrue(NightModeForwarder.forward(mode, setter));
            assertEquals(1, setter.calls);
            assertEquals(mode, setter.lastMode);
        }
    }

    @Test
    public void leavesUnknownModesToTheOriginalMethod() {
        RecordingSetter setter = new RecordingSetter();

        assertFalse(NightModeForwarder.forward(-1, setter));
        assertFalse(NightModeForwarder.forward(3, setter));
        assertEquals(0, setter.calls);
    }

    private static final class RecordingSetter implements NightModeForwarder.ModeSetter {
        int calls;
        int lastMode = -1;

        @Override
        public void setNightMode(int mode) {
            calls++;
            lastMode = mode;
        }
    }
}
