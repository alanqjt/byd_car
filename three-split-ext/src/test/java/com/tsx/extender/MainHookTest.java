package com.tsx.extender;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.StringReader;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class MainHookTest {

    @Test
    public void parseLinesSkipsCommentsAndBlankLines() throws Exception {
        String raw = "# ThreeSplitExt\n\n  com.tencent.mm  \n# disabled\ncom.netease.cloudmusic\n";
        List<String> parsed = ThreeSplitApps.parseLines(new BufferedReader(new StringReader(raw)));
        assertEquals(Arrays.asList("com.tencent.mm", "com.netease.cloudmusic"), parsed);
    }

    @Test
    public void mergeAppsAppendsUniqueAndPreservesOrder() {
        List<String> original = Arrays.asList("com.byd.launchermap", "com.tencent.qqmusic");
        List<String> extra = Arrays.asList("com.tencent.qqmusic", "com.tencent.mm", "com.ss.android.ugc.aweme");
        List<String> merged = ThreeSplitApps.mergeApps(original, extra);
        assertEquals(
                Arrays.asList("com.byd.launchermap", "com.tencent.qqmusic", "com.tencent.mm", "com.ss.android.ugc.aweme"),
                merged
        );
    }
}
