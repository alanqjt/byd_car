package com.qjt.dualviewnav;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DualViewLayoutMathTest {
    @Test
    public void splitBoundsCoverFullWidthWithoutOverlapOn1920x1080() {
        DualViewLayoutMath.SplitBounds b = DualViewLayoutMath.computeSplitBounds(1920, 1080, 0.50f, 4);
        assertTrue(b.valid);
        assertEquals(1920, b.leftWidth + b.dividerWidth + b.rightWidth);
        assertEquals(b.leftWidth, b.dividerLeft);
        assertEquals(b.leftWidth + b.dividerWidth, b.rightLeft);
        assertEquals(958, b.leftWidth);
        assertEquals(958, b.rightWidth);
    }

    @Test
    public void splitBoundsRejectPortraitOrTooNarrowWindows() {
        assertFalse(DualViewLayoutMath.computeSplitBounds(1080, 1920, 0.55f, 4).valid);
        assertFalse(DualViewLayoutMath.computeSplitBounds(640, 480, 0.55f, 4).valid);
        assertTrue(DualViewLayoutMath.computeSplitBounds(1280, 720, 0.50f, 2).valid);
    }

    @Test
    public void leftLaneRectsStayStrictlyInsideLeftPane() {
        int leftW = 1072;
        int totalH = 1080;
        DualViewLayoutMath.LaneRects r = DualViewLayoutMath.computeLeftPaneLaneRects(leftW, totalH);
        assertTrue(r.normalX > 0 && r.normalW > 0);
        assertTrue(r.normalX + r.normalW <= leftW);
        assertTrue(r.normalY + r.normalH <= totalH);
        assertTrue(r.safeX >= r.normalX);
        assertTrue(r.safeX + r.safeW <= leftW);
        assertTrue(r.safeY + r.safeH <= totalH);
    }

    @Test
    public void leftProjectionAdjustsXOnlyWhenDualActive() {
        float[] orig = new float[] {0.56f, 0.74f};
        float[] inactive = DualViewLayoutMath.adjustLeftProjection(orig, false);
        assertEquals(0.56f, inactive[0], 0.001f);
        assertEquals(0.74f, inactive[1], 0.001f);

        float[] active = DualViewLayoutMath.adjustLeftProjection(orig, true);
        assertEquals(DualViewLayoutMath.DUAL_LEFT_PROJECTION_X, active[0], 0.001f);
        assertEquals(0.74f, active[1], 0.001f);
    }

    @Test
    public void displayDecisionHandlesAutoNaviOverlaysMultiWindowAndManualToggle() {
        DualViewConfig cfg = DualViewConfig.defaults();

        // Auto-enables in NaviFragment.
        DualViewLayoutMath.DisplayDecision inNavi = DualViewLayoutMath.decideDisplay(
                cfg, DualViewLayoutMath.FRAGMENT_NAVI, true, false, false, true, null);
        assertTrue(inNavi.showDual);
        assertTrue(inNavi.showTogglePill);

        // Auto-collapses when search/route overlay sits on top.
        DualViewLayoutMath.DisplayDecision inOverlay = DualViewLayoutMath.decideDisplay(
                cfg, DualViewLayoutMath.FRAGMENT_OVERLAY, true, false, false, true, Boolean.TRUE);
        assertFalse(inOverlay.showDual);
        assertFalse(inOverlay.showTogglePill);

        // Respects manual OFF during navigation.
        DualViewLayoutMath.DisplayDecision manualOff = DualViewLayoutMath.decideDisplay(
                cfg, DualViewLayoutMath.FRAGMENT_NAVI, true, false, false, true, Boolean.FALSE);
        assertFalse(manualOff.showDual);
        assertTrue(manualOff.showTogglePill);

        // Home/cruise stays single-view by default but shows toggle pill; manual ON enables dual.
        DualViewLayoutMath.DisplayDecision inHomeDefault = DualViewLayoutMath.decideDisplay(
                cfg, DualViewLayoutMath.FRAGMENT_MAIN, false, false, false, true, null);
        assertFalse(inHomeDefault.showDual);
        assertTrue(inHomeDefault.showTogglePill);

        DualViewLayoutMath.DisplayDecision inHomeManualOn = DualViewLayoutMath.decideDisplay(
                cfg, DualViewLayoutMath.FRAGMENT_MAIN, false, false, false, true, Boolean.TRUE);
        assertTrue(inHomeManualOn.showDual);
        assertTrue(inHomeManualOn.showTogglePill);

        // System split-screen or PHUD conflict disables dual-view cleanly.
        assertFalse(DualViewLayoutMath.decideDisplay(
                cfg, DualViewLayoutMath.FRAGMENT_NAVI, true, true, false, true, Boolean.TRUE).showDual);
        assertFalse(DualViewLayoutMath.decideDisplay(
                cfg, DualViewLayoutMath.FRAGMENT_NAVI, true, false, true, true, Boolean.TRUE).showDual);
    }

    @Test
    public void classifyFragmentNamesRecognizesNaviMainAndOverlays() {
        assertEquals(DualViewLayoutMath.FRAGMENT_NAVI,
                DualViewLayoutMath.classifyFragmentName("com.autosdk.drive.navi.view.fragment.NaviFragment"));
        assertEquals(DualViewLayoutMath.FRAGMENT_NAVI,
                DualViewLayoutMath.classifyFragmentName("com.autosdk.drive.navi.view.fragment.NaviSimFragment"));
        assertEquals(DualViewLayoutMath.FRAGMENT_MAIN,
                DualViewLayoutMath.classifyFragmentName("com.autosdk.map.view.fragment.MainFragment"));
        assertEquals(DualViewLayoutMath.FRAGMENT_OVERLAY,
                DualViewLayoutMath.classifyFragmentName("com.autosdk.search.view.fragment.SearchHomeFragment"));
        assertEquals(DualViewLayoutMath.FRAGMENT_OVERLAY,
                DualViewLayoutMath.classifyFragmentName("com.autosdk.drive.route.RouteResultMapFragment"));
    }
}
