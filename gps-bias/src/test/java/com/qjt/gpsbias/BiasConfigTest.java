package com.qjt.gpsbias;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BiasConfigTest {

    @Test
    public void parseAndRoundTripStandardConf() {
        String raw = "# GpsBias config\r\n"
                + "lat=-7.5\r\n"
                + "fwd=1.2\r\n"
                + "enabled=1\r\n"
                + "fused=1\r\n"
                + "fix_time=0\r\n"
                + "still=1\r\n";
        BiasConfig cfg = BiasConfig.parse(raw);
        assertNotNull(cfg);
        assertEquals(-7.5f, cfg.lat, 0.0001f);
        assertEquals(1.2f, cfg.fwd, 0.0001f);
        assertTrue(cfg.enabled);
        assertTrue(cfg.fused);
        assertFalse(cfg.fixTime);
        assertTrue(cfg.still);

        BiasConfig reparsed = BiasConfig.parse(cfg.toConf());
        assertNotNull(reparsed);
        assertEquals(cfg.lat, reparsed.lat, 0.0001f);
        assertEquals(cfg.fwd, reparsed.fwd, 0.0001f);
        assertEquals(cfg.enabled, reparsed.enabled);
        assertEquals(cfg.fused, reparsed.fused);
        assertEquals(cfg.fixTime, reparsed.fixTime);
        assertEquals(cfg.still, reparsed.still);
    }

    @Test
    public void parseAliasKeysAndIgnoreBadLines() {
        String raw = "lat_bias_m=3.5\n"
                + "fwd_bias_m=not-a-number\n"
                + "apply_fused=true\n"
                + "fix=false\n"
                + "still_ok=true\n"
                + "enabled=false\n"
                + "broken_line_without_equals\n";
        BiasConfig cfg = BiasConfig.parse(raw);
        assertNotNull(cfg);
        assertEquals(3.5f, cfg.lat, 0.0001f);
        assertEquals(0.0f, cfg.fwd, 0.0001f);
        assertFalse(cfg.enabled);
        assertTrue(cfg.fused);
        assertFalse(cfg.fixTime);
        assertTrue(cfg.still);
    }

    @Test
    public void parseReturnsNullForEmptyOrCommentsOnly() {
        assertNull(BiasConfig.parse(null));
        assertNull(BiasConfig.parse("   \n# comment\n"));
        assertNull(BiasConfig.parse("unknown=123\n"));
    }

    @Test
    public void clampBoundsAndSpecialFloats() {
        BiasConfig high = new BiasConfig(99f, 50f, true, false, true, false);
        assertEquals(15.0f, high.lat, 0.0001f);
        assertEquals(10.0f, high.fwd, 0.0001f);

        BiasConfig low = new BiasConfig(-99f, -50f, true, false, true, false);
        assertEquals(-15.0f, low.lat, 0.0001f);
        assertEquals(-10.0f, low.fwd, 0.0001f);

        BiasConfig special = new BiasConfig(Float.NaN, Float.POSITIVE_INFINITY, true, false, true, false);
        assertEquals(0.0f, special.lat, 0.0001f);
        assertEquals(0.0f, special.fwd, 0.0001f);
    }

    @Test
    public void stepRoundingAndSignedFormat() {
        assertEquals(-7.4f, BiasConfig.clampStepTenth(-7.5f + 0.1f, -15f, 15f), 0.0001f);
        assertEquals(0.0f, BiasConfig.clampStepTenth(-0.02f, -15f, 15f), 0.0001f);
        assertEquals("0.0 m", BiasConfig.formatSignedMeters(-0.01f));
        assertEquals("+3.5 m", BiasConfig.formatSignedMeters(3.5f));
        assertEquals("-7.5 m", BiasConfig.formatSignedMeters(-7.5f));
    }

    @Test
    public void toConfAvoidsNegativeZeroAndOmitsDefaultStill() {
        BiasConfig cfg = new BiasConfig(-0.0f, -0.0f, true, false, true, false);
        String conf = cfg.toConf();
        assertTrue(conf.contains("lat=0.0\n"));
        assertTrue(conf.contains("fwd=0.0\n"));
        assertFalse(conf.contains("-0.0"));
        assertFalse(conf.contains("still="));
    }
}
