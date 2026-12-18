package com.yousheng.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * 推荐引擎的本地实现：
 * - 每日推荐按“当天”缓存，依据收藏 / 最近播放的歌手做多源搜索，再用榜单兜底；
 * - 私人 FM 用当前歌曲线索持续补充同歌手/相近曲目。
 * 所有方法都会发起网络请求，请在后台线程调用。
 */
public final class Recommend {

    private static final String PREF = "yousheng";
    private static final String KEY_DAILY = "daily_picks_v1";
    private static final int DAILY_SIZE = 30;

    private Recommend() {}

    public static String dayKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    /** 每日推荐：同一天内直接读缓存，forceNew=true 时强制重新生成。 */
    public static synchronized List<Track> daily(Context ctx, boolean forceNew) {
        SharedPreferences sp = ctx.getApplicationContext()
                .getSharedPreferences(PREF, Context.MODE_PRIVATE);
        String today = dayKey();
        if (!forceNew) {
            List<Track> cached = loadCache(sp, today);
            if (!cached.isEmpty()) return cached;
        }
        List<Track> out = generate();
        if (!out.isEmpty()) saveCache(sp, today, out);
        return out;
    }

    /** 私人 FM 的初始队列：优先用今日推荐，再兜底用热门榜单，最后打乱顺序。 */
    public static List<Track> initialFm(Context ctx) {
        List<Track> out = new ArrayList<>(daily(ctx, false));
        if (out.isEmpty()) out.addAll(chartFallback(DAILY_SIZE, new HashSet<String>(), new HashSet<String>()));
        Collections.shuffle(out, new Random());
        return out;
    }

    /**
     * 私人 FM 续播批次：以当前歌曲的歌手为种子做多源搜索，排除队列里已经有的曲目。
     * excludeKeys 用 source:id，excludeMerges 用“标题|歌手”，防止同曲换源重复出现。
     */
    public static List<Track> fmNextBatch(Track seed, Set<String> excludeKeys,
                                         Set<String> excludeMerges, int limit) {
        List<String> kws = new ArrayList<>();
        if (seed != null && seed.artist != null) {
            String ar = seed.artist.trim();
            if (!ar.isEmpty()) kws.add(ar);
        }
        if (kws.isEmpty() && seed != null && seed.title != null && !seed.title.trim().isEmpty()) {
            kws.add(seed.title.trim());
        }
        if (kws.isEmpty()) kws.add("热门");
        if (limit <= 0) limit = 12;
        Set<String> keys = excludeKeys == null ? new HashSet<String>() : excludeKeys;
        Set<String> merges = excludeMerges == null ? new HashSet<String>() : excludeMerges;
        List<Track> out = searchArtists(kws, keys, merges, limit);
        if (out.size() < limit) {
            for (Track t : chartFallback(limit, keys, merges)) {
                if (out.size() >= limit) break;
                addIfNew(out, t, keys, merges, limit);
            }
        }
        if (out.size() < limit) {
            Set<String> k2 = new HashSet<>(keys);
            Set<String> m2 = new HashSet<>(merges);
            for (Track t : out) { k2.add(t.key()); m2.add(Sources.mergeKey(t)); }
            for (Track t : searchArtists(Collections.singletonList("热门"), k2, m2, limit - out.size())) {
                addIfNew(out, t, k2, m2, limit);
            }
        }
        return out;
    }

    // ------------------------------------------------------------ 生成逻辑

    private static List<Track> generate() {
        List<String> kws = seedArtists(2);
        if (kws.isEmpty()) kws.add("热门");
        Set<String> excludeKeys = new HashSet<>();
        Set<String> excludeMerges = new HashSet<>();
        collectKnown(excludeKeys, excludeMerges);

        List<Track> out = searchArtists(kws, excludeKeys, excludeMerges, DAILY_SIZE);
        if (out.size() < DAILY_SIZE) {
            for (Track t : chartFallback(DAILY_SIZE, excludeKeys, excludeMerges)) {
                if (out.size() >= DAILY_SIZE) break;
                addIfNew(out, t, excludeKeys, excludeMerges, DAILY_SIZE);
            }
        }
        return out;
    }

    /** 收藏、最近播放里的歌手，按最近优先取前 max 个。 */
    private static List<String> seedArtists(int max) {
        List<String> out = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        // 收藏从后往前更像“最近喜欢”
        JSONArray fav = Store.favorites();
        for (int i = fav.length() - 1; i >= 0 && out.size() < max; i--) {
            JSONObject o = fav.optJSONObject(i);
            if (o == null) continue;
            String ar = o.optString("artist").trim();
            if (!ar.isEmpty() && seen.add(ar)) out.add(ar);
        }
        JSONArray his = Store.history();
        for (int i = 0; i < his.length() && out.size() < max; i++) {
            JSONObject o = his.optJSONObject(i);
            if (o == null) continue;
            String ar = o.optString("artist").trim();
            if (!ar.isEmpty() && seen.add(ar)) out.add(ar);
        }
        return out;
    }

    private static void collectKnown(Set<String> keys, Set<String> merges) {
        JSONArray[] arrs = {Store.favorites(), Store.history()};
        for (JSONArray a : arrs) {
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                String k = o.optString("key");
                if (k != null && !k.isEmpty()) keys.add(k);
                String m = Sources.mergeKey(Track.fromJson(o));
                if (m != null && !m.isEmpty()) merges.add(m);
            }
        }
    }

    private static List<Track> searchArtists(List<String> kws, Set<String> excludeKeys,
                                             Set<String> excludeMerges, int limit) {
        final int n = kws.size();
        final List<String> enabled = Store.enabledSources();
        final Map<Integer, List<Track>> got = Collections.synchronizedMap(new HashMap<Integer, List<Track>>());
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            final int idx = i;
            Thread th = new Thread(() -> {
                try {
                    List<Track> r = Sources.searchAll(kws.get(idx), enabled, 1);
                    got.put(idx, r == null ? new ArrayList<Track>() : r);
                } catch (Exception ignored) {
                    got.put(idx, new ArrayList<Track>());
                }
            });
            th.setDaemon(true);
            threads.add(th);
            th.start();
        }
        long deadline = System.currentTimeMillis() + 9000;
        for (Thread th : threads) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) break;
            try { th.join(left); } catch (InterruptedException ignored) { break; }
        }
        List<Track> out = new ArrayList<>();
        Set<String> k2 = new HashSet<>(excludeKeys == null ? new HashSet<String>() : excludeKeys);
        Set<String> m2 = new HashSet<>(excludeMerges == null ? new HashSet<String>() : excludeMerges);
        // 轮流从每个歌手取一首，结果更均衡
        int round = 0;
        while (out.size() < limit) {
            boolean any = false;
            for (int i = 0; i < n && out.size() < limit; i++) {
                List<Track> r;
                synchronized (got) { r = got.get(i); }
                if (r == null || round >= r.size()) continue;
                any = true;
                Track t = r.get(round);
                if (accept(t)) addIfNew(out, t, k2, m2, limit);
            }
            if (!any) break;
            round++;
        }
        return out;
    }

    private static List<Track> chartFallback(int limit, Set<String> excludeKeys,
                                             Set<String> excludeMerges) {
        List<Track> out = new ArrayList<>();
        try {
            List<Track> chart = Sources.fetchChart(3778678);
            for (Track t : chart) {
                if (out.size() >= limit) break;
                addIfNew(out, t, excludeKeys, excludeMerges, limit);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static boolean accept(Track t) {
        if (t == null) return false;
        if (t.title == null || t.title.trim().isEmpty()) return false;
        if (t.id == null || t.id.isEmpty()) return false;
        if (t.duration > 1200) return false;      // 过滤长时间合集/直播回放
        return true;
    }

    private static void addIfNew(List<Track> out, Track t, Set<String> keys,
                                 Set<String> merges, int limit) {
        if (out.size() >= limit || !accept(t)) return;
        if (keys.contains(t.key())) return;
        String m = Sources.mergeKey(t);
        if (m != null && merges.contains(m)) return;
        out.add(t);
        keys.add(t.key());
        if (m != null) merges.add(m);
    }

    // ------------------------------------------------------------ 缓存

    private static void saveCache(SharedPreferences sp, String day, List<Track> tracks) {
        try {
            JSONArray arr = new JSONArray();
            for (Track t : tracks) arr.put(t.toJson());
            JSONObject o = new JSONObject();
            o.put("day", day);
            o.put("tracks", arr);
            sp.edit().putString(KEY_DAILY, o.toString()).apply();
        } catch (Exception ignored) {}
    }

    private static List<Track> loadCache(SharedPreferences sp, String day) {
        List<Track> out = new ArrayList<>();
        try {
            String raw = sp.getString(KEY_DAILY, "");
            if (raw == null || raw.isEmpty()) return out;
            JSONObject o = new JSONObject(raw);
            if (!day.equals(o.optString("day"))) return out;
            JSONArray arr = o.optJSONArray("tracks");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it != null) out.add(Track.fromJson(it));
            }
        } catch (Exception ignored) {
            out.clear();
        }
        return out;
    }
}
