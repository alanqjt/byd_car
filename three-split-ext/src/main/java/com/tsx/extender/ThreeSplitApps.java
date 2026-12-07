package com.tsx.extender;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 纯 Java 配置列表解析与合并工具，供 MainHook、MainActivity 与 JVM 单测共用。
 */
final class ThreeSplitApps {

    static final String CONF_PATH = "/data/system/three_split_apps.txt";

    private ThreeSplitApps() {
    }

    static List<String> parseLines(BufferedReader reader) throws IOException {
        List<String> apps = new ArrayList<>();
        String line;
        while ((line = reader.readLine()) != null) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                apps.add(trimmed);
            }
        }
        return apps;
    }

    static List<String> mergeApps(List<String> original, List<String> extra) {
        Set<String> merged = new LinkedHashSet<>(original);
        merged.addAll(extra);
        return new ArrayList<>(merged);
    }
}
