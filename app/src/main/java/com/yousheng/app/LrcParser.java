package com.yousheng.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** LRC 歌词解析（纯 Java，便于单元测试）。支持一行多个时间标签，结果按时间排序。 */
public final class LrcParser {

    public static class Line {
        public final int timeMs;
        public final String text;

        public Line(int timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }
    }

    private static final Pattern TAG = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]");

    private LrcParser() {}

    public static List<Line> parse(String text) {
        List<Line> out = new ArrayList<>();
        if (text == null) return out;
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            Matcher m = TAG.matcher(line);
            List<Integer> times = new ArrayList<>();
            int end = 0;
            while (m.find()) {
                int min = Integer.parseInt(m.group(1));
                int sec = Integer.parseInt(m.group(2));
                String frac = m.group(3);
                int ms = 0;
                if (frac != null) {
                    if (frac.length() == 1) ms = Integer.parseInt(frac) * 100;
                    else if (frac.length() == 2) ms = Integer.parseInt(frac) * 10;
                    else ms = Integer.parseInt(frac.substring(0, 3));
                }
                times.add((min * 60 + sec) * 1000 + ms);
                end = m.end();
            }
            if (times.isEmpty()) continue;
            String content = line.substring(Math.min(end, line.length())).trim();
            if (content.isEmpty()) continue;
            for (int t : times) out.add(new Line(t, content));
        }
        Collections.sort(out, (a, b) -> Integer.compare(a.timeMs, b.timeMs));
        return out;
    }
}
