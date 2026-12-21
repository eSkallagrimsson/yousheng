package com.yousheng.app;

import android.content.Intent;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** 本地音频导入与歌单 JSON 交换；只交换曲目描述，不写账号、音频或播放链接。 */
public class LibraryFilesActivity extends AppCompatActivity {
    private static final String[] CHOICES = {"选择本机音频（可多选）", "导入歌单 JSON", "导出在线曲目清单 JSON"};
    private static final String[] SOURCES = {"netease", "bilibili", "kugou", "kuwo", "qq", "fivesing"};
    private static final String[] KEYS = {"sid", "bvid", "hash", "rid", "mid", "songid"};
    private static final String[] FLAGS = {"ent_trial", "ent_region", "ent_no_dl", "ent_paid", "ent_vip"};
    private static final int MAX = 4 * 1024 * 1024;

    static void menu(final android.app.Activity a) {
        OptionSheet.show(a, "本地音频与歌单文件", Arrays.asList(CHOICES), -1,
                which -> a.startActivity(new Intent(a, LibraryFilesActivity.class).putExtra("mode", which)));
    }

    private TextView info;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        info = new TextView(this);
        info.setPadding(36, 48, 36, 48);
        info.setGravity(Gravity.CENTER);
        info.setTextSize(16);
        info.setText("请选择文件…");
        setContentView(info);
        int mode = getIntent().getIntExtra("mode", 0);
        if (saved != null) {
            info.setText("等待文件选择结果。若操作已中断，请返回设置页重新选择。");
            return;
        }
        Intent i = new Intent(mode == 2 ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mode == 0 ? "audio/*" : mode == 1 ? "*/*" : "application/json");
        if (mode == 2) i.putExtra(Intent.EXTRA_TITLE, "由声歌单.json");
        if (mode == 0) {
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        }
        try {
            startActivityForResult(i, 50 + mode);
        } catch (Exception e) {
            done("未能打开系统文件选择器");
        }
    }

    private void done(final String message) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            info.setText(message);
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("文件处理结果")
                    .setMessage(message)
                    .setPositiveButton("返回", (d, w) -> finish())
                    .setCancelable(false)
                    .show();
        });
    }

    @Override protected void onActivityResult(final int request, int result, final Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) {
            finish();
            return;
        }
        info.setText("正在处理所选文件，请稍候…");
        new Thread(() -> {
            try {
                if (request == 50) audio(data);
                else if (request == 51) load(data.getData());
                else if (request == 52) save(data.getData());
            } catch (Exception e) {
                done("操作未完成，请检查文件格式、空间及读取权限。已添加的歌曲会保留。");
            }
        }, "LibraryFiles").start();
    }

    private static String shortText(String s, int limit) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > limit ? s.substring(0, limit) : s;
    }

    private static String now() {
        return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date());
    }

    private static boolean yes(JSONObject d, String key) {
        return d != null && (d.optBoolean(key, false) || d.optInt(key, 0) == 1);
    }

    private void audio(Intent data) throws Exception {
        LinkedHashSet<Uri> selected = new LinkedHashSet<>();
        if (data.getData() != null) selected.add(data.getData());
        if (data.getClipData() != null) {
            for (int k = 0; k < data.getClipData().getItemCount(); k++) {
                selected.add(data.getClipData().getItemAt(k).getUri());
            }
        }
        int list = -1, added = 0;
        for (Uri u : selected) {
            if (u == null || !"content".equals(u.getScheme())) continue;
            try {
                String mime = getContentResolver().getType(u);
                if (mime != null && !mime.startsWith("audio/") && !"application/octet-stream".equals(mime)) continue;
                Track t = new Track();
                t.source = "local";
                t.id = UUID.nameUUIDFromBytes(u.toString().getBytes("UTF-8")).toString();
                t.extra.put("uri", u.toString());
                MediaMetadataRetriever reader = new MediaMetadataRetriever();
                try {
                    reader.setDataSource(this, u);
                    if (!"yes".equals(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))) continue;
                    t.title = shortText(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE), 256);
                    t.artist = shortText(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST), 256);
                    t.album = shortText(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM), 256);
                    String ms = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    if (ms != null) t.duration = (int) (Long.parseLong(ms) / 1000);
                } finally {
                    reader.release();
                }
                if (t.title.isEmpty()) {
                    try (Cursor c = getContentResolver().query(u,
                            new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                        if (c != null && c.moveToFirst()) t.title = shortText(c.getString(0), 256);
                    }
                }
                if (t.title.isEmpty()) t.title = "本地音频 " + (added + 1);
                getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if (list < 0) list = Store.createPlaylist("本地导入 " + now());
                if (list >= 0 && Store.addToPlaylist(list, t)) added++;
            } catch (Exception ignored) {}
        }
        done("添加到本地歌单 " + added + " 首，跳过 " + (selected.size() - added)
                + " 个文件。\n音频保留在原位置。请勿移动或删除源文件。");
    }

    private static JSONObject clean(JSONObject t) throws Exception {
        if (t == null) return null;
        String source = t.optString("source"), id = t.optString("id"), title = shortText(t.optString("title"), 256);
        int i = Arrays.asList(SOURCES).indexOf(source);
        if (i < 0 || !id.matches("[A-Za-z0-9_-]{1,96}") || title.isEmpty()) return null;
        JSONObject extra = t.optJSONObject("extra");
        String type = t.optString("songtype", extra == null ? "yc" : extra.optString("songtype", "yc"));
        JSONObject out = new JSONObject().put("source", source).put("id", id).put("title", title)
                .put("artist", shortText(t.optString("artist"), 256))
                .put("album", shortText(t.optString("album"), 256))
                .put("duration", Math.min(Math.max(t.optInt("duration"), 0), 86400));
        if (i == 5 && type.matches("yc|fc|bz")) out.put("songtype", type);
        for (String key : FLAGS) {
            if (yes(extra, key) || yes(t, key)) out.put(key, true);
        }
        return out;
    }

    private void save(Uri u) throws Exception {
        JSONArray lists = Store.playlists(), result = new JSONArray();
        int total = 0, skipped = 0;
        for (int i = 0; i < lists.length(); i++) {
            JSONObject p = lists.getJSONObject(i);
            JSONArray tracks = p.getJSONArray("tracks"), items = new JSONArray();
            for (int k = 0; k < tracks.length(); k++) {
                JSONObject entry = clean(tracks.optJSONObject(k));
                if (entry == null) {
                    skipped++;
                    continue;
                }
                items.put(entry);
                total++;
            }
            if (items.length() > 0) {
                result.put(new JSONObject().put("name", shortText(p.optString("name"), 80)).put("tracks", items));
            }
        }
        byte[] bytes = new JSONObject().put("schema", "yousheng-list-1")
                .put("playlists", result).toString().getBytes("UTF-8");
        if (bytes.length > MAX || total > 10000 || result.length() > 200) {
            done("清单过大，未写入。上限 200 张歌单、10000 首、4 MiB。");
            return;
        }
        try (OutputStream os = getContentResolver().openOutputStream(u, "wt")) {
            if (os == null) throw new IOException();
            os.write(bytes);
        }
        done("导出 " + result.length() + " 张歌单、" + total + " 首。跳过本地文件及不支持的来源 "
                + skipped + " 首。清单不含登录信息、音频或播放地址。");
    }

    private void load(Uri u) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (InputStream in = getContentResolver().openInputStream(u)) {
            if (in == null) throw new IOException();
            byte[] block = new byte[8192];
            int n;
            while ((n = in.read(block)) != -1) {
                if (n + b.size() > MAX) throw new IOException();
                b.write(block, 0, n);
            }
        }
        JSONObject doc = new JSONObject(b.toString("UTF-8").replaceFirst("^\uFEFF", ""));
        if (!"yousheng-list-1".equals(doc.optString("schema"))) throw new IOException();
        JSONArray lists = doc.getJSONArray("playlists");
        if (lists.length() > 200) throw new IOException();
        int seen = 0, total = 0, created = 0;
        for (int i = 0; i < lists.length(); i++) {
            seen += lists.getJSONObject(i).getJSONArray("tracks").length();
            if (seen > 10000) throw new IOException();
        }
        for (int i = 0; i < lists.length(); i++) {
            JSONObject p = lists.getJSONObject(i);
            JSONArray tracks = p.getJSONArray("tracks");
            int list = -1;
            Set<String> unique = new HashSet<>();
            for (int k = 0; k < tracks.length(); k++) {
                JSONObject x = clean(tracks.optJSONObject(k));
                if (x == null) continue;
                Track t = new Track();
                t.id = x.getString("id");
                t.source = x.getString("source");
                if (!unique.add(t.source + ":" + t.id)) continue;
                t.title = x.getString("title");
                t.artist = x.optString("artist");
                t.album = x.optString("album");
                t.duration = x.optInt("duration");
                int j = Arrays.asList(SOURCES).indexOf(t.source);
                t.extra.put(KEYS[j], t.id);
                if (j == 5) t.extra.put("songtype", x.optString("songtype", "yc"));
                for (String key : FLAGS) if (yes(x, key)) t.extra.put(key, true);
                if (list < 0) {
                    list = Store.createPlaylist("导入 · " + shortText(p.optString("name", "歌单"), 80));
                    if (list < 0) throw new IOException();
                    created++;
                }
                if (Store.addToPlaylist(list, t)) total++;
            }
        }
        done("新增 " + created + " 张本地歌单、" + total + " 首。跳过重复或无效项 " + (seen - total)
                + " 首。未覆盖本地或云端歌单，能否播放由平台决定。");
    }
}
