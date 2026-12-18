package com.yousheng.app;

import org.json.JSONObject;

/** 统一歌曲结构 */
public class Track {
    public String id = "";
    public String source = "";
    public String title = "";
    public String artist = "";
    public String album = "";
    public int duration = 0;
    public String cover = "";
    public JSONObject extra = new JSONObject();

    public String key() { return source + ":" + id; }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("source", source);
            o.put("key", key());
            o.put("title", title);
            o.put("artist", artist);
            o.put("album", album);
            o.put("duration", duration);
            o.put("cover", cover);
            o.put("extra", extra);
        } catch (Exception ignored) {}
        return o;
    }

    public static Track fromJson(JSONObject o) {
        Track t = new Track();
        if (o == null) return t;
        t.id = o.optString("id");
        t.source = o.optString("source");
        t.title = o.optString("title");
        t.artist = o.optString("artist");
        t.album = o.optString("album");
        t.duration = o.optInt("duration");
        t.cover = o.optString("cover");
        JSONObject ex = o.optJSONObject("extra");
        if (ex != null) t.extra = ex;
        return t;
    }

    public String display() {
        return artist.isEmpty() ? title : title + " - " + artist;
    }
}
