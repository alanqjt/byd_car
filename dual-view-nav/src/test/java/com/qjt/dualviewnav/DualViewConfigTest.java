package com.qjt.dualviewnav;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DualViewConfigTest {
    @Test
    public void defaultsAreWithinSafeBounds() {
        DualViewConfig cfg = DualViewConfig.defaults();
        assertTrue(cfg.enabled);
        assertTrue(cfg.autoEnableOnNavi);
        assertTrue(cfg.allowManualInCruise);
        assertTrue(cfg.showFloatingToggle);
        assertEquals(0.50f, cfg.splitRatio, 0.001f);
        assertEquals(DualViewConfig.MODE_2D_FOLLOW, cfg.rightMode);
        assertEquals(13.8f, cfg.rightZoomLevel, 0.001f);
        assertEquals(12, cfg.rightFps);
        assertEquals(10, cfg.recenterDelaySec);
        assertTrue(cfg.roundedCardFrame);
        assertFalse(cfg.showRightToolbar);
    }

    @Test
    public void constructorClampsOutOfRangeValues() {
        DualViewConfig cfg = new DualViewConfig(
                true, false, false, true,
                0.10f, 99, 30.0f, 120, 1);
        assertEquals(DualViewConfig.MIN_SPLIT_RATIO, cfg.splitRatio, 0.001f);
        assertEquals(DualViewConfig.MODE_2D_FOLLOW, cfg.rightMode);
        assertEquals(DualViewConfig.MAX_RIGHT_ZOOM, cfg.rightZoomLevel, 0.001f);
        assertEquals(DualViewConfig.MAX_RIGHT_FPS, cfg.rightFps);
        assertEquals(DualViewConfig.MIN_RECENTER_SEC, cfg.recenterDelaySec);

        DualViewConfig nanCfg = new DualViewConfig(
                false, true, true, false,
                Float.NaN, DualViewConfig.MODE_OVERVIEW, Float.POSITIVE_INFINITY, 2, 99);
        assertEquals(DualViewConfig.DEFAULT_SPLIT_RATIO, nanCfg.splitRatio, 0.001f);
        assertEquals(DualViewConfig.MODE_OVERVIEW, nanCfg.rightMode);
        assertEquals(DualViewConfig.DEFAULT_RIGHT_ZOOM, nanCfg.rightZoomLevel, 0.001f);
        assertEquals(DualViewConfig.MIN_RIGHT_FPS, nanCfg.rightFps);
        assertEquals(DualViewConfig.MAX_RECENTER_SEC, nanCfg.recenterDelaySec);
    }

    @Test
    public void serializeDeserializeRoundTripPreservesAllFields() {
        DualViewConfig original = new DualViewConfig(
                false, true, false, true,
                0.625f, DualViewConfig.MODE_2D_NORTH, 13.4f, 15, 18,
                false, true);
        String raw = original.serialize();
        DualViewConfig parsed = DualViewConfig.deserialize(raw);
        assertEquals(original, parsed);
    }

    @Test
    public void deserializeIgnoresMalformedLinesAndFallsBack() {
        String raw = "# comment\nbad_line\n"
                + "enabled=0\n"
                + "split_ratio=not_a_float\n"
                + "right_mode=1\n"
                + "right_fps=14\n";
        DualViewConfig parsed = DualViewConfig.deserialize(raw);
        assertFalse(parsed.enabled);
        assertEquals(DualViewConfig.DEFAULT_SPLIT_RATIO, parsed.splitRatio, 0.001f);
        assertEquals(DualViewConfig.MODE_OVERVIEW, parsed.rightMode);
        assertEquals(14, parsed.rightFps);
    }

    @Test
    public void modeCyclesPredictably() {
        int m = DualViewConfig.MODE_2D_FOLLOW;
        assertEquals("2D前路", DualViewConfig.rightModeLabel(m));
        m = DualViewConfig.nextRightMode(m);
        assertEquals(DualViewConfig.MODE_OVERVIEW, m);
        assertEquals("全览", DualViewConfig.rightModeLabel(m));
        m = DualViewConfig.nextRightMode(m);
        assertEquals(DualViewConfig.MODE_2D_NORTH, m);
        assertEquals("北上", DualViewConfig.rightModeLabel(m));
        m = DualViewConfig.nextRightMode(m);
        assertEquals(DualViewConfig.MODE_2D_FOLLOW, m);
    }

    @Test
    public void immutableMutatorsUpdateSingleFieldAndClampSafely() {
        DualViewConfig cfg = DualViewConfig.defaults()
                .withEnabled(false)
                .withAutoEnableOnNavi(false)
                .withAllowManualInCruise(false)
                .withShowFloatingToggle(false)
                .withRoundedCardFrame(false)
                .withShowRightToolbar(true)
                .withSplitRatio(0.62f)
                .withRightMode(DualViewConfig.MODE_OVERVIEW)
                .withRightZoomLevel(12.6f)
                .withRightFps(99);
        assertFalse(cfg.enabled);
        assertFalse(cfg.autoEnableOnNavi);
        assertFalse(cfg.allowManualInCruise);
        assertFalse(cfg.showFloatingToggle);
        assertFalse(cfg.roundedCardFrame);
        assertTrue(cfg.showRightToolbar);
        assertEquals(0.62f, cfg.splitRatio, 0.001f);
        assertEquals(DualViewConfig.MODE_OVERVIEW, cfg.rightMode);
        assertEquals(12.6f, cfg.rightZoomLevel, 0.001f);
        assertEquals(DualViewConfig.MAX_RIGHT_FPS, cfg.rightFps);
        assertEquals(cfg, DualViewConfig.deserialize(cfg.serialize()));
    }
}
