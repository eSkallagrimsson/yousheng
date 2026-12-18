package com.yousheng.app;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;

import java.util.ArrayList;
import java.util.List;

/** 本地音乐：从 MediaStore 扫描手机上的音频文件 */
public class LocalMusic {

    public static List<Track> scan(Context ctx) {
        List<Track> out = new ArrayList<>();
        Uri uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String[] proj = {
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.ALBUM_ID,
        };
        String sel = MediaStore.Audio.Media.IS_MUSIC + " != 0";
        String order = MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC";
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(uri, proj, sel, null, order);
            if (c == null) return out;
            while (c.moveToNext()) {
                long id = c.getLong(0);
                Track t = new Track();
                t.id = String.valueOf(id);
                t.source = "local";
                t.title = c.getString(1) == null ? "" : c.getString(1);
                t.artist = c.getString(2) == null ? "" : c.getString(2);
                t.album = c.getString(3) == null ? "" : c.getString(3);
                t.duration = (int) (c.getLong(4) / 1000);
                long albumId = c.getLong(5);
                t.cover = "content://media/external/audio/albumart/" + albumId;
                t.extra.put("uri", ContentUris.withAppendedId(uri, id).toString());
                out.add(t);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Exception ignored) {}
        }
        return out;
    }
}
