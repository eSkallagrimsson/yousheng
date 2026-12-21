package com.yousheng.app;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 本地曲库：字段级 SQLite 表（收藏 / 历史 / 下载 / 歌单 / 歌单曲目 / 搜索历史）。 */
public class Store {
    private static SharedPreferences sp;
    private static LibraryDb db;
    private static Context appContext;

    public static synchronized void init(Context c) {
        if (sp == null) {
            Context app = c.getApplicationContext();
            appContext = app;
            sp = app.getSharedPreferences("yousheng", Context.MODE_PRIVATE);
            db = new LibraryDb(app);
            migrateOldPreferences();
            migrateCredentialStorage();
            normalizeLegacy();
        }
    }

    /** 后台 Worker 的初始化入口：同时应用音质偏好并把登录 Cookie 灌进内存。 */
    public static synchronized void prepare(Context c) {
        init(c);
        Sources.setQualityPref(sp.getInt("quality_pref", 1));
        Sources.COOKIES.clear();
        JSONObject ck = cookies();
        java.util.Iterator<String> it = ck.keys();
        while (it.hasNext()) {
            String k = it.next();
            String v = ck.optString(k);
            if (v != null && !v.isEmpty()) Sources.COOKIES.put(k, v);
        }
    }

    // ------------------------------------------------------------ 迁移
    private static void migrateCredentialStorage() {
        try {
            String raw = sp.getString("cookies", null);
            if (raw == null || raw.isEmpty() || SecureStore.isEncrypted(raw)) return;
            new JSONObject(raw);
            String enc = SecureStore.encrypt(appContext, raw);
            if (enc != null) sp.edit().putString("cookies", enc).apply();
        } catch (Exception ignored) {}
    }

    private static void migrateOldPreferences() {
        try {
            if (sp.getBoolean("library_db_migrated_v1", false)) return;
            for (String key : new String[]{"favorites", "history", "downloads", "playlists", "search_history"}) {
                String old = sp.getString(key, null);
                if (old == null || old.isEmpty()) continue;
                if (db.get(key, null) == null) db.put(key, old);
            }
            sp.edit().putBoolean("library_db_migrated_v1", true).apply();
        } catch (Exception ignored) {}
    }

    private static boolean emptyTable(SQLiteDatabase d, String table) {
        try (Cursor c = d.rawQuery("SELECT COUNT(*) FROM " + table, null)) {
            return c.moveToFirst() && c.getLong(0) == 0;
        }
    }

    private static JSONArray kvArray(SQLiteDatabase d, String name) {
        JSONArray a = new JSONArray();
        try (Cursor c = d.rawQuery("SELECT value FROM kv WHERE name=?", new String[]{name})) {
            if (c.moveToFirst()) a = new JSONArray(c.getString(0));
        } catch (Exception ignored) {}
        return a;
    }

    private static String keyOf(JSONObject o) {
        String k = o.optString("key", "");
        if (!k.isEmpty()) return k;
        try { return Track.fromJson(o).key(); } catch (Exception e) { return ""; }
    }

    private static void insertRaw(SQLiteDatabase d, String table, String key, JSONObject o) {
        ContentValues cv = new ContentValues();
        cv.put("key", key);
        cv.put("json", o.toString());
        if ("downloads".equals(table)) cv.put("saved_path", o.optString("savedPath", ""));
        d.insertWithOnConflict(table, null, cv, SQLiteDatabase.CONFLICT_IGNORE);
    }

    private static void normalizeLegacy() {
        if (sp.getBoolean("library_db_normalized_v1", false)) return;
        SQLiteDatabase d = db.getWritableDatabase();
        d.beginTransaction();
        try {
            if (emptyTable(d, "favorites")) {
                JSONArray a = kvArray(d, "favorites");
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o != null) insertRaw(d, "favorites", keyOf(o), o);
                }
            }
            if (emptyTable(d, "history")) {
                JSONArray a = kvArray(d, "history");
                for (int i = a.length() - 1; i >= 0; i--) {
                    JSONObject o = a.optJSONObject(i);
                    if (o != null) insertRaw(d, "history", keyOf(o), o);
                }
            }
            if (emptyTable(d, "downloads")) {
                JSONArray a = kvArray(d, "downloads");
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o != null) insertRaw(d, "downloads", keyOf(o), o);
                }
            }
            if (emptyTable(d, "search_history")) {
                JSONArray a = kvArray(d, "search_history");
                for (int i = a.length() - 1; i >= 0; i--) {
                    ContentValues cv = new ContentValues();
                    cv.put("term", a.optString(i));
                    d.insertWithOnConflict("search_history", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
                }
            }
            if (emptyTable(d, "playlists")) {
                JSONArray a = kvArray(d, "playlists");
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o == null) continue;
                    long pid = o.optLong("id", i + 1);
                    ContentValues pv = new ContentValues();
                    pv.put("id", pid);
                    pv.put("name", o.optString("name"));
                    d.insertWithOnConflict("playlists", null, pv, SQLiteDatabase.CONFLICT_IGNORE);
                    JSONArray tr = o.optJSONArray("tracks");
                    if (tr == null) continue;
                    for (int j = 0; j < tr.length(); j++) {
                        JSONObject t = tr.optJSONObject(j);
                        if (t == null) continue;
                        ContentValues tv = new ContentValues();
                        tv.put("playlist_id", pid);
                        tv.put("key", keyOf(t));
                        tv.put("json", t.toString());
                        tv.put("position", j);
                        d.insertWithOnConflict("playlist_tracks", null, tv, SQLiteDatabase.CONFLICT_IGNORE);
                    }
                }
            }
            d.setTransactionSuccessful();
            sp.edit().putBoolean("library_db_normalized_v1", true).apply();
        } catch (Exception ignored) {
        } finally {
            d.endTransaction();
        }
    }

    private static JSONArray jsonColumn(SQLiteDatabase d, String sql, String[] args) {
        JSONArray out = new JSONArray();
        try (Cursor c = d.rawQuery(sql, args)) {
            while (c.moveToNext()) {
                try { out.put(new JSONObject(c.getString(0))); } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return out;
    }

    // ------------------------------------------------------------ 收藏
    public static synchronized JSONArray favorites() {
        return jsonColumn(db.getReadableDatabase(),
                "SELECT json FROM favorites ORDER BY id ASC", null);
    }

    public static synchronized boolean isFavorite(String trackKey) {
        try (Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT 1 FROM favorites WHERE key=? LIMIT 1", new String[]{trackKey})) {
            return c.moveToFirst();
        }
    }

    public static synchronized boolean toggleFavorite(Track t) {
        SQLiteDatabase d = db.getWritableDatabase();
        boolean exists = isFavorite(t.key());
        if (exists) {
            d.delete("favorites", "key=?", new String[]{t.key()});
            setFavoriteSyncSuppressed(t.key(), true);
            return false;
        }
        insertRaw(d, "favorites", t.key(), t.toJson());
        setFavoriteSyncSuppressed(t.key(), false);
        return true;
    }

    /** 用户本地取消的收藏，在后续账号同步时不再自动补回来。 */
    public static synchronized void setFavoriteSyncSuppressed(String key, boolean suppressed) {
        if (key == null || key.isEmpty()) return;
        java.util.Set<String> set = new java.util.HashSet<>(
                sp.getStringSet("sync_suppressed_favorites", new java.util.HashSet<>()));
        if (suppressed) set.add(key); else set.remove(key);
        sp.edit().putStringSet("sync_suppressed_favorites", set).apply();
    }

    public static synchronized boolean isFavoriteSyncSuppressed(String key) {
        if (key == null) return false;
        return sp.getStringSet("sync_suppressed_favorites", new java.util.HashSet<>()).contains(key);
    }

    // ------------------------------------------------------------ 历史
    public static synchronized void touchHistory(Track t) {
        SQLiteDatabase d = db.getWritableDatabase();
        d.beginTransaction();
        try {
            d.delete("history", "key=?", new String[]{t.key()});
            insertRaw(d, "history", t.key(), t.toJson());
            d.execSQL("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY id DESC LIMIT 100)");
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
    }

    public static synchronized JSONArray history() {
        return jsonColumn(db.getReadableDatabase(),
                "SELECT json FROM history ORDER BY id DESC", null);
    }

    // ------------------------------------------------------------ 下载记录
    public static synchronized JSONArray downloads() {
        return jsonColumn(db.getReadableDatabase(),
                "SELECT json FROM downloads ORDER BY id ASC", null);
    }

    public static synchronized void addDownload(Track t, String path) {
        JSONObject o = t.toJson();
        try { o.put("savedPath", path); } catch (Exception ignored) {}
        SQLiteDatabase d = db.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("key", t.key());
        cv.put("json", o.toString());
        cv.put("saved_path", path);
        d.insert("downloads", null, cv);
    }

    public static synchronized void deleteDownload(String path) {
        if (path == null) return;
        db.getWritableDatabase().delete("downloads", "saved_path=?", new String[]{path});
    }

    // ------------------------------------------------------------ 歌单
    public static synchronized JSONArray playlists() {
        JSONArray out = new JSONArray();
        SQLiteDatabase d = db.getReadableDatabase();
        try (Cursor c = d.rawQuery("SELECT id, name FROM playlists ORDER BY id ASC", null)) {
            while (c.moveToNext()) {
                try {
                    JSONObject o = new JSONObject();
                    o.put("id", c.getLong(0));
                    o.put("name", c.getString(1));
                    o.put("tracks", playlistItems((int) c.getLong(0)));
                    out.put(o);
                } catch (Exception ignored) {}
            }
        }
        return out;
    }

    /** 只取歌单 id / 名称 / 曲目数，避免列表页为了显示计数而加载每首歌的完整 JSON。 */
    public static synchronized JSONArray playlistSummaries() {
        JSONArray out = new JSONArray();
        try (Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT p.id, p.name, COUNT(t.key) FROM playlists p LEFT JOIN playlist_tracks t "
                        + "ON t.playlist_id=p.id GROUP BY p.id, p.name ORDER BY p.id ASC", null)) {
            while (c.moveToNext()) {
                try {
                    JSONObject o = new JSONObject();
                    o.put("id", c.getLong(0));
                    o.put("name", c.getString(1));
                    o.put("count", c.getInt(2));
                    out.put(o);
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static synchronized boolean syncPlatformEnabled(String platform) {
        return !sp.contains("sync_enabled_" + platform) || sp.getBoolean("sync_enabled_" + platform, true);
    }

    public static synchronized void setSyncPlatformEnabled(String platform, boolean enabled) {
        sp.edit().putBoolean("sync_enabled_" + platform, enabled).apply();
    }

    public static synchronized String syncNickname(String platform) {
        return sp.getString("sync_nickname_" + platform, "");
    }

    public static synchronized void setSyncNickname(String platform, String nickname) {
        if (sp == null || platform == null) return;
        if (nickname == null || nickname.trim().isEmpty()) {
            sp.edit().remove("sync_nickname_" + platform).apply();
            return;
        }
        sp.edit().putString("sync_nickname_" + platform, nickname.trim()).apply();
    }

    /** 清除某个平台账号相关的本地同步状态；本地歌单与收藏数据保留。 */
    public static synchronized void clearSyncPlatformState(String platform) {
        if (sp == null || platform == null) return;
        SharedPreferences.Editor ed = sp.edit();
        ed.remove("sync_nickname_" + platform);
        ed.remove("sync_mark_" + platform);
        String prefix = "sync_mark_" + platform + "_";
        for (String key : sp.getAll().keySet()) {
            if (key.startsWith(prefix)) ed.remove(key);
        }
        ed.apply();
    }

    public static synchronized void clearLastSyncMeta() {
        if (sp == null) return;
        sp.edit().remove("last_sync_report").remove("last_sync_ms").remove("sync_log").apply();
    }

    /**
     * 记录平台账号标识。检测到账号切换时，解除该平台旧账号的歌单远端映射，
     * 保留本地歌单内容；同一账号重新登录不会解除映射。
     */
    public static synchronized boolean rememberSyncAccount(String platform, String accountId) {
        if (sp == null || platform == null || accountId == null || accountId.trim().isEmpty()) return false;
        String id = accountId.trim();
        String old = sp.getString("sync_account_" + platform, "");
        boolean changed = !old.isEmpty() && !old.equals(id);
        SharedPreferences.Editor ed = sp.edit();
        if (changed) {
            java.util.Map<String, ?> all = sp.getAll();
            for (String key : all.keySet()) {
                if (key.startsWith("pl_remote_id_" + platform + ":")) {
                    Object value = all.get(key);
                    ed.remove(key);
                    if (value instanceof Number) ed.remove("pl_origin_" + ((Number) value).longValue());
                }
            }
        }
        ed.putString("sync_account_" + platform, id).apply();
        return changed;
    }

    /** 退出全部账号时清理账号级同步状态，不删除本地收藏、历史、歌单与下载。 */
    public static synchronized void clearAllSyncState() {
        if (sp == null) return;
        SharedPreferences.Editor ed = sp.edit();
        for (String key : sp.getAll().keySet()) {
            if (key.startsWith("sync_nickname_") || key.startsWith("sync_mark_")) {
                ed.remove(key);
            }
        }
        ed.remove("last_sync_report");
        ed.remove("last_sync_ms");
        ed.remove("sync_log");
        ed.apply();
    }

    public static synchronized void clearSyncLog() {
        if (sp == null) return;
        sp.edit().putString("sync_log", "").apply();
    }

    public static synchronized void appendSyncLog(String line) {
        if (sp == null || line == null) return;
        String old = sp.getString("sync_log", "");
        String out = (old == null || old.isEmpty() ? line : old + "\n" + line);
        if (out.length() > 6000) out = out.substring(out.length() - 6000);
        sp.edit().putString("sync_log", out).apply();
    }

    public static synchronized void setNeteaseLikeBaseline(org.json.JSONArray items) {
        if (sp == null) return;
        sp.edit().putString("netease_like_baseline", items == null ? "[]" : items.toString()).apply();
    }

    public static synchronized org.json.JSONArray neteaseLikeBaseline() {
        org.json.JSONArray out = new org.json.JSONArray();
        if (sp == null) return out;
        try {
            String raw = sp.getString("netease_like_baseline", "[]");
            return new org.json.JSONArray(raw);
        } catch (Exception e) { return out; }
    }

    public static synchronized String syncLog() {
        return sp == null ? "" : sp.getString("sync_log", "");
    }

    public static synchronized String lastSyncReport() {
        return sp.getString("last_sync_report", "");
    }

    public static synchronized void setLastSyncReport(String report) {
        sp.edit().putString("last_sync_report", report == null ? "" : report).apply();
    }

    public static synchronized long syncMark(String key) {
        return sp.getLong("sync_mark_" + key, -1);
    }

    public static synchronized void setSyncMark(String key, long value) {
        sp.edit().putLong("sync_mark_" + key, value).apply();
    }

    private static long maxPlaylistId(SQLiteDatabase d) {
        try (Cursor c = d.rawQuery("SELECT COALESCE(MAX(id),0)+1 FROM playlists", null)) {
            return c.moveToFirst() ? c.getLong(0) : 1;
        }
    }

    public static synchronized int createPlaylist(String name) {
        SQLiteDatabase d = db.getWritableDatabase();
        long id = maxPlaylistId(d);
        ContentValues cv = new ContentValues();
        cv.put("id", id);
        cv.put("name", name);
        d.insert("playlists", null, cv);
        return (int) id;
    }

    public static synchronized JSONArray playlistItems(int id) {
        return jsonColumn(db.getReadableDatabase(),
                "SELECT json FROM playlist_tracks WHERE playlist_id=? ORDER BY position ASC",
                new String[]{String.valueOf(id)});
    }

    public static synchronized boolean addToPlaylist(int id, Track t) {
        SQLiteDatabase d = db.getWritableDatabase();
        try (Cursor c = d.rawQuery("SELECT 1 FROM playlists WHERE id=?", new String[]{String.valueOf(id)})) {
            if (!c.moveToFirst()) return false;
        }
        try (Cursor c = d.rawQuery("SELECT 1 FROM playlist_tracks WHERE playlist_id=? AND key=?",
                new String[]{String.valueOf(id), t.key()})) {
            if (c.moveToFirst()) return false;
        }
        long pos;
        try (Cursor c = d.rawQuery("SELECT COALESCE(MAX(position),-1)+1 FROM playlist_tracks WHERE playlist_id=?",
                new String[]{String.valueOf(id)})) {
            pos = c.moveToFirst() ? c.getLong(0) : 0;
        }
        ContentValues cv = new ContentValues();
        cv.put("playlist_id", id);
        cv.put("key", t.key());
        cv.put("json", t.toJson().toString());
        cv.put("position", pos);
        d.insert("playlist_tracks", null, cv);
        return true;
    }

    public static synchronized void removeFromPlaylist(int id, String key) {
        db.getWritableDatabase().delete("playlist_tracks", "playlist_id=? AND key=?",
                new String[]{String.valueOf(id), key});
    }

    public static synchronized void deletePlaylist(int id) {
        SQLiteDatabase d = db.getWritableDatabase();
        d.delete("playlist_tracks", "playlist_id=?", new String[]{String.valueOf(id)});
        d.delete("playlists", "id=?", new String[]{String.valueOf(id)});
    }

    public static synchronized void renamePlaylist(int id, String name) {
        if (name == null || name.trim().isEmpty()) return;
        ContentValues cv = new ContentValues();
        cv.put("name", name.trim());
        db.getWritableDatabase().update("playlists", cv, "id=?", new String[]{String.valueOf(id)});
    }

    // ------------------------------------------------------------ 设置
    public static synchronized JSONObject cookies() {
        try {
            if (sp == null || appContext == null) return new JSONObject();
            String plain = SecureStore.decrypt(appContext, sp.getString("cookies", "{}"));
            return new JSONObject(plain == null ? "{}" : plain);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public static synchronized void setCookies(JSONObject o) {
        if (sp == null || o == null) return;
        String enc = appContext == null ? null : SecureStore.encrypt(appContext, o.toString());
        if (enc != null) {
            sp.edit().putString("cookies", enc).apply();
        } else if (appContext != null) {
            Diagnostics.log(appContext, "security", "凭证加密失败，本次未写入本机");
        }
        Sources.COOKIES.clear();
        java.util.Iterator<String> it = o.keys();
        while (it.hasNext()) {
            String k = it.next();
            String v = o.optString(k);
            if (v != null && !v.isEmpty()) Sources.COOKIES.put(k, v);
        }
    }

    public static synchronized List<String> enabledSources() {
        String s = sp.getString("enabled", "");
        List<String> out = new ArrayList<>();
        if (s.isEmpty()) {
            for (Sources.SourceInfo i : Sources.SOURCES) out.add(i.key);
        } else {
            for (String x : s.split(",")) if (!x.isEmpty()) out.add(x);
        }
        return out;
    }

    public static synchronized void setEnabledSources(List<String> keys) {
        StringBuilder sb = new StringBuilder();
        for (String k : keys) sb.append(k).append(",");
        sp.edit().putString("enabled", sb.toString()).apply();
    }

    // ------------------------------------------------------------ 账号同步合并
    public static synchronized int mergeFavorites(List<Track> tracks) {
        int added = 0;
        if (tracks != null) {
            SQLiteDatabase d = db.getWritableDatabase();
            for (Track t : tracks) {
                if (t == null) continue;
                if (isFavoriteSyncSuppressed(t.key())) continue;
                ContentValues cv = new ContentValues();
                cv.put("key", t.key());
                cv.put("json", t.toJson().toString());
                long id = d.insertWithOnConflict("favorites", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
                if (id != -1) added++;
            }
        }
        return added;
    }

    public static synchronized void mergeHistory(List<Track> newestFirst) {
        JSONArray a = new JSONArray();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        if (newestFirst != null) {
            for (Track t : newestFirst) {
                if (t == null || !seen.add(t.key())) continue;
                a.put(t.toJson());
            }
        }
        JSONArray old = history();
        for (int i = 0; i < old.length(); i++) {
            JSONObject o = old.optJSONObject(i);
            if (o == null) continue;
            String k = o.optString("key");
            if (seen.contains(k)) continue;
            seen.add(k);
            a.put(o);
            if (a.length() >= 200) break;
        }
        SQLiteDatabase d = db.getWritableDatabase();
        d.beginTransaction();
        try {
            d.delete("history", null, null);
            for (int i = a.length() - 1; i >= 0; i--) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) insertRaw(d, "history", keyOf(o), o);
            }
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
    }

    public static synchronized int upsertPlaylist(String name, List<Track> tracks) {
        SQLiteDatabase d = db.getWritableDatabase();
        d.beginTransaction();
        try {
            long pid = -1;
            try (Cursor c = d.rawQuery("SELECT id FROM playlists WHERE name=? ORDER BY id DESC LIMIT 1",
                    new String[]{name})) {
                if (c.moveToFirst()) pid = c.getLong(0);
            }
            if (pid < 0) {
                pid = maxPlaylistId(d);
                ContentValues pv = new ContentValues();
                pv.put("id", pid);
                pv.put("name", name);
                d.insert("playlists", null, pv);
            } else {
                d.delete("playlist_tracks", "playlist_id=?", new String[]{String.valueOf(pid)});
            }
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            int pos = 0, added = 0;
            if (tracks != null) {
                for (Track t : tracks) {
                    if (t == null || !seen.add(t.key())) continue;
                    ContentValues tv = new ContentValues();
                    tv.put("playlist_id", pid);
                    tv.put("key", t.key());
                    tv.put("json", t.toJson().toString());
                    tv.put("position", pos++);
                    d.insertWithOnConflict("playlist_tracks", null, tv, SQLiteDatabase.CONFLICT_IGNORE);
                    added++;
                }
            }
            d.setTransactionSuccessful();
            return added;
        } finally {
            d.endTransaction();
        }
    }

    /**
     * 账号同步合并策略：远端曲目排前面，本地独有的曲目（手动加入的）保留在后面。
     * 避免再次同步时把用户对同步歌单的本地编辑覆盖掉。
     */
    public static synchronized int mergeSyncedPlaylist(String name, List<Track> remote) {
        return mergeSyncedPlaylist(name, remote, "", "", "");
    }

    public static synchronized int mergeSyncedPlaylist(String name, List<Track> remote,
                                                       String remoteKey, String origin, String cover) {
        SQLiteDatabase d = db.getWritableDatabase();
        d.beginTransaction();
        try {
            long pid = -1;
            if (remoteKey != null && !remoteKey.isEmpty()) {
                long mapped = sp.getLong("pl_remote_id_" + remoteKey, -1L);
                if (mapped > 0 && playlistExists(mapped)) pid = mapped;
            }
            if (pid < 0) {
                try (Cursor c = d.rawQuery("SELECT id FROM playlists WHERE name=? ORDER BY id DESC LIMIT 1",
                        new String[]{name})) {
                    if (c.moveToFirst()) pid = c.getLong(0);
                }
            }
            JSONArray locals = new JSONArray();
            if (pid >= 0) {
                try (Cursor c = d.rawQuery("SELECT json FROM playlist_tracks WHERE playlist_id=? ORDER BY position ASC",
                        new String[]{String.valueOf(pid)})) {
                    while (c.moveToNext()) {
                        try { locals.put(new JSONObject(c.getString(0))); } catch (Exception ignored) {}
                    }
                }
                d.delete("playlist_tracks", "playlist_id=?", new String[]{String.valueOf(pid)});
            } else {
                pid = maxPlaylistId(d);
                ContentValues pv = new ContentValues();
                pv.put("id", pid);
                pv.put("name", name);
                d.insert("playlists", null, pv);
            }
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            int pos = 0, total = 0;
            if (remote != null) {
                for (Track t : remote) {
                    if (t == null || !seen.add(t.key())) continue;
                    ContentValues tv = new ContentValues();
                    tv.put("playlist_id", pid);
                    tv.put("key", t.key());
                    tv.put("json", t.toJson().toString());
                    tv.put("position", pos++);
                    d.insertWithOnConflict("playlist_tracks", null, tv, SQLiteDatabase.CONFLICT_IGNORE);
                    total++;
                }
            }
            for (int i = 0; i < locals.length(); i++) {
                JSONObject o = locals.optJSONObject(i);
                if (o == null) continue;
                String k = keyOf(o);
                if (k.isEmpty() || !seen.add(k)) continue;
                ContentValues tv = new ContentValues();
                tv.put("playlist_id", pid);
                tv.put("key", k);
                tv.put("json", o.toString());
                tv.put("position", pos++);
                d.insertWithOnConflict("playlist_tracks", null, tv, SQLiteDatabase.CONFLICT_IGNORE);
                total++;
            }
            if (remoteKey != null && !remoteKey.isEmpty()) {
                sp.edit().putLong("pl_remote_id_" + remoteKey, pid)
                        .putString("pl_origin_" + pid, origin == null ? "" : origin)
                        .putString("pl_cover_" + pid, cover == null ? "" : cover)
                        .apply();
            }
            d.setTransactionSuccessful();
            return total;
        } finally {
            d.endTransaction();
        }
    }

    /** 只为已存在的同步歌单补齐来源/封面映射（用于旧数据回填，不改歌单内容）。 */
    public static synchronized void registerSyncedPlaylist(String name, String remoteKey,
                                                           String origin, String cover) {
        long pid = -1;
        if (remoteKey != null && !remoteKey.isEmpty()) {
            long mapped = sp.getLong("pl_remote_id_" + remoteKey, -1L);
            if (mapped > 0 && playlistExists(mapped)) pid = mapped;
        }
        if (pid < 0) {
            try (Cursor c = db.getReadableDatabase().rawQuery(
                    "SELECT id FROM playlists WHERE name=? ORDER BY id DESC LIMIT 1", new String[]{name})) {
                if (c.moveToFirst()) pid = c.getLong(0);
            }
        }
        if (pid <= 0) return;
        sp.edit().putLong("pl_remote_id_" + remoteKey, pid)
                .putString("pl_origin_" + pid, origin == null ? "" : origin)
                .putString("pl_cover_" + pid, cover == null ? "" : cover)
                .apply();
    }

    private static boolean playlistExists(long id) {
        try (Cursor c = spRootQuery("SELECT 1 FROM playlists WHERE id=?", new String[]{String.valueOf(id)})) {
            return c.moveToFirst();
        }
    }

    private static Cursor spRootQuery(String sql, String[] args) {
        return db.getReadableDatabase().rawQuery(sql, args);
    }

    public static synchronized String playlistOrigin(long id) {
        return sp.getString("pl_origin_" + id, "");
    }

    public static synchronized String playlistCover(long id) {
        return sp.getString("pl_cover_" + id, "");
    }

    /** 根据本地歌单 id 反查同步来源，例如 netease:123456。 */
    public static synchronized String remoteKeyForPlaylist(long localId) {
        for (java.util.Map.Entry<String, ?> e : sp.getAll().entrySet()) {
            if (!e.getKey().startsWith("pl_remote_id_") || !(e.getValue() instanceof Number)) continue;
            if (((Number) e.getValue()).longValue() == localId) {
                return e.getKey().substring("pl_remote_id_".length());
            }
        }
        return "";
    }

    public static synchronized void reorderPlaylist(int id, List<Track> tracks) {
        if (tracks == null) return;
        SQLiteDatabase d = db.getWritableDatabase();
        d.beginTransaction();
        try {
            for (int i = 0; i < tracks.size(); i++) {
                Track t = tracks.get(i);
                if (t == null) continue;
                ContentValues cv = new ContentValues();
                cv.put("position", i);
                d.update("playlist_tracks", cv, "playlist_id=? AND key=?",
                        new String[]{String.valueOf(id), t.key()});
            }
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
    }

    // ------------------------------------------------------------ 搜索历史
    public static synchronized JSONArray searchHistory() {
        JSONArray out = new JSONArray();
        try (Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT term FROM search_history ORDER BY id DESC LIMIT 20", null)) {
            while (c.moveToNext()) out.put(c.getString(0));
        }
        return out;
    }

    public static synchronized void addSearchHistory(String kw) {
        if (kw == null) return;
        kw = kw.trim();
        if (kw.isEmpty()) return;
        SQLiteDatabase d = db.getWritableDatabase();
        d.beginTransaction();
        try {
            d.delete("search_history", "term=?", new String[]{kw});
            ContentValues cv = new ContentValues();
            cv.put("term", kw);
            d.insert("search_history", null, cv);
            d.execSQL("DELETE FROM search_history WHERE id NOT IN (SELECT id FROM search_history ORDER BY id DESC LIMIT 20)");
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
    }

    public static synchronized void removeSearchHistory(String term) {
        if (term == null) return;
        db.getWritableDatabase().delete("search_history", "term=?", new String[]{term});
    }

    public static synchronized void clearSearchHistory() {
        db.getWritableDatabase().delete("search_history", null, null);
    }

    // ------------------------------------------------------------ 备份 / 恢复
    public static synchronized String exportAll() {
        JSONObject o = new JSONObject();
        try {
            o.put("app", "yousheng");
            o.put("format", 1);
            o.put("favorites", favorites());
            o.put("history", history());
            o.put("downloads", downloads());
            o.put("playlists", playlists());
            o.put("enabledSources", new JSONArray(enabledSources()));
            o.put("searchHistory", searchHistory());
            o.put("exportedAt", System.currentTimeMillis());
        } catch (Exception ignored) {}
        return o.toString();
    }

    public static synchronized String importAll(String text) {
        try {
            JSONObject o = new JSONObject(text);
            if (!o.has("favorites") && !o.has("history") && !o.has("playlists")) return "不是由声的备份文件";
            int fav = mergeJsonArray("favorites", o.optJSONArray("favorites"));
            int his = mergeJsonArray("history", o.optJSONArray("history"));
            int dl = mergeJsonArray("downloads", o.optJSONArray("downloads"));
            int pl = mergePlaylists(o.optJSONArray("playlists"));
            return "恢复完成：收藏 +" + fav + "，历史 +" + his + "，下载 +" + dl + "，歌单 +" + pl;
        } catch (Exception e) {
            return "备份文件解析失败";
        }
    }

    private static int mergeJsonArray(String table, JSONArray src) {
        if (src == null) return 0;
        SQLiteDatabase d = db.getWritableDatabase();
        java.util.HashSet<String> have = new java.util.HashSet<>();
        try (Cursor c = d.rawQuery("SELECT key FROM " + table, null)) {
            while (c.moveToNext()) have.add(c.getString(0));
        }
        int added = 0;
        for (int i = 0; i < src.length(); i++) {
            JSONObject o = src.optJSONObject(i);
            if (o == null) continue;
            String k = keyOf(o);
            if (k.isEmpty() || have.contains(k)) continue;
            insertRaw(d, table, k, o);
            have.add(k);
            added++;
        }
        return added;
    }

    private static int mergePlaylists(JSONArray src) {
        if (src == null) return 0;
        SQLiteDatabase d = db.getWritableDatabase();
        int added = 0;
        for (int i = 0; i < src.length(); i++) {
            JSONObject o = src.optJSONObject(i);
            if (o == null) continue;
            String name = o.optString("name");
            JSONArray tracks = o.optJSONArray("tracks");
            if (name.isEmpty() || tracks == null) continue;
            boolean exists = false;
            try (Cursor c = d.rawQuery("SELECT 1 FROM playlists WHERE name=? LIMIT 1", new String[]{name})) {
                exists = c.moveToFirst();
            }
            if (exists) continue;
            long id = maxPlaylistId(d);
            ContentValues pv = new ContentValues();
            pv.put("id", id);
            pv.put("name", name);
            d.insert("playlists", null, pv);
            for (int j = 0; j < tracks.length(); j++) {
                JSONObject t = tracks.optJSONObject(j);
                if (t == null) continue;
                ContentValues tv = new ContentValues();
                tv.put("playlist_id", id);
                tv.put("key", keyOf(t));
                tv.put("json", t.toString());
                tv.put("position", j);
                d.insertWithOnConflict("playlist_tracks", null, tv, SQLiteDatabase.CONFLICT_IGNORE);
            }
            added++;
        }
        return added;
    }
}
