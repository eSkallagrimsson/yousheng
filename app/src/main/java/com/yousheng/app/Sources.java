package com.yousheng.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;

/** 6 个平台适配器 + 跨源回退。逻辑与桌面版一致。 */
public class Sources {

    public static class Stream {
        public String url;
        public Map<String, String> headers = new HashMap<>();
        public String mime = "audio/mpeg";
        public String quality = "";
        public int bitrate = 0;
    }

    public static class SourceInfo {
        public String key, name, color;
        public boolean reliable;
        public SourceInfo(String k, String n, String c, boolean r) {
            key = k; name = n; color = c; reliable = r;
        }
    }

    public static final List<SourceInfo> SOURCES = new ArrayList<SourceInfo>() {{
        add(new SourceInfo("kuwo", "酷我音乐", "#f5a623", false));
        add(new SourceInfo("bilibili", "哔哩哔哩", "#fb7299", true));
        add(new SourceInfo("netease", "网易云音乐", "#e60026", false));
        add(new SourceInfo("qq", "QQ音乐", "#31c27c", false));
        add(new SourceInfo("kugou", "酷狗音乐", "#2ca2f9", false));
        add(new SourceInfo("audius", "Audius", "#cc0fe0", true));
        add(new SourceInfo("fivesing", "5sing", "#00a6ff", true));
        add(new SourceInfo("jamendo", "Jamendo", "#00b8a9", true));
    }};

    // 用户在设置里填的登录 Cookie
    public static final Map<String, String> COOKIES = new HashMap<>();

    // 音质偏好：0=标准，1=高品，2=无损优先
    private static volatile int qualityPref = 1;
    public static void setQualityPref(int p) {
        int v = Math.max(0, Math.min(2, p));
        if (v != qualityPref) {
            qualityPref = v;
            STREAM_CACHE.clear();
        }
    }
    public static int getQualityPref() { return qualityPref; }

    // 解析结果短时缓存：用于下一首预取和播放失败后的重试，减少切歌空窗
    private static final long STREAM_TTL_MS = 4 * 60 * 1000L;
    private static final class CachedStream {
        final Stream stream;
        final long expireAt;
        CachedStream(Stream s, long t) { stream = s; expireAt = t; }
    }
    private static final java.util.Map<String, CachedStream> STREAM_CACHE =
            java.util.Collections.synchronizedMap(
                    new java.util.LinkedHashMap<String, CachedStream>(32, 0.75f, true) {
                        @Override protected boolean removeEldestEntry(
                                java.util.Map.Entry<String, CachedStream> eldest) {
                            return size() > 24;
                        }
                    });

    private static String q(String s) {
        try { return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20"); }
        catch (Exception e) { return ""; }
    }

    private static String clean(String s) {
        if (s == null) return "";
        s = s.replace("<em class=\"keyword\">", "").replace("</em>", "")
             .replace("&nbsp;", " ").replace("&amp;", "&").replace("&quot;", "\"")
             .replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">");
        return s.replaceAll("\\s+", " ").trim();
    }

    private static Map<String, String> hdr(String key, String referer) {
        Map<String, String> h = new HashMap<>();
        h.put("Referer", referer);
        String ck = COOKIES.get(key);
        if (ck != null && !ck.isEmpty()) h.put("Cookie", ck);
        return h;
    }

    // ============================================================ 搜索
    public interface SearchProgressListener {
        /** 某个音源返回（成功或失败）后回调，调用线程是后台线程；tookMs 为本次请求耗时 */
        void onSourceResult(String key, List<Track> tracks, boolean ok, long tookMs);
        /** 本次搜索的所有音源都结束后回调一次；被取消时不回调 */
        void onFinished();
    }

    /** 一次渐进式搜索的句柄，可随时取消。 */
    public static class SearchSession {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final AtomicBoolean finished = new AtomicBoolean(false);
        private final AtomicInteger remaining;
        private final SearchProgressListener listener;
        private final OkHttpClient client = Http.newIsolatedShortClient();
        private final int total;

        SearchSession(int total, SearchProgressListener listener) {
            this.total = total;
            this.remaining = new AtomicInteger(total);
            this.listener = listener;
        }

        public int total() { return total; }
        public boolean isCancelled() { return cancelled.get(); }

        public void cancel() {
            if (cancelled.getAndSet(true)) return;
            try { client.dispatcher().cancelAll(); } catch (Exception ignored) {}
        }

        void sourceDone() {
            if (remaining.decrementAndGet() <= 0) finish();
        }

        private void finish() {
            if (!finished.compareAndSet(false, true)) return;
            try { client.dispatcher().executorService().shutdown(); } catch (Exception ignored) {}
            try { client.connectionPool().evictAll(); } catch (Exception ignored) {}
            if (!cancelled.get() && listener != null) {
                try { listener.onFinished(); } catch (Exception ignored) {}
            }
        }

        OkHttpClient client() { return client; }
    }

    /** 与 searchAll / searchProgress 相同的源过滤规则，用于显示“x / 总数”进度。 */
    public static int countTargets(List<String> keys) {
        int n = 0;
        for (SourceInfo s : SOURCES) {
            if (keys != null && !keys.isEmpty() && !keys.contains(s.key)) continue;
            n++;
        }
        return n;
    }

    /** 跨源合并去重使用的曲目指纹（同名同歌手）。 */
    public static String mergeKey(Track t) {
        if (t == null) return "";
        return normKey(t.title) + "|" + normKey(t.artist);
    }

    /**
     * 渐进式搜索：每个音源独立线程 + 独立的短超时客户端；
     * 谁先返回先回调，cancel() 会真正取消这次搜索仍在进行的 HTTP 请求。
     */
    public static SearchSession searchProgress(final String keyword, List<String> keys, final int page,
                                               final SearchProgressListener listener) {
        final List<SourceInfo> targets = new ArrayList<>();
        for (SourceInfo s : SOURCES) {
            if (keys != null && !keys.isEmpty() && !keys.contains(s.key)) continue;
            targets.add(s);
        }
        final SearchSession session = new SearchSession(targets.size(), listener);
        if (targets.isEmpty()) {
            session.sourceDone();
            return session;
        }
        for (final SourceInfo s : targets) {
            Thread t = new Thread(() -> {
                if (session.isCancelled()) {
                    session.sourceDone();
                    return;
                }
                List<Track> r = new ArrayList<>();
                boolean ok = false;
                long t0 = System.currentTimeMillis();
                Http.setThreadClient(session.client());
                try {
                    List<Track> got = search(s.key, keyword, page);
                    if (got != null) r = got;
                    ok = true;
                } catch (Exception ignored) {
                } finally {
                    Http.clearThreadClient();
                }
                long tookMs = System.currentTimeMillis() - t0;
                if (!session.isCancelled()) {
                    try { listener.onSourceResult(s.key, r, ok, tookMs); } catch (Exception ignored) {}
                }
                session.sourceDone();
            });
            t.setDaemon(true);
            t.start();
        }
        return session;
    }

    public static List<Track> searchAll(String keyword, List<String> keys, int page) {
        final List<SourceInfo> targets = new ArrayList<>();
        for (SourceInfo s : SOURCES) {
            if (keys != null && !keys.isEmpty() && !keys.contains(s.key)) continue;
            targets.add(s);
        }
        final Map<String, List<Track>> results = new HashMap<>();
        List<Thread> threads = new ArrayList<>();
        for (final SourceInfo s : targets) {
            Thread t = new Thread(() -> {
                try {
                    List<Track> r = search(s.key, keyword, page);
                    synchronized (results) { results.put(s.key, r); }
                } catch (Exception ignored) {}
            });
            t.setDaemon(true);
            threads.add(t);
            t.start();
        }
        // 所有源共享 8 秒总预算：到点返回已有结果，不再逐个累加等待
        long deadline = System.currentTimeMillis() + 8000;
        for (Thread t : threads) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) break;
            try { t.join(left); } catch (InterruptedException ignored) { break; }
        }
        List<Track> out = new ArrayList<>();
        synchronized (results) {
            for (SourceInfo s : targets) {
                List<Track> r = results.get(s.key);
                if (r != null) out.addAll(r);
            }
        }
        // 跨源去重：同名同歌手只保留最先出现的一条
        List<Track> dedup = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (Track t : out) {
            if (seen.add(mergeKey(t))) dedup.add(t);
        }
        return dedup;
    }

    private static String normKey(String s) {
        return normalizeName(s);
    }

    /** 曲名/歌手归一化：去掉括号中的版本信息，只保留各语言的字母和数字。 */
    public static String normalizeName(String s) {
        if (s == null) return "";
        s = s.replaceAll("\\([^)]*\\)|\\[[^]]*\\]|[（【].*?[）】]", "");
        return s.replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase(java.util.Locale.ROOT);
    }

    public static List<Track> search(String key, String keyword, int page) throws Exception {
        if ("kuwo".equals(key)) return kuwoSearch(keyword, page);
        if ("bilibili".equals(key)) return biliSearch(keyword, page);
        if ("audius".equals(key)) return audiusSearch(keyword, page);
        if ("netease".equals(key)) return neteaseSearch(keyword, page);
        if ("qq".equals(key)) return qqSearch(keyword, page);
        if ("kugou".equals(key)) return kugouSearch(keyword, page);
        if ("fivesing".equals(key)) return fivesingSearch(keyword, page);
        if ("jamendo".equals(key)) return jamendoSearch(keyword, page);
        return new ArrayList<>();
    }

    // ------------------------------------------------------------ 酷我
    private static List<Track> kuwoSearch(String kw, int page) throws Exception {
        String url = "https://search.kuwo.cn/r.s?client=kt&all=" + q(kw)
                + "&pn=" + (page - 1) + "&rn=20&uid=0&ver=kwplayer_ar_9.2.2.1&vipver=1"
                + "&show_copyright_off=1&newver=1&ft=music&cluster=0&strategy=2012"
                + "&encoding=utf8&rformat=json&mobi=1";
        JSONObject o = Http.getJson(url, hdr("kuwo", "https://www.kuwo.cn/"));
        JSONArray arr = o.optJSONArray("abslist");
        List<Track> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject it = arr.optJSONObject(i);
            if (it == null) continue;
            String rid = it.optString("MUSICRID").replace("MUSIC_", "");
            Track t = new Track();
            t.id = rid;
            t.source = "kuwo";
            t.title = clean(it.optString("NAME"));
            t.artist = clean(it.optString("ARTIST"));
            t.album = clean(it.optString("ALBUM"));
            t.duration = parseInt(it.optString("DURATION"));
            t.extra.put("rid", rid);
            if (!rid.isEmpty() && !t.title.isEmpty()) { Entitlement.apply(t, it); out.add(t); }
        }
        return out;
    }

    private static Stream kuwoResolve(Track t) {
        try {
            String rid = t.extra.optString("rid", t.id);
            String u = "https://antiserver.kuwo.cn/anti.s?type=convert_url&format=mp3"
                    + "&response=url&rid=MUSIC_" + rid;
            String url = Http.getText(u, hdr("kuwo", "https://www.kuwo.cn/")).trim();
            if (!url.startsWith("http")) return null;
            Stream s = new Stream();
            s.url = url;
            s.headers.put("Referer", "https://www.kuwo.cn/");
            s.headers.put("User-Agent", Http.UA);
            s.quality = "标准";
            s.bitrate = 128;
            return s;
        } catch (Exception e) { return null; }
    }

    // ------------------------------------------------------------ B站
    private static String buvid = "";

    private static void ensureBuvid() {
        if (!buvid.isEmpty()) return;
        try {
            JSONObject o = Http.getJson("https://api.bilibili.com/x/frontend/finger/spi");
            buvid = o.optJSONObject("data").optString("b_3");
        } catch (Exception ignored) {}
    }

    private static Map<String, String> biliHdr() {
        ensureBuvid();
        Map<String, String> h = new HashMap<>();
        h.put("Referer", "https://www.bilibili.com/");
        String ck = COOKIES.get("bilibili");
        h.put("Cookie", (ck == null || ck.isEmpty() ? "" : ck + "; ") + "buvid3=" + buvid);
        return h;
    }

    private static List<Track> biliSearch(String kw, int page) throws Exception {
        JSONObject o = Http.getJson("https://api.bilibili.com/x/web-interface/search/type"
                + "?search_type=video&keyword=" + q(kw) + "&page=" + page, biliHdr());
        JSONObject data = o.optJSONObject("data");
        JSONArray arr = data == null ? null : data.optJSONArray("result");
        List<Track> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject it = arr.optJSONObject(i);
            if (it == null || !"video".equals(it.optString("type"))) continue;
            String bv = it.optString("bvid");
            if (bv.isEmpty()) continue;
            Track t = new Track();
            t.id = bv;
            t.source = "bilibili";
            t.title = clean(it.optString("title"));
            t.artist = clean(it.optString("author"));
            t.album = "哔哩哔哩";
            t.duration = parseBiliDur(it.opt("duration"));
            t.cover = it.optString("pic");
            t.extra.put("bvid", bv);
            Entitlement.apply(t, it);
            out.add(t);
        }
        return out;
    }

    private static int parseBiliDur(Object v) {
        if (v == null) return 0;
        if (v instanceof Number) return ((Number) v).intValue();
        String s = String.valueOf(v);
        try {
            String[] p = s.split(":");
            int sec = 0;
            for (String x : p) sec = sec * 60 + Integer.parseInt(x);
            return sec;
        } catch (Exception e) { return 0; }
    }

    private static Stream biliResolve(Track t) {
        try {
            String bv = t.extra.optString("bvid", t.id);
            int cid = t.extra.optInt("cid", 0);
            if (cid == 0) {
                JSONObject v = Http.getJson("https://api.bilibili.com/x/web-interface/view?bvid=" + bv, biliHdr());
                JSONObject d = v.optJSONObject("data");
                if (d == null) return null;
                cid = d.optJSONArray("pages").optJSONObject(0).optInt("cid");
                if (cid == 0) return null;
            }
            JSONObject p = Http.getJson("https://api.bilibili.com/x/player/playurl?bvid=" + bv
                    + "&cid=" + cid + "&fnval=16&fourk=1", biliHdr());
            JSONObject d = p.optJSONObject("data");
            if (d == null) return null;
            JSONObject dash = d.optJSONObject("dash");
            if (dash == null) return null;
            JSONArray audios = dash.optJSONArray("audio");
            if (audios == null || audios.length() == 0) return null;
            JSONObject best = null;
            int bw = 0;
            for (int i = 0; i < audios.length(); i++) {
                JSONObject a = audios.optJSONObject(i);
                int b = a.optInt("bandwidth");
                if (best == null || b > bw) { best = a; bw = b; }
            }
            Stream s = new Stream();
            s.url = best.optString("baseUrl");
            if (s.url.isEmpty()) s.url = best.optString("base_url");
            s.mime = "audio/mp4";
            s.bitrate = bw / 1000;
            s.quality = (bw / 1000) + "kbps";
            s.headers.put("Referer", "https://www.bilibili.com/");
            s.headers.put("User-Agent", Http.UA);
            return s;
        } catch (Exception e) { return null; }
    }

    // ------------------------------------------------------------ Audius
    private static List<Track> audiusSearch(String kw, int page) throws Exception {
        JSONObject o = Http.getJson("https://discoveryprovider.audius.co/v1/tracks/search?query="
                + q(kw) + "&limit=20");
        JSONArray arr = o.optJSONArray("data");
        List<Track> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject it = arr.optJSONObject(i);
            if (it == null) continue;
            String id = it.optString("id");
            if (id.isEmpty()) continue;
            Track t = new Track();
            t.id = id;
            t.source = "audius";
            t.title = clean(it.optString("title"));
            JSONObject user = it.optJSONObject("user");
            t.artist = user == null ? "" : clean(user.optString("name"));
            t.duration = it.optInt("duration");
            JSONObject art = it.optJSONObject("artwork");
            if (art != null) t.cover = art.optString("480x480");
            t.extra.put("id", id);
            out.add(t);
        }
        return out;
    }

    private static Stream audiusResolve(Track t) {
        try {
            String id = t.extra.optString("id", t.id);
            String url = "https://discoveryprovider.audius.co/v1/tracks/" + id + "/stream";
            long len = Http.contentLength(url, null);
            Stream s = new Stream();
            s.url = url;
            s.headers.put("User-Agent", Http.UA);
            s.mime = "audio/mpeg";
            s.quality = "完整";
            s.bitrate = 192;
            return s;
        } catch (Exception e) { return null; }
    }

    // ------------------------------------------------------------ 网易云
    private static List<Track> neteaseSearch(String kw, int page) throws Exception {
        final String offset = String.valueOf((page - 1) * 20);
        JSONObject o;
        try {
            // cloudsearch 会直接返回专辑封面 picUrl，列表里不用再逐首补图
            o = Http.getJson("https://music.163.com/api/cloudsearch/pc?s=" + q(kw)
                    + "&type=1&limit=20&offset=" + offset, hdr("netease", "https://music.163.com/"));
        } catch (Exception e) {
            o = Http.getJson("https://music.163.com/api/search/get?s=" + q(kw)
                    + "&type=1&limit=20&offset=" + offset, hdr("netease", "https://music.163.com/"));
        }
        JSONObject result = o.optJSONObject("result");
        JSONArray arr = result == null ? null : result.optJSONArray("songs");
        List<Track> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject it = arr.optJSONObject(i);
            if (it == null) continue;
            Track t = new Track();
            t.id = it.optString("id");
            t.source = "netease";
            t.title = clean(it.optString("name"));
            StringBuilder sb = new StringBuilder();
            JSONArray artists = it.optJSONArray("ar");
            if (artists == null) artists = it.optJSONArray("artists");
            if (artists != null) {
                for (int j = 0; j < artists.length(); j++) {
                    JSONObject a = artists.optJSONObject(j);
                    if (a == null) continue;
                    if (j > 0) sb.append("/");
                    sb.append(a.optString("name"));
                }
            }
            t.artist = sb.toString();
            JSONObject al = it.optJSONObject("al");
            if (al == null) al = it.optJSONObject("album");
            if (al != null) {
                t.album = clean(al.optString("name"));
                String pic = al.optString("picUrl");
                if (pic != null && !pic.isEmpty()) t.cover = pic;
            } else {
                t.album = clean(it.optString("album"));
            }
            int dur = it.optInt("dt", it.optInt("duration", 0));
            t.duration = dur > 1000 ? dur / 1000 : dur;
            t.extra.put("sid", t.id);
            Entitlement.apply(t, it);
            out.add(t);
        }
        return out;
    }

    /** 翻译/罗马音歌词：优先取当前网易云歌曲，找不到时用歌名歌手回退匹配网易云。 */
    public static String lyricTranslation(Track t) {
        try {
            if ("netease".equals(t.source)) {
                String s = neteaseTranslatedLyric(t);
                if (s != null && !s.trim().isEmpty()) return s;
            }
        } catch (Exception ignored) {}
        try {
            List<Track> cands = neteaseSearch((t.title + " " + t.artist).trim(), 1);
            for (Track c : cands) {
                String s = neteaseTranslatedLyric(c);
                if (s != null && !s.trim().isEmpty()) return s;
            }
        } catch (Exception ignored) {}
        return "";
    }

    private static String neteaseTranslatedLyric(Track t) {
        try {
            String sid = t.extra.optString("sid", t.id);
            JSONObject o = Http.getJson("https://music.163.com/api/song/lyric?id=" + sid
                    + "&lv=1&kv=1&tv=-1&rv=-1", hdr("netease", "https://music.163.com/"));
            JSONObject tr = o.optJSONObject("tlyric");
            String s = tr == null ? "" : tr.optString("lyric");
            if (s == null || s.trim().isEmpty()) {
                JSONObject ro = o.optJSONObject("romalrc");
                s = ro == null ? "" : ro.optString("lyric");
            }
            return s == null ? "" : s;
        } catch (Exception e) { return ""; }
    }

    private static String neteaseLyric(Track t) {
        try {
            String sid = t.extra.optString("sid", t.id);
            JSONObject o = Http.getJson("https://music.163.com/api/song/lyric?id=" + sid
                    + "&lv=1&kv=1&tv=-1", hdr("netease", "https://music.163.com/"));
            JSONObject lrc = o.optJSONObject("lrc");
            return lrc == null ? "" : lrc.optString("lyric");
        } catch (Exception e) { return ""; }
    }

    private static Stream neteaseResolve(Track t) {
        try {
            String sid = t.extra.optString("sid", t.id);
            int pref = qualityPref;
            int[] brs = pref == 0 ? new int[]{128000, 192000, 320000}
                    : pref == 2 ? new int[]{999000, 320000, 192000, 128000}
                    : new int[]{320000, 192000, 128000};
            for (int br : brs) {
                JSONObject o = Http.getJson("https://music.163.com/api/song/enhance/player/url?ids=["
                        + sid + "]&br=" + br, hdr("netease", "https://music.163.com/"));
                JSONArray data = o.optJSONArray("data");
                if (data == null || data.length() == 0) continue;
                String url = data.optJSONObject(0).optString("url");
                if (url != null && url.startsWith("http")) {
                    Stream s = new Stream();
                    s.url = url;
                    s.headers.put("Referer", "https://music.163.com/");
                    s.headers.put("User-Agent", Http.UA);
                    s.quality = br >= 999000 ? "无损" : (br == 320000 ? "高品" : "标准");
                    s.bitrate = br >= 999000 ? 1000 : br / 1000;
                    return s;
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    // ------------------------------------------------------------ QQ
    private static List<Track> qqSearch(String kw, int page) throws Exception {
        String url = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?w=" + q(kw)
                + "&format=json&n=20&p=" + page + "&new_json=1&cr=1";
        JSONObject o = Http.getJson(url, hdr("qq", "https://y.qq.com/"));
        JSONObject data = o.optJSONObject("data");
        JSONObject song = data == null ? null : data.optJSONObject("song");
        JSONArray arr = song == null ? null : song.optJSONArray("list");
        List<Track> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject it = arr.optJSONObject(i);
            if (it == null) continue;
            String mid = it.optString("mid");
            if (mid.isEmpty()) mid = it.optString("songmid");
            if (mid.isEmpty()) continue;
            Track t = new Track();
            t.id = mid;
            t.source = "qq";
            t.title = clean(it.optString("title"));
            JSONArray singers = it.optJSONArray("singer");
            StringBuilder sb = new StringBuilder();
            if (singers != null) {
                for (int j = 0; j < singers.length(); j++) {
                    JSONObject sg = singers.optJSONObject(j);
                    if (sg == null) continue;
                    if (j > 0) sb.append("/");
                    sb.append(sg.optString("name"));
                }
            }
            t.artist = sb.toString();
            JSONObject album = it.optJSONObject("album");
            String albumMid = "";
            if (album != null) {
                t.album = clean(album.optString("name"));
                albumMid = album.optString("mid");
            } else {
                t.album = clean(it.optString("album"));
                albumMid = it.optString("albummid");
            }
            if (!albumMid.isEmpty()) {
                t.cover = "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg";
            }
            t.duration = it.optInt("interval");
            t.extra.put("mid", mid);
            Entitlement.apply(t, it);
            out.add(t);
        }
        return out;
    }

    private static Stream qqResolve(Track t) {
        try {
            String mid = t.extra.optString("mid", t.id);
            JSONObject payload = new JSONObject();
            JSONObject req0 = new JSONObject();
            req0.put("module", "vkey.GetVkeyServer");
            req0.put("method", "CgiGetVkey");
            JSONObject param = new JSONObject();
            param.put("guid", "10000");
            param.put("songmid", new JSONArray().put(mid));
            param.put("songtype", new JSONArray().put(0));
            param.put("uin", "0");
            param.put("loginflag", 1);
            param.put("platform", "20");
            req0.put("param", param);
            payload.put("req_0", req0);
            JSONObject comm = new JSONObject();
            comm.put("uin", 0);
            comm.put("format", "json");
            comm.put("ct", 24);
            comm.put("cv", 0);
            payload.put("comm", comm);
            String text = Http.postJson("https://u.y.qq.com/cgi-bin/musicu.fcg", payload,
                    hdr("qq", "https://y.qq.com/"));
            JSONObject r = new JSONObject(text).optJSONObject("req_0")
                    .optJSONObject("data");
            if (r == null) return null;
            JSONArray mi = r.optJSONArray("midurlinfo");
            if (mi == null || mi.length() == 0) return null;
            String purl = mi.optJSONObject(0).optString("purl");
            if (purl == null || purl.isEmpty()) return null;
            String sip = r.optJSONArray("sip").optString(0);
            String host = sip.replace("http://", "").replace("https://", "").replaceAll("/+$", "");
            Stream s = new Stream();
            s.url = "https://" + host + "/" + purl.replaceAll("^/+", "");
            s.headers.put("Referer", "https://y.qq.com/");
            s.headers.put("User-Agent", Http.UA);
            s.quality = "标准";
            s.bitrate = 128;
            return s;
        } catch (Exception e) { return null; }
    }

    // ------------------------------------------------------------ 酷狗
    private static List<Track> kugouSearch(String kw, int page) throws Exception {
        String url = "http://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword=" + q(kw)
                + "&page=" + page + "&pagesize=20&showtype=1";
        JSONObject o = Http.getJson(url, hdr("kugou", "http://www.kugou.com/"));
        JSONObject data = o.optJSONObject("data");
        JSONArray arr = data == null ? null : data.optJSONArray("info");
        List<Track> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject it = arr.optJSONObject(i);
            if (it == null) continue;
            String hash = it.optString("hash");
            if (hash.isEmpty()) continue;
            Track t = new Track();
            t.id = hash;
            t.source = "kugou";
            t.title = clean(it.optString("songname"));
            t.artist = clean(it.optString("singername"));
            t.album = clean(it.optString("album_name"));
            t.duration = it.optInt("duration");
            t.extra.put("hash", hash);
            Entitlement.apply(t, it);
            out.add(t);
        }
        return out;
    }

    private static Stream kugouResolve(Track t) {
        try {
            String hash = t.extra.optString("hash", t.id);
            String key = md5(hash + "kgcloudv2");
            JSONObject o = Http.getJson("https://trackercdn.kugou.com/i/v2/?key=" + key
                    + "&hash=" + hash + "&br=hq&appid=1005&pid=2&cmd=25&behavior=play",
                    hdr("kugou", "https://www.kugou.com/"));
            JSONArray urls = o.optJSONArray("url");
            if (urls == null || urls.length() == 0) return null;
            Stream s = new Stream();
            s.url = urls.optString(0);
            s.headers.put("Referer", "https://www.kugou.com/");
            s.headers.put("User-Agent", Http.UA);
            s.quality = "高品";
            s.bitrate = 320;
            return s;
        } catch (Exception e) { return null; }
    }

    // ------------------------------------------------------------ 5sing（翻唱/原创）
    private static Map<String, String> fivesingHdr() {
        Map<String, String> h = new HashMap<>();
        h.put("Referer", "http://www.5sing.kugou.com/");
        h.put("User-Agent", Http.UA);
        return h;
    }

    private static List<Track> fivesingSearch(String kw, int page) throws Exception {
        String url = "http://search.5sing.kugou.com/home/json?keyword=" + q(kw)
                + "&sort=1&page=" + page + "&filter=0&type=0";
        JSONObject o = Http.getJson(url, fivesingHdr());
        JSONArray arr = o.optJSONArray("list");
        List<Track> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject it = arr.optJSONObject(i);
            if (it == null) continue;
            String sid = it.optString("songId");
            if (sid.isEmpty()) continue;
            Track t = new Track();
            t.id = sid;
            t.source = "fivesing";
            t.title = clean(it.optString("songName"));
            t.artist = clean(it.optString("singer"));
            t.album = "5sing";
            t.extra.put("songid", sid);
            t.extra.put("songtype", it.optString("typeEname", "yc"));
            if (!t.title.isEmpty()) out.add(t);
        }
        return out;
    }

    private static Stream fivesingResolve(Track t) {
        try {
            String sid = t.extra.optString("songid", t.id);
            String stype = t.extra.optString("songtype", "yc");
            String url = "http://mobileapi.5sing.kugou.com/song/getSongUrl?songid="
                    + q(sid) + "&songtype=" + q(stype);
            JSONObject o = Http.getJson(url, fivesingHdr());
            JSONObject d = o.optJSONObject("data");
            if (d == null) return null;
            int pref = qualityPref;
            String[] keys = pref == 0 ? new String[]{"lqurl", "hqurl", "squrl", "flacurl"}
                    : pref == 2 ? new String[]{"flacurl", "squrl", "hqurl", "lqurl"}
                    : new String[]{"squrl", "hqurl", "lqurl", "flacurl"};
            for (String k : keys) {
                String link = d.optString(k);
                if (!link.startsWith("http")) continue;
                Stream s = new Stream();
                s.url = link;
                s.mime = "flacurl".equals(k) ? "audio/flac" : "audio/mpeg";
                s.quality = "flacurl".equals(k) ? "无损" : (("squrl".equals(k) || "hqurl".equals(k)) ? "高品" : "标准");
                s.bitrate = "flacurl".equals(k) ? 1000 : ("squrl".equals(k) ? 320 : ("hqurl".equals(k) ? 192 : 128));
                s.headers.put("User-Agent", Http.UA);
                s.headers.put("Referer", "http://www.5sing.kugou.com/");
                return s;
            }
        } catch (Exception ignored) {}
        return null;
    }

    // ------------------------------------------------------------ Jamendo（国际独立音乐）
    private static String sha1(String s) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
            byte[] b = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    private static Map<String, String> jamendoHdr() {
        String rnd = String.valueOf(Math.random());
        Map<String, String> h = new HashMap<>();
        h.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36");
        h.put("x-jam-version", "4rkl5f");
        h.put("x-jam-call", "$" + sha1("/api/search" + rnd) + "*" + rnd + "~");
        h.put("x-requested-with", "XMLHttpRequest");
        h.put("Referer", "https://www.jamendo.com/search");
        h.put("Accept", "application/json");
        return h;
    }

    private static List<Track> jamendoSearch(String kw, int page) throws Exception {
        String url = "https://www.jamendo.com/api/search?query=" + q(kw)
                + "&type=track&limit=20&identities=www&offset=" + ((page - 1) * 20);
        String text = Http.getText(url, jamendoHdr());
        List<Track> out = new ArrayList<>();
        JSONArray arr;
        if (text.trim().startsWith("[")) arr = new JSONArray(text);
        else arr = new JSONObject(text).optJSONArray("results");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject it = arr.optJSONObject(i);
            if (it == null) continue;
            String id = it.optString("id");
            if (id.isEmpty()) continue;
            Track t = new Track();
            t.id = id;
            t.source = "jamendo";
            t.title = clean(it.optString("name"));
            JSONObject ar = it.optJSONObject("artist");
            JSONObject al = it.optJSONObject("album");
            t.artist = clean(ar == null ? it.optString("artist_name") : ar.optString("name"));
            t.album = clean(al == null ? it.optString("album_name") : al.optString("name"));
            t.duration = it.optInt("duration", 0);
            JSONObject cover = it.optJSONObject("cover");
            if (cover != null && cover.optJSONObject("small") != null) {
                JSONObject small = cover.optJSONObject("small");
                t.cover = small.optString("size200", small.optString("size100", ""));
            }
            t.extra.put("id", id);
            if (!t.title.isEmpty()) out.add(t);
        }
        return out;
    }

    private static Stream jamendoResolve(Track t) {
        try {
            String id = t.extra.optString("id", t.id);
            if (id.isEmpty()) return null;
            Stream s = new Stream();
            s.url = "https://prod-1.storage.jamendo.com/download/track/" + id + "/flac/";
            s.mime = "audio/flac";
            s.quality = "无损 FLAC";
            s.bitrate = 1000;
            s.headers.put("User-Agent", Http.UA);
            return s;
        } catch (Exception e) { return null; }
    }


    // ------------------------------------------------------------ 网易云公开榜单
    /** 网易云歌单/榜单（公开接口，无需登录）。3778678 热歌榜 / 3779629 新歌榜 / 19723756 飙升榜 */
    public static List<Track> fetchChart(int playlistId) {
        List<Track> out = new ArrayList<>();
        try {
            Map<String, String> h = hdr("netease", "https://music.163.com/");
            JSONObject d = Http.getJson("https://music.163.com/api/playlist/detail?id=" + playlistId, h);
            JSONObject res = d.optJSONObject("result");
            if (res == null) res = d.optJSONObject("playlist");
            JSONArray tracks = res == null ? null : res.optJSONArray("tracks");
            if (tracks == null) return out;
            for (int i = 0; i < tracks.length(); i++) {
                JSONObject o = tracks.optJSONObject(i);
                if (o == null) continue;
                Track t = new Track();
                t.id = o.optString("id");
                t.source = "netease";
                t.title = o.optString("name");
                JSONArray ar = o.optJSONArray("artists");
                if (ar == null) ar = o.optJSONArray("ar");
                if (ar != null && ar.length() > 0) {
                    JSONObject a0 = ar.optJSONObject(0);
                    if (a0 != null) t.artist = a0.optString("name");
                }
                JSONObject al = o.optJSONObject("album");
                if (al == null) al = o.optJSONObject("al");
                if (al != null) {
                    t.album = al.optString("name");
                    t.cover = al.optString("picUrl");
                }
                int dur = o.optInt("dt", o.optInt("duration", 0));
                t.duration = dur > 1000 ? dur / 1000 : dur;
                try { t.extra.put("sid", t.id); } catch (Exception ignored) {}
                if (!t.title.isEmpty()) out.add(t);
            }
        } catch (Exception ignored) {}
        return out;
    }

    // ============================================================ 解析
    public static Stream resolve(Track t) {
        return resolve(t, true);
    }

    private static boolean looksComplete(Stream s, int expectedSeconds) {
        if (s == null || s.url == null || s.url.isEmpty()) return false;
        if (expectedSeconds <= 0) return true;
        long total = Http.contentLength(s.url, s.headers);
        if (total <= 0) return true;
        long expect = (long) expectedSeconds * (s.bitrate > 0 ? s.bitrate : 128) * 1000 / 8;
        return total >= expect * 0.5;
    }

    public static Stream resolve(Track t, boolean allowFallback) {
        if (t == null) return null;
        if (!"local".equals(t.source)) {
            CachedStream c = STREAM_CACHE.get(t.key());
            if (c != null && c.expireAt > System.currentTimeMillis()) return c.stream;
        }
        Stream s = resolveUncached(t, allowFallback);
        if (s != null && s.url != null && !s.url.isEmpty() && !"local".equals(t.source)) {
            STREAM_CACHE.put(t.key(), new CachedStream(s, System.currentTimeMillis() + STREAM_TTL_MS));
        }
        return s;
    }

    private static Stream resolveUncached(Track t, boolean allowFallback) {
        if ("local".equals(t.source)) {
            Stream local = new Stream();
            local.url = t.extra.optString("uri", t.id);
            local.mime = "audio/mpeg";
            local.quality = "本地";
            return local;
        }
        Stream own = null;
        try {
            if ("kuwo".equals(t.source)) own = kuwoResolve(t);
            else if ("bilibili".equals(t.source)) own = biliResolve(t);
            else if ("audius".equals(t.source)) own = audiusResolve(t);
            else if ("netease".equals(t.source)) own = neteaseResolve(t);
            else if ("qq".equals(t.source)) own = qqResolve(t);
            else if ("kugou".equals(t.source)) own = kugouResolve(t);
            else if ("fivesing".equals(t.source)) own = fivesingResolve(t);
            else if ("jamendo".equals(t.source)) own = jamendoResolve(t);
        } catch (Exception ignored) {}
        if (looksComplete(own, t.duration)) return own;
        if (!allowFallback) return null;

        // 第三方解析中转（配置驱动，可换源）
        try {
            Stream relay = Relays.resolve(t);
            if (looksComplete(relay, t.duration)) return relay;
        } catch (Exception ignored) {}

        // 回退：拿 B 站 / Audius 找同一首。必须校验标题/歌手/时长，避免“条上是 A，实际放成 B”。
        String query = (t.title + " " + t.artist).trim();
        for (String key : new String[]{"bilibili", "audius"}) {
            try {
                List<Track> cands = search(key, query, 1);
                List<Track> top = new ArrayList<>();
                for (Track c : cands) {
                    if (c.duration > 1800 || !compatibleTrack(t, c)) continue;
                    top.add(c);
                    if (top.size() >= 5) break;
                }
                for (Track c : top) {
                    Stream s = "bilibili".equals(key) ? biliResolve(c) : audiusResolve(c);
                    if (looksComplete(s, c.duration)) return s;
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    private static String normText(String s) {
        if (s == null) return "";
        String out = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC)
                .toLowerCase(java.util.Locale.ROOT);
        return out.replaceAll("[\\p{Punct}\\s·・、，。！？【】（）《》「」『』\\-–—|｜~～]+", "");
    }

    static boolean compatibleTrack(Track a, Track b) {
        if (a == null || b == null) return false;
        String at = normText(a.title), bt = normText(b.title);
        if (at.isEmpty() || bt.isEmpty()) return false;
        if (!(bt.contains(at) || at.contains(bt))) return false;
        String aa = normText(a.artist), ba = normText(b.artist);
        boolean unknownArtist = aa.isEmpty() || aa.equals("未知") || aa.equals("unknown");
        if (!unknownArtist && !ba.isEmpty()) {
            if (!(ba.contains(aa) || bt.contains(aa))) return false;
        }
        if (a.duration > 0 && b.duration > 0) {
            long diff = Math.abs((long) a.duration - b.duration);
            if (diff > Math.max(120, a.duration / 3)) return false;
        }
        return true;
    }

    public static Stream resolveAndGetHit(Track t) {
        return null; // 由播放层用 resolve 的结果处理，命中轨记录在 resolveHit
    }

    public static Track lastHit;

    public static synchronized void resolveWithHit(Track t) {
        lastHit = null;
        Stream s = resolve(t);
        if (s == null) return;
        lastHit = t;
    }

    // ============================================================ 歌词
    public static String lyric(Track t) {
        try {
            if ("netease".equals(t.source)) {
                String s = neteaseLyric(t);
                if (s != null && !s.trim().isEmpty()) return s;
            }
        } catch (Exception ignored) {}
        // 回退到网易云
        try {
            List<Track> cands = neteaseSearch((t.title + " " + t.artist).trim(), 1);
            for (Track c : cands) {
                String s = neteaseLyric(c);
                if (s != null && !s.trim().isEmpty()) return s;
            }
        } catch (Exception ignored) {}
        // 回退到酷我歌词
        try {
            if ("kuwo".equals(t.source)) {
                String s = kuwoLyric(t.extra.optString("rid", t.id));
                if (s != null && !s.trim().isEmpty()) return s;
            }
        } catch (Exception ignored) {}
        try {
            List<Track> kc = kuwoSearch((t.title + " " + t.artist).trim(), 1);
            for (Track c : kc) {
                String s = kuwoLyric(c.extra.optString("rid", c.id));
                if (s != null && !s.trim().isEmpty()) return s;
            }
        } catch (Exception ignored) {}
        return "";
    }

    private static String kuwoLyric(String rid) {
        try {
            if (rid == null || rid.isEmpty()) return "";
            JSONObject o = Http.getJson("https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=" + rid,
                    hdr("kuwo", "https://m.kuwo.cn/"));
            JSONObject data = o.optJSONObject("data");
            JSONArray list = data == null ? null : data.optJSONArray("lrclist");
            if (list == null || list.length() == 0) return "";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < list.length(); i++) {
                JSONObject it = list.optJSONObject(i);
                if (it == null) continue;
                String line = it.optString("lineLyric");
                if (line == null || line.trim().isEmpty()) continue;
                double sec = it.optDouble("time", 0);
                int ms = (int) Math.round(sec * 1000);
                sb.append(String.format(java.util.Locale.US, "[%02d:%02d.%02d]", ms / 60000, (ms / 1000) % 60, (ms % 1000) / 10));
                sb.append(line).append("\n");
            }
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    /** 同名同歌手的其他可用源（一歌多源） */
    public static List<Track> multiSource(Track t) {
        List<Track> out = new ArrayList<>();
        if (t == null) return out;
        try {
            List<Track> res = searchAll((t.title + " " + t.artist).trim(), null, 1);
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            for (Track c : res) {
                if (c == null) continue;
                if (!normKey(c.title).equals(normKey(t.title))) continue;
                if (!normKey(c.artist).equals(normKey(t.artist))) continue;
                if (seen.add(c.source)) out.add(c);
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** 解析封面：优先已带的 cover，否则酷我 songinfo 的 pic，再不行用网易云搜索同名歌曲兜底 */
    public static String coverFor(Track t) {
        if (t == null) return "";
        if (t.cover != null && !t.cover.isEmpty()) return t.cover;
        if ("local".equals(t.source)) return "";
        if (t.title == null || t.title.trim().isEmpty()) return "";
        try {
            if ("kuwo".equals(t.source)) {
                String rid = t.extra.optString("rid", t.id);
                JSONObject o = Http.getJson("https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=" + rid,
                        hdr("kuwo", "https://m.kuwo.cn/"));
                JSONObject data = o.optJSONObject("data");
                JSONObject info = data == null ? null : data.optJSONObject("songinfo");
                if (info != null) {
                    String pic = info.optString("pic");
                    if (pic != null && !pic.isEmpty()) return pic;
                }
            }
        } catch (Exception ignored) {}
        try {
            List<Track> r = neteaseSearch((t.title + " " + t.artist).trim(), 1);
            final String wantTitle = normKey(t.title);
            final String wantArtist = normKey(t.artist);
            for (Track c : r) {
                if (c == null || c.cover == null || c.cover.isEmpty()) continue;
                if (!wantTitle.equals(normKey(c.title))) continue;
                if (!wantArtist.isEmpty() && !wantArtist.equals(normKey(c.artist))) continue;
                return c.cover;
            }
        } catch (Exception ignored) {}
        return "";
    }

    public static class PlaylistInfo {
        public String id = "";
        public String name = "";
        public String cover = "";
        public int trackCount = 0;
        public long playCount = 0;
    }

    /** 按关键词找网易云公开歌单，给发现页“唱片架”卡片提供真实歌单内容。 */
    public static PlaylistInfo searchPlaylist(String keyword) {
        return searchPlaylist(keyword, 0);
    }

    public static PlaylistInfo searchPlaylist(String keyword, int offset) {
        try {
            String url = "https://music.163.com/api/search/get?type=1000&s=" + q(keyword)
                    + "&limit=1&offset=" + Math.max(0, offset);
            JSONObject o = Http.getJson(url, hdr("netease", "https://music.163.com/"));
            JSONObject result = o.optJSONObject("result");
            JSONArray arr = result == null ? null : result.optJSONArray("playlists");
            if (arr == null || arr.length() == 0) return null;
            JSONObject p = arr.optJSONObject(0);
            if (p == null) return null;
            PlaylistInfo info = new PlaylistInfo();
            info.id = p.optString("id");
            info.name = p.optString("name");
            info.cover = p.optString("coverImgUrl");
            info.trackCount = p.optInt("trackCount", 0);
            info.playCount = p.optLong("playCount", 0);
            return info.name.isEmpty() ? null : info;
        } catch (Exception e) {
            return null;
        }
    }

    /** 从网易云歌单 ID 导入曲目（默认最多 200 首）。 */
    public static List<Track> importNeteasePlaylist(String plId) throws Exception {
        return importNeteasePlaylist(plId, 200);
    }

    /**
     * 新版歌单详情只返回前 10 首完整曲目，其余要靠 trackIds 分批取 song/detail。
     * 这里按 trackIds 的顺序补全，并把毫秒时长换算成秒。
     */
    public static List<Track> importNeteasePlaylist(String plId, int maxTracks) throws Exception {
        if (maxTracks <= 0) maxTracks = 60;
        List<Track> out = new ArrayList<>();
        JSONObject o = Http.getJson("https://music.163.com/api/v6/playlist/detail?id=" + plId + "&n=1000",
                hdr("netease", "https://music.163.com/"));
        JSONObject pl = o.optJSONObject("playlist");
        if (pl == null) pl = o.optJSONObject("result");
        if (pl == null) return out;
        java.util.Map<String, JSONObject> known = new java.util.HashMap<>();
        JSONArray tracks = pl.optJSONArray("tracks");
        if (tracks != null) {
            for (int i = 0; i < tracks.length(); i++) {
                JSONObject s = tracks.optJSONObject(i);
                if (s != null) known.put(s.optString("id"), s);
            }
        }
        List<String> ordered = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        JSONArray ids = pl.optJSONArray("trackIds");
        if (ids != null && ids.length() > 0) {
            for (int i = 0; i < ids.length() && ordered.size() < maxTracks; i++) {
                JSONObject it = ids.optJSONObject(i);
                if (it == null) continue;
                String id = it.optString("id");
                if (!id.isEmpty() && seen.add(id)) ordered.add(id);
            }
        } else if (tracks != null) {
            for (int i = 0; i < tracks.length() && ordered.size() < maxTracks; i++) {
                JSONObject s = tracks.optJSONObject(i);
                if (s == null) continue;
                String id = s.optString("id");
                if (!id.isEmpty() && seen.add(id)) ordered.add(id);
            }
        }
        List<String> missing = new ArrayList<>();
        for (String id : ordered) if (!known.containsKey(id)) missing.add(id);
        for (int st = 0; st < missing.size(); st += 100) {
            int en = Math.min(missing.size(), st + 100);
            StringBuilder sb = new StringBuilder("[");
            for (int j = st; j < en; j++) {
                if (j > st) sb.append(',');
                sb.append(missing.get(j));
            }
            sb.append(']');
            try {
                JSONObject d = Http.getJson("https://music.163.com/api/song/detail?ids=" + q(sb.toString()),
                        hdr("netease", "https://music.163.com/"));
                JSONArray songs = d.optJSONArray("songs");
                if (songs != null) {
                    for (int j = 0; j < songs.length(); j++) {
                        JSONObject s = songs.optJSONObject(j);
                        if (s != null) known.put(s.optString("id"), s);
                    }
                }
            } catch (Exception ignored) {}
        }
        for (String id : ordered) {
            JSONObject s = known.get(id);
            if (s == null) continue;
            Track t = parseNeteaseTrack(s);
            if (!t.id.isEmpty() && !t.title.isEmpty()) out.add(t);
            if (out.size() >= maxTracks) break;
        }
        return out;
    }

    public static Track parseNeteaseTrack(JSONObject s) {
        Track t = new Track();
        t.id = s.optString("id");
        t.source = "netease";
        t.title = s.optString("name");
        JSONArray ar = s.optJSONArray("ar");
        if (ar == null) ar = s.optJSONArray("artists");
        StringBuilder sb = new StringBuilder();
        if (ar != null) {
            for (int j = 0; j < ar.length(); j++) {
                JSONObject a = ar.optJSONObject(j);
                if (a == null) continue;
                if (sb.length() > 0) sb.append(" / ");
                sb.append(a.optString("name"));
            }
        }
        t.artist = sb.toString();
        JSONObject al = s.optJSONObject("al");
        if (al == null) al = s.optJSONObject("album");
        if (al != null) {
            t.album = al.optString("name");
            t.cover = al.optString("picUrl");
        }
        int dur = s.optInt("dt", s.optInt("duration", 0));
        t.duration = dur > 1000 ? dur / 1000 : dur;
        try { t.extra.put("sid", t.id); } catch (Exception ignored) {}
        Entitlement.apply(t, s);
        return t;
    }

    // ============================================================ 工具
    private static int parseInt(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }

    private static String md5(String s) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
            byte[] b = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }
}
