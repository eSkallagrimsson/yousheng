package com.yousheng.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 第三方解析中转（配置驱动，可随时更换）。
 *
 * 配置来自 assets/relay_sources.json，可在应用私有目录放同名文件覆盖：
 *   /data/data/com.yousheng.app/files/relay_sources.json
 * 改这个文件就能增删/替换中转，不用改代码。
 */
public class Relays {

    private static JSONObject config;
    private static boolean loaded = false;

    public static synchronized void init(Context ctx) {
        if (loaded) return;
        config = null;
        try {
            File override = new File(ctx.getFilesDir(), "relay_sources.json");
            String text = null;
            if (override.isFile()) {
                try (FileInputStream in = new FileInputStream(override)) {
                    text = readAll(in);
                }
            }
            if (text == null) {
                try (InputStream in = ctx.getAssets().open("relay_sources.json")) {
                    text = readAll(in);
                }
            }
            if (text != null) config = new JSONObject(text);
        } catch (Exception ignored) {
        }
        loaded = true;
    }

    /** 测试用：注入配置 */
    public static synchronized void setConfig(JSONObject obj) {
        config = obj;
        loaded = true;
    }

    private static String readAll(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
        }
        return sb.toString();
    }

    private static String ident(Track t) {
        JSONObject ex = t.extra;
        for (String k : new String[]{"rid", "mid", "sid", "hash", "id"}) {
            String v = ex == null ? "" : ex.optString(k, "");
            if (!v.isEmpty()) return v;
        }
        return t.id == null ? "" : t.id;
    }

    private static Object dig(Object root, String path) {
        if (root == null || path == null || path.isEmpty()) return null;
        Object cur = root;
        for (String part : path.split("\\.")) {
            if (cur instanceof JSONObject) {
                cur = ((JSONObject) cur).opt(part);
            } else if (cur instanceof JSONArray) {
                try {
                    cur = ((JSONArray) cur).opt(Integer.parseInt(part));
                } catch (Exception e) {
                    return null;
                }
            } else {
                return null;
            }
            if (cur == null || cur == JSONObject.NULL) return null;
        }
        return cur;
    }

    static String extOf(String url) {
        if (url == null) return "mp3";
        String low = url.split("[?#]", 2)[0].toLowerCase(java.util.Locale.ROOT);
        if (low.endsWith(".flac")) return "flac";
        if (low.endsWith(".m4a")) return "m4a";
        if (low.endsWith(".ogg")) return "ogg";
        if (low.endsWith(".wav")) return "wav";
        return "mp3";
    }

    static String mimeOf(String ext) {
        if (ext == null) return "audio/mpeg";
        switch (ext.toLowerCase(java.util.Locale.ROOT)) {
            case "flac": return "audio/flac";
            case "m4a": return "audio/mp4";
            case "ogg": return "audio/ogg";
            case "wav": return "audio/wav";
            default: return "audio/mpeg";
        }
    }

    /** 按平台配置依次尝试中转，成功返回 Stream，否则 null */
    public static Sources.Stream resolve(Track track) {
        if (!loaded || config == null || track == null) return null;
        JSONArray arr = config.optJSONArray(track.source);
        if (arr == null) return null;
        String id = ident(track);
        if (id.isEmpty()) return null;

        long deadline = System.nanoTime() + 12_000_000_000L;   // 总预算 12 秒

        for (int i = 0; i < arr.length(); i++) {
            JSONObject p = arr.optJSONObject(i);
            if (p == null) continue;
            JSONArray levels = p.optJSONArray("levels");
            int n = levels == null ? 1 : levels.length();
            for (int j = 0; j < n; j++) {
                if (System.nanoTime() > deadline) return null;
                String level = levels == null ? "" : String.valueOf(levels.opt(j));
                String url = p.optString("url", "")
                        .replace("{id}", id).replace("{level}", level);
                if (url.isEmpty()) continue;

                Map<String, String> headers = new HashMap<>();
                JSONObject hd = p.optJSONObject("headers");
                if (hd != null) {
                    java.util.Iterator<String> it = hd.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        headers.put(k, hd.optString(k));
                    }
                }
                try {
                    String text;
                    if ("POST".equalsIgnoreCase(p.optString("method", "GET"))) {
                        JSONObject payload = new JSONObject();
                        JSONObject tpl = p.optJSONObject("json");
                        if (tpl != null) {
                            java.util.Iterator<String> it = tpl.keys();
                            while (it.hasNext()) {
                                String k = it.next();
                                payload.put(k, tpl.optString(k)
                                        .replace("{id}", id).replace("{level}", level));
                            }
                        }
                        headers.put("Content-Type", "application/json");
                        text = Http.postJson(url, payload, headers, Http.SHORT);
                    } else {
                        text = Http.getText(url, headers, Http.SHORT);
                    }
                    JSONObject obj = new JSONObject(text);
                    Object link = dig(obj, p.optString("path", "data.url"));
                    if (link instanceof String && ((String) link).startsWith("http")) {
                        String u = (String) link;
                        String ext = extOf(u);
                        Sources.Stream s = new Sources.Stream();
                        s.url = u;
                        s.mime = mimeOf(ext);
                        s.quality = ("flac".equals(ext) || "wav".equals(ext)) ? "无损 " + ext.toUpperCase(java.util.Locale.ROOT) : "标准";
                        s.bitrate = 0;
                        s.headers.put("User-Agent", "Mozilla/5.0");
                        String ref = headers.get("Referer");
                        if (ref != null && !ref.isEmpty()) s.headers.put("Referer", ref);
                        return s;
                    }
                } catch (Exception ignored) {
                    // 换下一条
                }
            }
        }
        return null;
    }
}
