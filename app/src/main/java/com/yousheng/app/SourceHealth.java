package com.yousheng.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 音源健康监控：记录每次搜索的成功/失败次数和平均耗时，设置页的测速结果里展示。 */
public final class SourceHealth {

    private static final String PREF = "yousheng";
    private static final String KEY = "source_health";

    private SourceHealth() {}

    public static synchronized void record(Context ctx, String key, boolean ok, long tookMs) {
        if (ctx == null || key == null || key.isEmpty()) return;
        try {
            SharedPreferences sp = ctx.getApplicationContext()
                    .getSharedPreferences(PREF, Context.MODE_PRIVATE);
            JSONObject all = new JSONObject(sp.getString(KEY, "{}"));
            JSONObject o = all.optJSONObject(key);
            if (o == null) o = new JSONObject();
            o.put("ok", o.optInt("ok", 0) + (ok ? 1 : 0));
            o.put("fail", o.optInt("fail", 0) + (ok ? 0 : 1));
            double avg = o.optDouble("avg_ms", 0);
            long ms = Math.max(0, tookMs);
            avg = avg <= 0 ? ms : avg * 0.7 + ms * 0.3;
            o.put("avg_ms", Math.round(avg));
            o.put("last_ok", ok);
            o.put("last_time", System.currentTimeMillis());
            all.put(key, o);
            sp.edit().putString(KEY, all.toString()).apply();
        } catch (Exception ignored) {}
    }

    /** 按 Sources.SOURCES 的顺序返回每个音源的健康摘要。 */
    public static synchronized List<String> summaryLines(Context ctx) {
        List<String> lines = new ArrayList<>();
        try {
            SharedPreferences sp = ctx.getApplicationContext()
                    .getSharedPreferences(PREF, Context.MODE_PRIVATE);
            JSONObject all = new JSONObject(sp.getString(KEY, "{}"));
            for (Sources.SourceInfo s : Sources.SOURCES) {
                JSONObject o = all.optJSONObject(s.key);
                if (o == null) continue;
                int ok = o.optInt("ok", 0);
                int fail = o.optInt("fail", 0);
                long avg = o.optLong("avg_ms", 0);
                lines.add(s.name + " · 成功 " + ok + " · 失败 " + fail
                        + " · 平均 " + avg + "ms");
            }
        } catch (Exception ignored) {}
        if (lines.isEmpty()) {
            return Collections.singletonList("暂无历史统计（搜索或测速后自动累积）");
        }
        return lines;
    }
}
