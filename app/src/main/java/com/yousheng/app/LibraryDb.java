package com.yousheng.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/**
 * 曲库 SQLite 数据库：
 * v1 的 kv 表保留用于旧版本数据迁移；v2 起收藏/历史/下载/歌单/歌单曲目/搜索历史各自成表。
 */
public class LibraryDb extends SQLiteOpenHelper {

    private static final String NAME = "yousheng_library.db";
    private static final int VERSION = 2;
    private static final String TABLE = "kv";

    public LibraryDb(Context c) {
        super(c.getApplicationContext(), NAME, null, VERSION);
        setWriteAheadLoggingEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        createV1(db);
        createV2(db);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) createV2(db);
    }

    private static void createV1(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE + " (name TEXT PRIMARY KEY, value TEXT NOT NULL)");
    }

    private static void createV2(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS favorites (id INTEGER PRIMARY KEY AUTOINCREMENT, key TEXT NOT NULL UNIQUE, json TEXT NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS history (id INTEGER PRIMARY KEY AUTOINCREMENT, key TEXT NOT NULL UNIQUE, json TEXT NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS downloads (id INTEGER PRIMARY KEY AUTOINCREMENT, key TEXT, json TEXT NOT NULL, saved_path TEXT)");
        db.execSQL("CREATE TABLE IF NOT EXISTS playlists (id INTEGER PRIMARY KEY, name TEXT NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS playlist_tracks (playlist_id INTEGER NOT NULL, key TEXT NOT NULL, json TEXT NOT NULL, position INTEGER NOT NULL, PRIMARY KEY(playlist_id, key))");
        db.execSQL("CREATE TABLE IF NOT EXISTS search_history (id INTEGER PRIMARY KEY AUTOINCREMENT, term TEXT NOT NULL UNIQUE)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_playlist_tracks_order ON playlist_tracks(playlist_id, position)");
    }

    public synchronized String get(String key, String def) {
        try (Cursor c = getReadableDatabase().query(TABLE, new String[]{"value"},
                "name=?", new String[]{key}, null, null, null)) {
            if (c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {}
        return def;
    }

    public synchronized void put(String key, String value) {
        ContentValues cv = new ContentValues();
        cv.put("name", key);
        cv.put("value", value == null ? "" : value);
        try {
            getWritableDatabase().insertWithOnConflict(TABLE, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception ignored) {}
    }
}
