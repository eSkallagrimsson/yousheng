package com.yousheng.app;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * 账号同步：把已登录的原平台账号数据拉进由声。
 * 支持：网易云（歌单 + 我喜欢的音乐 + 听歌记录）、B站（收藏夹 + 观看历史）、
 * 酷狗与酷我（登录态校验、账号歌单与可公开读取的曲目）。
 */
public class SyncCenter {

    public interface Callback { void done(String report); }
    public interface Progress { void onProgress(String text); }

    private static volatile boolean cancelRequested = false;
    public static void cancelSync() { cancelRequested = true; }

    private static boolean apiOk(String raw) {
        return raw != null && (raw.contains("\"code\":200") || raw.contains("\"status\":200"));
    }

    private static String cookieValue(String cookie, String name) {
        if (cookie == null) return "";
        for (String part : cookie.split(";")) {
            String p = part.trim();
            if (p.startsWith(name + "=")) return p.substring(name.length() + 1);
        }
        return "";
    }

    private static boolean biliOk(String raw) {
        return raw != null && raw.contains("\"code\":0");
    }

    /**
     * 手动把本地 B 站收藏夹写回云端：改名、添加/删除 B 站视频；排序仅本地保留。
     */
    public static String pushBilibiliPlaylist(long localId, String localName, List<Track> localTracks) {
        String rk = Store.remoteKeyForPlaylist(localId);
        if (!rk.startsWith("bilibili:")) return "当前歌单不是 B 站同步收藏夹";
        String ck = Sources.COOKIES.get("bilibili");
        if (ck == null || ck.trim().isEmpty()) return "请先登录哔哩哔哩";
        String csrf = cookieValue(ck, "bili_jct");
        String fid = rk.substring("bilibili:".length());
        try {
            Map<String, String> h = hdr("bilibili", "https://www.bilibili.com/");
            java.util.Map<String, String> remoteBvidToAid = new java.util.HashMap<>();
            for (int pn = 1; pn <= 10; pn++) {
                JSONObject items = new JSONObject(Http.getText(
                        "https://api.bilibili.com/x/v3/fav/resource/list?media_id=" + fid
                                + "&pn=" + pn + "&ps=20&platform=web", h));
                JSONObject d = items.optJSONObject("data");
                JSONArray medias = d == null ? null : d.optJSONArray("medias");
                if (medias == null || medias.length() == 0) break;
                for (int i = 0; i < medias.length(); i++) {
                    JSONObject m = medias.optJSONObject(i);
                    if (m == null) continue;
                    String bv = m.optString("bvid");
                    if (!bv.isEmpty()) remoteBvidToAid.put(bv, m.optString("id"));
                }
                if (medias.length() < 20) break;
            }
            java.util.Map<String, Track> localByBvid = new java.util.HashMap<>();
            int unsupported = 0;
            if (localTracks != null) {
                for (Track t : localTracks) {
                    if (t == null) continue;
                    String bv = "bilibili".equals(t.source) ? t.extra.optString("bvid", t.id) : "";
                    if (bv == null || bv.trim().isEmpty()) unsupported++;
                    else localByBvid.put(bv, t);
                }
            }
            String cloudName = localName == null ? "" : localName;
            if (cloudName.startsWith("B站·")) cloudName = cloudName.substring("B站·".length());
            boolean renamed = true;
            if (!cloudName.isEmpty()) {
                String res = postForm("https://api.bilibili.com/x/v3/fav/folder/edit",
                        "media_id=" + enc(fid) + "&title=" + enc(cloudName) + "&csrf=" + enc(csrf), h);
                renamed = biliOk(res);
            }
            int added = 0, addedFail = 0, removed = 0, removedFail = 0;
            for (String bv : localByBvid.keySet()) {
                if (remoteBvidToAid.containsKey(bv)) continue;
                String aid = "";
                try {
                    JSONObject v = new JSONObject(Http.getText(
                            "https://api.bilibili.com/x/web-interface/view?bvid=" + enc(bv), h));
                    JSONObject vd = v.optJSONObject("data");
                    aid = vd == null ? "" : vd.optString("aid");
                } catch (Exception ignored) {}
                if (aid.isEmpty()) { addedFail++; continue; }
                String res = postForm("https://api.bilibili.com/x/v3/fav/resource/deal",
                        "rid=" + enc(aid) + "&type=2&add_media_ids=" + enc(fid)
                                + "&del_media_ids=&platform=web&csrf=" + enc(csrf), h);
                if (biliOk(res)) added++; else addedFail++;
            }
            for (Map.Entry<String, String> e : remoteBvidToAid.entrySet()) {
                if (localByBvid.containsKey(e.getKey())) continue;
                String aid = e.getValue();
                if (aid == null || aid.isEmpty()) { removedFail++; continue; }
                String res = postForm("https://api.bilibili.com/x/v3/fav/resource/deal",
                        "rid=" + enc(aid) + "&type=2&add_media_ids=&del_media_ids=" + enc(fid)
                                + "&platform=web&csrf=" + enc(csrf), h);
                if (biliOk(res)) removed++; else removedFail++;
            }
            return "写回 B 站：" + (renamed ? "改名成功" : "改名失败")
                    + "；新增 " + added + (addedFail > 0 ? "（失败 " + addedFail + "）" : "")
                    + "；删除 " + removed + (removedFail > 0 ? "（失败 " + removedFail + "）" : "")
                    + (unsupported > 0 ? "；" + unsupported + " 首非 B 站歌曲仅保留本地" : "")
                    + "；排序仅本地保留";
        } catch (Exception e) {
            return "写回 B 站失败：" + (e.getMessage() == null ? "网络异常" : e.getMessage());
        }
    }

    /**
     * 手动把本地收藏变化写回网易云：只处理网易云来源歌曲，其他平台歌曲仅本地保留。
     * 需要先同步过一次建立基线，之后本地新增/取消的收藏才会增量写回。
     */
    public static String pushNeteaseLikes() {
        String ck = Sources.COOKIES.get("netease");
        if (ck == null || ck.trim().isEmpty()) return "请先登录网易云";
        try {
            Map<String, String> h = hdr("netease", "https://music.163.com/");
            String csrf = cookieValue(ck, "__csrf");
            JSONObject acc = new JSONObject(Http.getText("https://music.163.com/api/nuser/account/get", h));
            JSONObject account = acc.optJSONObject("account");
            long uid = account == null ? 0 : account.optLong("id");
            if (uid <= 0) return "网易云登录已过期，请重新登录";
            JSONObject like = new JSONObject(postForm("https://music.163.com/api/song/like/get",
                    "uid=" + uid, h));
            JSONArray ids = like.optJSONArray("ids");
            java.util.HashSet<String> remoteIds = new java.util.HashSet<>();
            if (ids != null) for (int i = 0; i < ids.length(); i++) remoteIds.add(ids.optString(i));

            java.util.Map<String, String> local = new java.util.HashMap<>();
            JSONArray favs = Store.favorites();
            for (int i = 0; i < favs.length(); i++) {
                Track t = Track.fromJson(favs.optJSONObject(i));
                if (t == null || !"netease".equals(t.source)) continue;
                String sid = t.extra.optString("sid", t.id);
                if (sid != null && !sid.isEmpty()) local.put(t.key(), sid);
            }
            java.util.HashSet<String> baseKeys = new java.util.HashSet<>();
            java.util.Map<String, String> baseMap = new java.util.HashMap<>();
            JSONArray base = Store.neteaseLikeBaseline();
            for (int i = 0; i < base.length(); i++) {
                JSONObject b = base.optJSONObject(i);
                if (b == null) continue;
                baseKeys.add(b.optString("key"));
                baseMap.put(b.optString("key"), b.optString("sid"));
            }
            int added = 0, removed = 0, failed = 0;
            for (Map.Entry<String, String> e : local.entrySet()) {
                if (baseKeys.contains(e.getKey()) || remoteIds.contains(e.getValue())) continue;
                String res = postForm("https://music.163.com/api/radio/like",
                        "alg=itembased&trackId=" + enc(e.getValue()) + "&like=true&csrf_token=" + enc(csrf), h);
                if (apiOk(res)) added++; else failed++;
            }
            for (Map.Entry<String, String> e : baseMap.entrySet()) {
                if (local.containsKey(e.getKey())) continue;
                String sid = e.getValue();
                if (sid == null || sid.isEmpty()) continue;
                String res = postForm("https://music.163.com/api/radio/like",
                        "alg=itembased&trackId=" + enc(sid) + "&like=false&csrf_token=" + enc(csrf), h);
                if (apiOk(res)) removed++; else failed++;
            }
            JSONArray newBase = new JSONArray();
            for (Map.Entry<String, String> e : local.entrySet()) {
                JSONObject b = new JSONObject();
                b.put("key", e.getKey());
                b.put("sid", e.getValue());
                newBase.put(b);
            }
            Store.setNeteaseLikeBaseline(newBase);
            return "收藏写回：" + (added + removed) + " 首完成（新增喜欢 " + added
                    + "，取消喜欢 " + removed + "）" + (failed > 0 ? "，" + failed + " 首失败" : "")
                    + "；其他平台歌曲仅保留本地";
        } catch (Exception e) {
            return "收藏写回失败：" + (e.getMessage() == null ? "网络异常" : e.getMessage());
        }
    }

    /**
     * 手动把本地同步歌单的修改写回网易云：改名、添加本地网易云歌曲、删除云端已移除歌曲。
     * 排序和本地其他平台的歌曲只在本地保留。阻塞方法，需在后台线程调用。
     */
    public static String pushNeteasePlaylist(long localId, String localName, List<Track> localTracks) {
        String rk = Store.remoteKeyForPlaylist(localId);
        if (!rk.startsWith("netease:")) return "当前只支持把网易云同步歌单写回云端";
        String ck = Sources.COOKIES.get("netease");
        if (ck == null || ck.trim().isEmpty()) return "请先登录网易云";
        String pid = rk.substring("netease:".length());
        try {
            Map<String, String> h = hdr("netease", "https://music.163.com/");
            String csrf = cookieValue(ck, "__csrf");
            List<Track> remote = Sources.importNeteasePlaylist(pid, 1000);
            java.util.HashSet<String> remoteKeys = new java.util.HashSet<>();
            for (Track r : remote) remoteKeys.add(r.key());
            java.util.HashSet<String> localKeys = new java.util.HashSet<>();
            if (localTracks != null) for (Track t : localTracks) if (t != null) localKeys.add(t.key());

            JSONArray addIds = new JSONArray();
            int unsupported = 0;
            if (localTracks != null) {
                for (Track t : localTracks) {
                    if (t == null || remoteKeys.contains(t.key())) continue;
                    String sid = "netease".equals(t.source) ? t.extra.optString("sid", t.id) : "";
                    if (sid == null || sid.trim().isEmpty()) unsupported++;
                    else addIds.put(sid);
                }
            }
            JSONArray delIds = new JSONArray();
            for (Track r : remote) {
                if (localKeys.contains(r.key())) continue;
                String sid = r.extra.optString("sid", r.id);
                if (sid != null && !sid.trim().isEmpty()) delIds.put(sid);
            }

            String cloudName = localName == null ? "" : localName;
            if (cloudName.startsWith("网易云·")) cloudName = cloudName.substring("网易云·".length());
            boolean renamed = cloudName.isEmpty();
            if (!cloudName.isEmpty()) {
                String res = postForm("https://music.163.com/api/playlist/update",
                        "id=" + enc(pid) + "&name=" + enc(cloudName) + "&csrf_token=" + enc(csrf), h);
                renamed = apiOk(res);
            }
            boolean added = addIds.length() == 0;
            if (!added) {
                String res = postForm("https://music.163.com/api/playlist/manipulate/tracks",
                        "op=add&pid=" + enc(pid) + "&trackIds=" + enc(addIds.toString())
                                + "&csrf_token=" + enc(csrf), h);
                added = apiOk(res);
            }
            boolean removed = delIds.length() == 0;
            if (!removed) {
                String res = postForm("https://music.163.com/api/playlist/manipulate/tracks",
                        "op=del&pid=" + enc(pid) + "&trackIds=" + enc(delIds.toString())
                                + "&csrf_token=" + enc(csrf), h);
                removed = apiOk(res);
            }
            return "写回网易云：" + (renamed ? "改名成功" : "改名失败")
                    + "；新增 " + addIds.length() + (added ? " 首成功" : " 首失败")
                    + "；删除 " + delIds.length() + (removed ? " 首成功" : " 首失败")
                    + (unsupported > 0 ? "；" + unsupported + " 首非网易云歌曲仅保留本地" : "")
                    + "；排序仅本地保留";
        } catch (Exception e) {
            return "写回失败：" + (e.getMessage() == null ? "网络异常" : e.getMessage());
        }
    }

    public static void saveCookie(String source, String cookie) {
        if (cookie == null) cookie = "";
        String old = Store.cookies().optString(source, "");
        if (!old.equals(cookie)) {
            cancelSync();
            Store.clearSyncPlatformState(source);
            Store.clearLastSyncMeta();
        }
        Sources.COOKIES.put(source, cookie);
        JSONObject o = Store.cookies();
        try { o.put(source, cookie); } catch (Exception ignored) {}
        Store.setCookies(o);
    }

    private static Map<String, String> hdr(String source, String referer) {
        Map<String, String> h = new HashMap<>();
        h.put("Referer", referer);
        h.put("User-Agent", Http.UA);
        String ck = Sources.COOKIES.get(source);
        if (ck != null && !ck.isEmpty()) h.put("Cookie", ck);
        return h;
    }

    private static String postForm(String url, String body, Map<String, String> headers) throws Exception {
        RequestBody rb = RequestBody.create(body, MediaType.get("application/x-www-form-urlencoded"));
        Request.Builder b = Http.req(url).post(rb);
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getValue() != null) b.header(e.getKey(), e.getValue());
            }
        }
        try (Response r = Http.CLIENT.newCall(b.build()).execute()) {
            if (!r.isSuccessful()) throw new java.io.IOException("HTTP " + r.code());
            ResponseBody out = r.body();
            return out == null ? "" : out.string();
        }
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s == null ? "" : s, "UTF-8"); }
        catch (Exception e) { return ""; }
    }

    // ------------------------------------------------------------ 酷狗 / 酷我
    private static String cookiePrefix(String cookie, String prefix) {
        if (cookie == null) return "";
        for (String part : cookie.split(";")) {
            String p = part.trim();
            if (p.startsWith(prefix)) {
                int i = p.indexOf('=');
                return i > 0 ? p.substring(i + 1).trim() : "";
            }
        }
        return "";
    }

    private static List<String> scrapeIds(String text, String regex) {
        java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
        if (text == null) return new ArrayList<>();
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex).matcher(text);
            while (m.find()) {
                String id = m.group(1);
                if (id == null) {
                    try { id = m.group(2); } catch (Exception ignored) {}
                }
                if (id != null && id.length() >= 3) ids.add(id);
            }
        } catch (Exception ignored) {}
        return new ArrayList<>(ids);
    }

    private static void collectIds(JSONObject obj, java.util.LinkedHashSet<String> out) {
        if (obj == null) return;
        java.util.Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String key = it.next();
            Object value = obj.opt(key);
            if (value instanceof JSONObject) {
                collectIds((JSONObject) value, out);
            } else if (value instanceof JSONArray) {
                JSONArray arr = (JSONArray) value;
                for (int i = 0; i < arr.length() && i < 200; i++) {
                    Object child = arr.opt(i);
                    if (child instanceof JSONObject) collectIds((JSONObject) child, out);
                }
            } else if (("specialid".equals(key) || "listid".equals(key) || "list_id".equals(key)
                    || "playlistid".equals(key) || "playlist_id".equals(key))) {
                String id = String.valueOf(value).trim();
                if (id.matches("[0-9]{3,}")) out.add(id);
            }
        }
    }

    private static String decodeNick(String value) {
        try { return java.net.URLDecoder.decode(value == null ? "" : value, "UTF-8"); }
        catch (Exception e) { return value == null ? "" : value; }
    }

    private static Track kugouTrack(JSONObject it) {
        if (it == null) return null;
        String hash = it.optString("hash");
        if (hash.isEmpty()) return null;
        Track t = new Track();
        t.id = hash;
        t.source = "kugou";
        String filename = it.optString("filename");
        String title = it.optString("songname");
        String artist = it.optString("singername");
        if ((title == null || title.isEmpty()) && filename != null) {
            int p = filename.indexOf(" - ");
            if (p > 0) {
                if (artist == null || artist.isEmpty()) artist = filename.substring(0, p);
                title = filename.substring(p + 3);
            } else {
                title = filename;
            }
        }
        if (artist == null) artist = "";
        t.title = title == null ? "" : title.trim();
        t.artist = artist.trim();
        t.album = it.optString("album_name", "");
        t.duration = it.optInt("duration", 0);
        try { t.extra.put("hash", hash); } catch (Exception ignored) {}
        String cover = it.optString("union_cover", it.optString("imgurl", ""));
        if (!cover.isEmpty()) {
            cover = cover.replace("{size}", "400").replace("http://", "https://");
            if (cover.startsWith("//")) cover = "https:" + cover;
            t.cover = cover;
        }
        return t.title.isEmpty() ? null : t;
    }

    private static Track kuwoTrack(JSONObject it) {
        if (it == null) return null;
        String rid = it.optString("rid");
        String musicrid = it.optString("musicrid");
        if (rid.isEmpty() && musicrid.startsWith("MUSIC_")) rid = musicrid.substring(6);
        if (rid.isEmpty()) return null;
        Track t = new Track();
        t.id = rid;
        t.source = "kuwo";
        t.title = it.optString("name", it.optString("songname", "")).trim();
        t.artist = it.optString("artist", it.optString("singername", "")).trim();
        t.album = it.optString("album", "");
        t.duration = it.optInt("duration", 0);
        try { t.extra.put("rid", rid); } catch (Exception ignored) {}
        String cover = it.optString("pic", it.optString("albumpic", ""));
        if (!cover.isEmpty()) {
            cover = cover.replace("http://", "https://");
            if (cover.startsWith("//")) cover = "https:" + cover;
            t.cover = cover;
        }
        return t.title.isEmpty() ? null : t;
    }

    private static String syncKugou(Progress progress) {
        String ck = Sources.COOKIES.get("kugou");
        if (ck == null || ck.trim().isEmpty()) return null;
        try {
            if (progress != null) progress.onProgress("正在同步酷狗账号…");
            String uid = cookieValue(ck, "userid");
            if (uid.isEmpty()) uid = cookieValue(ck, "kg_user_id");
            if (!uid.isEmpty()) Store.rememberSyncAccount("kugou", uid);
            String nick = decodeNick(cookieValue(ck, "NickName"));
            if (nick.isEmpty()) nick = decodeNick(cookieValue(ck, "nickname"));
            if (!nick.isEmpty()) Store.setSyncNickname("kugou", nick);
            Map<String, String> h = hdr("kugou", "https://www.kugou.com/");
            java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();

            // 登录后的网页账号页可能直接提供歌单链接；移动端账号接口有数据时再作为补充。
            for (String url : new String[]{
                    "https://www.kugou.com/yy/html/user/playlist.html",
                    "https://www.kugou.com/yy/html/user/index.html"}) {
                try {
                    String html = Http.getText(url, h, Http.CLIENT);
                    ids.addAll(scrapeIds(html,
                            "(?:specialid|listid|list_id)[\\\"'=: ]+(\\d{3,})|/plist/(?:list/)?(\\d+)(?:\\.html)?"));
                    if (ids.size() >= 20) break;
                } catch (Exception ignored) {}
            }
            if (!uid.isEmpty()) {
                for (String url : new String[]{
                        "http://mobilecdn.kugou.com/api/v3/user/playlist?plat=0&userid=" + enc(uid)
                                + "&page=1&pagesize=30",
                        "http://mobilecdn.kugou.com/api/v3/user/playlist?plat=0&userid=" + enc(uid)
                                + "&page=1&pagesize=30&token=" + enc(cookieValue(ck, "t"))}) {
                    try {
                        JSONObject o = new JSONObject(Http.getText(url, h, Http.CLIENT));
                        collectIds(o, ids);
                        if (ids.size() >= 20) break;
                    } catch (Exception ignored) {}
                }
            }
            if (ids.isEmpty()) {
                return "酷狗：" + (nick.isEmpty() ? "登录态已保存" : "已登录（" + nick + "）")
                        + "，账号歌单接口未返回数据；Cookie 已保留，可用于搜索、播放和下载";
            }
            int plCount = 0, songCount = 0;
            int n = 0;
            for (String id : ids) {
                if (cancelRequested || n++ >= 20) break;
                try {
                    JSONObject o = new JSONObject(Http.getText(
                            "http://mobilecdn.kugou.com/api/v3/special/song?specialid=" + enc(id)
                                    + "&page=1&pagesize=100&version=9108", h, Http.CLIENT));
                    JSONObject data = o.optJSONObject("data");
                    JSONArray arr = data == null ? null : data.optJSONArray("info");
                    if (arr == null) continue;
                    List<Track> list = new ArrayList<>();
                    for (int i = 0; i < arr.length(); i++) {
                        Track t = kugouTrack(arr.optJSONObject(i));
                        if (t != null) list.add(t);
                    }
                    if (list.isEmpty()) continue;
                    String name = "酷狗歌单 " + id;
                    songCount += Store.mergeSyncedPlaylist("酷狗·" + name, list,
                            "kugou:" + id, "酷狗", list.get(0).cover);
                    plCount++;
                    if (name.contains("喜欢")) Store.mergeFavorites(list);
                } catch (Exception ignored) {}
            }
            return "酷狗：" + (nick.isEmpty() ? "" : "已登录（" + nick + "），")
                    + "歌单 " + plCount + " 个，曲目 " + songCount + " 首"
                    + (plCount == 0 ? "（账号歌单接口未返回可同步数据）" : "");
        } catch (Exception e) {
            return "酷狗：同步失败（" + e.getClass().getSimpleName() + "）";
        }
    }

    private static String kuwoSecret(String cookieValue) {
        try {
            final long mul = 9253L, inc = 23L, mod = 2147483647L, seed = 59910100L;
            long state = (mul * seed + inc) % mod;
            StringBuilder out = new StringBuilder();
            for (byte b : cookieValue.getBytes("UTF-8")) {
                long mask = state * 255L / mod;
                out.append(String.format(java.util.Locale.US, "%02x", (b & 0xff) ^ mask));
                state = (mul * state + inc) % mod;
            }
            int nonce = 10000000 + new java.util.Random().nextInt(90000000);
            out.append(String.format(java.util.Locale.US, "%08x", nonce));
            return out.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static Map<String, String> kuwoSignedHeaders(String ck) {
        Map<String, String> h = hdr("kuwo", "https://www.kuwo.cn/");
        String csrf = cookieValue(ck, "kw_token");
        if (csrf.isEmpty()) csrf = cookieValue(ck, "csrf");
        h.put("csrf", csrf);
        String hm = cookiePrefix(ck, "Hm_Iuvt_");
        if (!hm.isEmpty()) {
            String secret = kuwoSecret(hm);
            if (!secret.isEmpty()) h.put("Secret", secret);
        }
        return h;
    }

    private static String reqId() {
        return String.format(java.util.Locale.US, "%08x-%04x-%04x-%04x-%012x",
                new java.util.Random().nextInt(), new java.util.Random().nextInt(0x10000),
                new java.util.Random().nextInt(0x10000), new java.util.Random().nextInt(0x10000),
                (long) (new java.util.Random().nextDouble() * 0x1000000000000L));
    }

    private static String syncKuwo(Progress progress) {
        String ck = Sources.COOKIES.get("kuwo");
        if (ck == null || ck.trim().isEmpty()) return null;
        try {
            if (progress != null) progress.onProgress("正在校验酷我账号…");
            String uid = cookieValue(ck, "userid");
            if (uid.isEmpty()) uid = cookieValue(ck, "uid");
            String nick = decodeNick(cookieValue(ck, "uname3"));
            if (nick.isEmpty()) nick = decodeNick(cookieValue(ck, "username"));
            if (!nick.isEmpty()) Store.setSyncNickname("kuwo", nick);
            String sid = cookieValue(ck, "sid");
            if (uid.isEmpty()) {
                return "酷我：登录态缺少账号 ID，请重新登录";
            }
            Store.rememberSyncAccount("kuwo", uid);
            if (!sid.isEmpty()) {
                String sidCore = sid.split("_")[0];
                try {
                    Map<String, String> ch = hdr("kuwo", "https://www.kuwo.cn/");
                    String ack = postForm("https://www.kuwo.cn/api/user/checkLogin",
                            "uid=" + enc(uid) + "&sid=" + enc(sidCore), ch);
                    if (ack != null && new JSONObject(ack).optInt("status", 0) != 200) {
                        return "酷我：登录已过期，请重新登录";
                    }
                } catch (Exception ignored) {}
            }
            String kw = cookieValue(ck, "kw_token");
            String hm = cookiePrefix(ck, "Hm_Iuvt_");
            if (kw.isEmpty() || hm.isEmpty()) {
                return "酷我：登录态缺少网页会话字段"
                        + (nick.isEmpty() ? "" : "（" + nick + "）") + "，请重新登录后再同步";
            }
            Map<String, String> h = kuwoSignedHeaders(ck);
            java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
            for (String url : new String[]{
                    "https://www.kuwo.cn/mine",
                    "https://www.kuwo.cn/user/" + enc(uid),
                    "https://www.kuwo.cn/www/user/playlist"}) {
                try {
                    String html = Http.getText(url, h, Http.CLIENT);
                    ids.addAll(scrapeIds(html,
                            "playlist_detail/(\\d{3,})|playlistId[\\\"'=: ]+(\\d{3,})|pid[\\\"'=: ]+(\\d{3,})"));
                    if (ids.size() >= 20) break;
                } catch (Exception ignored) {}
            }
            if (ids.isEmpty()) {
                return "酷我：" + (nick.isEmpty() ? "账号已登录" : "已登录（" + nick + "）")
                        + "，账号页未返回歌单；Cookie 已保留，可用于搜索、播放和下载";
            }
            int plCount = 0, songCount = 0, n = 0;
            for (String id : ids) {
                if (cancelRequested || n++ >= 20) break;
                try {
                    String params = "pid=" + enc(id) + "&pn=1&rn=100&httpsStatus=1&reqId=" + enc(reqId())
                            + "&plat=web_www&from=";
                    JSONObject o = new JSONObject(Http.getText(
                            "https://www.kuwo.cn/api/www/playlist/playListInfo?" + params, h, Http.CLIENT));
                    JSONObject data = o.optJSONObject("data");
                    if (data == null) continue;
                    JSONArray arr = data.optJSONArray("musicList");
                    if (arr == null) continue;
                    String name = data.optString("name", "酷我歌单 " + id);
                    List<Track> list = new ArrayList<>();
                    for (int i = 0; i < arr.length(); i++) {
                        Track t = kuwoTrack(arr.optJSONObject(i));
                        if (t != null) list.add(t);
                    }
                    if (list.isEmpty()) continue;
                    songCount += Store.mergeSyncedPlaylist("酷我·" + name, list,
                            "kuwo:" + id, "酷我", data.optString("img", ""));
                    plCount++;
                    if (name.contains("喜欢")) Store.mergeFavorites(list);
                } catch (Exception ignored) {}
            }
            return "酷我：" + (nick.isEmpty() ? "" : "已登录（" + nick + "），")
                    + "歌单 " + plCount + " 个，曲目 " + songCount + " 首"
                    + (plCount == 0 ? "（账号歌单接口未返回可同步数据）" : "");
        } catch (Exception e) {
            return "酷我：同步失败（" + e.getClass().getSimpleName() + "）";
        }
    }

    /** 同步全部已登录账号，直接返回同步报告（可在后台线程或 Worker 里调用）。 */
    public static String syncAllNow() {
        return syncAllNow(null);
    }

    public static String syncAllNow(Progress progress) {
        cancelRequested = false;
        Store.clearSyncLog();
        final Progress wrapped = text -> {
            String ts = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
                    .format(new java.util.Date());
            Store.appendSyncLog(ts + "  " + text);
            if (progress != null) progress.onProgress(text);
        };
        StringBuilder rep = new StringBuilder();
        if (Store.syncPlatformEnabled("netease")) {
            String ne = syncNetease(wrapped);
            if (ne != null) rep.append(ne).append("\n");
        } else {
            rep.append("网易云：已关闭同步\n");
        }
        if (!cancelRequested) {
            if (Store.syncPlatformEnabled("bilibili")) {
                String bl = syncBilibili(wrapped);
                if (bl != null) rep.append(bl).append("\n");
            } else {
                rep.append("哔哩哔哩：已关闭同步\n");
            }
        }
        if (!cancelRequested) {
            if (Store.syncPlatformEnabled("kugou")) {
                String kg = syncKugou(wrapped);
                if (kg != null) rep.append(kg).append("\n");
            } else {
                rep.append("酷狗：已关闭同步\n");
            }
        }
        if (!cancelRequested) {
            if (Store.syncPlatformEnabled("kuwo")) {
                String kw = syncKuwo(wrapped);
                if (kw != null) rep.append(kw).append("\n");
            } else {
                rep.append("酷我：已关闭同步\n");
            }
        }
        if (cancelRequested) rep.append("同步已取消，已完成的部分保留\n");
        if (rep.length() == 0) rep.append("还没有登录任何账号");
        Store.appendSyncLog("同步结束");
        return rep.toString().trim();
    }

    public static void syncAll(Callback cb) {
        syncAll(cb, null);
    }

    public static void syncAll(Callback cb, Progress progress) {
        new Thread(() -> {
            final String out = syncAllNow(progress);
            new Handler(Looper.getMainLooper()).post(() -> { if (cb != null) cb.done(out); });
        }).start();
    }

    // ------------------------------------------------------------ 网易云
    private static Track ntTrack(JSONObject s) {
        // 兼容新接口(ar/al/dt)与旧接口(artists/album/duration)，时长统一为秒
        return Sources.parseNeteaseTrack(s);
    }

    /** 网易云用户歌单目录：最多 50 页，每页 50 张，按 id 去重。 */
    private static JSONArray fetchNeteasePlaylists(long uid, Map<String, String> h,
                                                   StringBuilder warnings) throws Exception {
        JSONArray out = new JSONArray();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (int page = 0; page < 50; page++) {
            if (cancelRequested) break;
            String u = "https://music.163.com/api/user/playlist?uid=" + uid
                    + "&limit=50&offset=" + (page * 50);
            JSONObject resp = new JSONObject(Http.getText(u, h, Http.CLIENT));
            if (resp.optInt("code", 200) != 200) throw new java.io.IOException("平台拒绝读取歌单目录");
            JSONArray arr = resp.optJSONArray("playlist");
            if (arr == null) throw new java.io.IOException("缺少歌单目录数据");
            int before = out.length();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id");
                if (id.isEmpty() || !seen.add(id)) continue;
                out.put(o);
            }
            boolean more = resp.has("more") ? resp.optBoolean("more", false) : arr.length() >= 50;
            if (!more) break;
            if (before == out.length()) {
                warnings.append("网易云歌单目录返回重复页，已中止；");
                break;
            }
            if (page == 49) warnings.append("网易云歌单目录超过 2500 张，已截断；");
            try { Thread.sleep(150); } catch (InterruptedException ignored) {}
        }
        return out;
    }

    private static String syncNetease(Progress progress) {
        String ck = Sources.COOKIES.get("netease");
        if (ck == null || ck.trim().isEmpty()) return null;
        int plCount = 0, favAdded = 0, histN = 0;
        StringBuilder warnings = new StringBuilder();
        try {
            if (progress != null) progress.onProgress("正在连接网易云账号…");
            Map<String, String> h = hdr("netease", "https://music.163.com/");
            JSONObject acc = new JSONObject(Http.getText(
                    "https://music.163.com/api/nuser/account/get", h));
            JSONObject account = acc.optJSONObject("account");
            JSONObject profile = acc.optJSONObject("profile");
            String neNick = profile != null ? profile.optString("nickname")
                    : (account == null ? "" : account.optString("userName"));
            if (neNick != null && !neNick.trim().isEmpty()) Store.setSyncNickname("netease", neNick);
            long uid = account == null ? 0 : account.optLong("id");
            if (uid <= 0) return "网易云：登录已过期，请重新登录";
            if (Store.rememberSyncAccount("netease", String.valueOf(uid))) {
                warnings.append("检测到网易云账号变化，已隔离旧账号歌单映射；");
            }

            // 歌单：分页读目录；单张歌单超过 1000 首时不记作完整同步
            try {
                JSONArray pls = fetchNeteasePlaylists(uid, h, warnings);
                if (pls != null) {
                    int total = pls.length();
                    for (int i = 0; i < pls.length(); i++) {
                        if (cancelRequested) break;
                        JSONObject pl = pls.optJSONObject(i);
                        if (pl == null) continue;
                        long pid = pl.optLong("id");
                        String name = pl.optString("name");
                        long updateTime = pl.optLong("updateTime", 0);
                        String mark = "netease_pl_" + pid;
                        if (updateTime > 0 && updateTime == Store.syncMark(mark)) {
                            Store.registerSyncedPlaylist("网易云·" + name, "netease:" + pid,
                                    "网易云", pl.optString("coverImgUrl", ""));
                            plCount++;
                            continue;
                        }
                        if (progress != null) progress.onProgress("正在同步网易云歌单 " + (i + 1) + "/" + total + "：" + name);
                        try {
                            List<Track> list = Sources.importNeteasePlaylist(String.valueOf(pid), 1000);
                            Store.mergeSyncedPlaylist("网易云·" + name, list,
                                    "netease:" + pid, "网易云", pl.optString("coverImgUrl", ""));
                            if (list.size() >= 1000) {
                                warnings.append("歌单《").append(name).append("》达到 1000 首上限，未记作完整同步；");
                            } else {
                                Store.setSyncMark(mark, updateTime);
                            }
                            plCount++;
                        } catch (Exception e) {
                            warnings.append("歌单《").append(name).append("》同步失败；");
                        }
                    }
                }
            } catch (Exception e) {
                warnings.append("网易云歌单目录读取失败；");
            }

            // 我喜欢的音乐（红心）
            if (cancelRequested) return "网易云：已取消（已完成的歌单保留）";
            if (progress != null) progress.onProgress("正在同步网易云「我喜欢的音乐」…");
            try {
                String likeRaw = postForm("https://music.163.com/api/song/like/get",
                        "uid=" + uid, h);
                JSONArray ids = new JSONObject(likeRaw).optJSONArray("ids");
                if (ids != null && ids.length() > 0) {
                    List<Track> favs = new ArrayList<>();
                    for (int st = 0; st < ids.length(); st += 100) {
                        int en = Math.min(ids.length(), st + 100);
                        StringBuilder sb = new StringBuilder("[");
                        for (int j = st; j < en; j++) {
                            if (j > st) sb.append(",");
                            sb.append(ids.opt(j));
                        }
                        sb.append("]");
                        JSONObject d = new JSONObject(Http.getText(
                                "https://music.163.com/api/song/detail?ids=" + enc(sb.toString()), h));
                        JSONArray songs = d.optJSONArray("songs");
                        if (songs != null) {
                            for (int j = 0; j < songs.length(); j++) {
                                JSONObject sj = songs.optJSONObject(j);
                                if (sj != null) favs.add(ntTrack(sj));
                            }
                        }
                    }
                    favAdded = Store.mergeFavorites(favs);
                    JSONArray base = new JSONArray();
                    for (Track ft : favs) {
                        JSONObject b = new JSONObject();
                        b.put("key", ft.key());
                        b.put("sid", ft.extra.optString("sid", "netease".equals(ft.source) ? ft.id : ""));
                        base.put(b);
                    }
                    Store.setNeteaseLikeBaseline(base);
                }
            } catch (Exception ignored) {}

            // 听歌记录
            if (cancelRequested) return "网易云：已取消（已完成的歌单和收藏保留）";
            if (progress != null) progress.onProgress("正在同步网易云听歌记录…");
            try {
                JSONObject rec = new JSONObject(Http.getText(
                        "https://music.163.com/api/v1/play/record?uid=" + uid + "&type=0", h));
                JSONArray all = rec.optJSONArray("allData");
                List<Track> hist = new ArrayList<>();
                if (all != null) {
                    for (int j = 0; j < all.length(); j++) {
                        JSONObject it = all.optJSONObject(j);
                        JSONObject sj = it == null ? null : it.optJSONObject("song");
                        if (sj != null) hist.add(ntTrack(sj));
                    }
                }
                Store.mergeHistory(hist);
                histN = hist.size();
            } catch (Exception ignored) {}

            return "网易云：歌单 " + plCount + " 个，新增收藏 " + favAdded + " 首，听歌记录 " + histN + " 条"
                    + (warnings.length() > 0 ? "；注意：" + warnings : "");
        } catch (Exception e) {
            return "网易云：同步失败（" + e.getClass().getSimpleName() + "）";
        }
    }

    // ------------------------------------------------------------ B站
    private static String syncBilibili(Progress progress) {
        String ck = Sources.COOKIES.get("bilibili");
        if (ck == null || ck.trim().isEmpty()) return null;
        if (progress != null) progress.onProgress("正在同步哔哩哔哩…");
        Map<String, String> h = hdr("bilibili", "https://www.bilibili.com/");
        StringBuilder warnings = new StringBuilder();
        try {
            if (cancelRequested) return "B站：已取消";
            JSONObject nav = new JSONObject(Http.getText(
                    "https://api.bilibili.com/x/web-interface/nav", h));
            JSONObject data = nav.optJSONObject("data");
            long mid = data == null ? 0 : data.optLong("mid");
            if (mid <= 0) return "B站：登录已过期，请重新登录";
            if (Store.rememberSyncAccount("bilibili", String.valueOf(mid))) {
                warnings.append("检测到 B 站账号变化，已隔离旧账号歌单映射；");
            }
            if (data != null) Store.setSyncNickname("bilibili", data.optString("uname"));
            int plCount = 0, histN = 0;

            try {
                JSONObject fl = new JSONObject(Http.getText(
                        "https://api.bilibili.com/x/v3/fav/folder/created/list-all?up_mid=" + mid, h));
                JSONObject fd = fl.optJSONObject("data");
                JSONArray folders = fd == null ? null : fd.optJSONArray("list");
                if (folders != null) {
                    for (int i = 0; i < folders.length() && plCount < 2500; i++) {
                        JSONObject f = folders.optJSONObject(i);
                        if (f == null) continue;
                        long fid = f.optLong("id");
                        String title = f.optString("title");
                        List<Track> list = new ArrayList<>();
                        java.util.HashSet<String> seen = new java.util.HashSet<>();
                        for (int page = 1; page <= 50; page++) {
                            if (cancelRequested) break;
                            JSONObject items = new JSONObject(Http.getText(
                                    "https://api.bilibili.com/x/v3/fav/resource/list?media_id=" + fid
                                            + "&pn=" + page + "&ps=20&platform=web", h, Http.CLIENT));
                            JSONObject d = items.optJSONObject("data");
                            JSONArray medias = d == null ? null : d.optJSONArray("medias");
                            if (medias == null) break;
                            for (int k = 0; k < medias.length(); k++) {
                                JSONObject m = medias.optJSONObject(k);
                                if (m == null) continue;
                                String bv = m.optString("bvid");
                                if (bv.isEmpty() || !seen.add(bv)) continue;
                                Track t = new Track();
                                t.id = bv;
                                t.source = "bilibili";
                                t.title = m.optString("title");
                                JSONObject up = m.optJSONObject("upper");
                                t.artist = up == null ? "" : up.optString("name");
                                t.cover = m.optString("cover");
                                t.duration = m.optInt("duration", 0);
                                t.extra.put("bvid", bv);
                                list.add(t);
                            }
                            boolean more = d != null && d.optBoolean("has_more", false);
                            if (!more) break;
                            if (page == 50) warnings.append("收藏夹《").append(title).append("》超过 1000 条，已截断；");
                            try { Thread.sleep(150); } catch (InterruptedException ignored) {}
                        }
                        Store.mergeSyncedPlaylist("B站·" + title, list,
                                "bilibili:" + fid, "哔哩哔哩", f.optString("cover", ""));
                        plCount++;
                    }
                    if (folders.length() > 2500) warnings.append("收藏夹超过 2500 个，已截断；");
                }
            } catch (Exception e) {
                warnings.append("B站收藏夹读取失败；");
            }

            try {
                JSONObject hist = new JSONObject(Http.getText(
                        "https://api.bilibili.com/x/web-interface/history/cursor?ps=20&type=archive", h));
                JSONObject d = hist.optJSONObject("data");
                JSONArray arr = d == null ? null : d.optJSONArray("list");
                List<Track> list = new ArrayList<>();
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject it = arr.optJSONObject(i);
                        if (it == null) continue;
                        JSONObject hh = it.optJSONObject("history");
                        String bv = hh == null ? "" : hh.optString("bvid");
                        if (bv.isEmpty()) continue;
                        Track t = new Track();
                        t.id = bv;
                        t.source = "bilibili";
                        t.title = it.optString("title");
                        t.artist = it.optString("author_name");
                        t.cover = it.optString("cover");
                        t.duration = it.optInt("duration", 0);
                        t.extra.put("bvid", bv);
                        list.add(t);
                    }
                }
                Store.mergeHistory(list);
                histN = list.size();
            } catch (Exception ignored) {}

            return "B站：收藏夹 " + plCount + " 个，观看记录 " + histN + " 条"
                    + (warnings.length() > 0 ? "；注意：" + warnings : "");
        } catch (Exception e) {
            return "B站：同步失败（" + e.getClass().getSimpleName() + "）";
        }
    }
}
