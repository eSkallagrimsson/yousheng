package com.yousheng.app;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.Request;
import okhttp3.Response;

/**
 * 下载：界面只负责把任务交给 WorkManager，真正的解析、下载、写 MediaStore 在后台 Worker 中完成。
 * 进程被系统回收后任务仍会继续，下载完成后由 Worker 写入 Store 的下载记录。
 */
public class Downloader {

    public interface Progress { void onProgress(int percent); }

    public static final String TAG = "yousheng_download";
    private static final String META_PREFS = "yousheng_download_meta";
    public static final String KEY_TRACK = "track";
    public static final String KEY_PERCENT = "percent";
    public static final String KEY_PATH = "savedPath";
    public static final String KEY_ERROR = "error";

    /** 网络/IO 类异常可交给 WorkManager 退避重试；数据或本地文件错误直接失败。 */
    public static boolean isTransient(Throwable t) {
        return t instanceof java.io.IOException;
    }

    /** 暂停任务：停止当前 WorkManager 任务并记住曲目，继续时重新加入队列。 */
    public static void pause(Context ctx, Track t) {
        if (ctx == null || t == null) return;
        try {
            ctx.getApplicationContext().getSharedPreferences("yousheng_download_paused", Context.MODE_PRIVATE)
                    .edit().putString(t.key(), t.toJson().toString()).apply();
        } catch (Exception ignored) {}
    }

    public static java.util.List<Track> pausedTracks(Context ctx) {
        java.util.List<Track> out = new java.util.ArrayList<>();
        if (ctx == null) return out;
        try {
            java.util.Map<String, ?> all = ctx.getApplicationContext()
                    .getSharedPreferences("yousheng_download_paused", Context.MODE_PRIVATE).getAll();
            for (Object v : all.values()) {
                try { out.add(Track.fromJson(new JSONObject(String.valueOf(v)))); } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static void unpause(Context ctx, Track t) {
        if (ctx == null || t == null) return;
        ctx.getApplicationContext().getSharedPreferences("yousheng_download_paused", Context.MODE_PRIVATE)
                .edit().remove(t.key()).apply();
    }

    /** 加入后台下载队列（同一首歌尚在排队/下载时不会重复入队）。 */
    public static void enqueue(Context ctx, Track t) {
        enqueue(ctx, t, false);
    }

    /** 失败后重试：替换同名的旧任务。 */
    public static void retry(Context ctx, Track t) {
        enqueue(ctx, t, true);
    }

    static boolean isLocalSource(Track t) {
        return t != null && ("local".equals(t.source)
                || (t.extra != null && t.extra.optString("uri", "").startsWith("content://")));
    }

    private static void enqueue(Context ctx, Track t, boolean replace) {
        if (ctx == null || t == null) return;
        if (isLocalSource(t)) {
            android.widget.Toast.makeText(ctx, "本地音频已经在设备中，无需重复下载",
                    android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        if (!Entitlement.allowDownload(ctx, t)) return;
        Data input = new Data.Builder().putString(KEY_TRACK, t.toJson().toString()).build();
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();
        OneTimeWorkRequest req = new OneTimeWorkRequest.Builder(DownloadWorker.class)
                .setInputData(input)
                .addTag(TAG)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build();
        // WorkInfo 不公开 inputData，把曲目 JSON 按 workId 存一份，供下载管理页展示和失败重试
        String workId = req.getId().toString();
        ctx.getApplicationContext()
                .getSharedPreferences(META_PREFS, Context.MODE_PRIVATE).edit()
                .putString(workId, t.toJson().toString()).apply();
        ExistingWorkPolicy policy = replace ? ExistingWorkPolicy.REPLACE : ExistingWorkPolicy.KEEP;
        WorkManager.getInstance(ctx).enqueueUniqueWork("download:" + t.key(), policy, req);
    }

    /** 下载管理页用：根据 WorkInfo 取回对应的曲目。 */
    public static Track trackForWork(Context ctx, WorkInfo info) {
        if (ctx == null || info == null) return null;
        try {
            SharedPreferences sp = ctx.getApplicationContext()
                    .getSharedPreferences(META_PREFS, Context.MODE_PRIVATE);
            String json = sp.getString(info.getId().toString(), null);
            if (json == null || json.isEmpty()) return null;
            return Track.fromJson(new JSONObject(json));
        } catch (Exception e) {
            return null;
        }
    }

    /** 由后台 Worker 调用：解析并写入本地，返回保存路径；这是阻塞方法。 */
    public static String downloadNow(Context ctx, Track t, Progress progress) throws Exception {
        Sources.Stream s = Sources.resolve(t);
        if (s == null) throw new java.io.IOException("没有找到可用的音频地址");
        String mime = (s.mime == null || s.mime.isEmpty()) ? "audio/mpeg" : s.mime;
        String fileName = safe(t.artist + " - " + t.title) + "." + extFor(mime);
        Request.Builder rb = Http.req(s.url);
        if (s.headers != null) {
            for (String k : s.headers.keySet()) {
                String v = s.headers.get(k);
                if (v != null) rb.header(k, v);
            }
        }
        try (Response r = Http.CLIENT.newCall(rb.build()).execute()) {
            if (!r.isSuccessful()) throw new java.io.IOException("HTTP " + r.code());
            if (r.body() == null) throw new java.io.IOException("空响应");
            long total = r.body().contentLength();
            InputStream in = r.body().byteStream();
            String savedPath;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Audio.Media.DISPLAY_NAME, fileName);
                cv.put(MediaStore.Audio.Media.MIME_TYPE, mime);
                cv.put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/由声");
                cv.put(MediaStore.Audio.Media.IS_PENDING, 1);
                Uri item = ctx.getContentResolver().insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cv);
                if (item == null) {
                    try { in.close(); } catch (Exception ignored) {}
                    throw new java.io.IOException("未能创建下载文件");
                }
                boolean ok = false;
                try {
                    OutputStream out = ctx.getContentResolver().openOutputStream(item);
                    if (out == null) throw new java.io.IOException("未能写入下载文件");
                    long done = copy(in, out, total, progress);
                    if (total > 0 && done < total) throw new java.io.IOException("下载不完整");
                    ok = true;
                } finally {
                    try { in.close(); } catch (Exception ignored) {}
                    if (!ok) {
                        try { ctx.getContentResolver().delete(item, null, null); } catch (Exception ignored) {}
                    }
                }
                cv.clear();
                cv.put(MediaStore.Audio.Media.IS_PENDING, 0);
                ctx.getContentResolver().update(item, cv, null, null);
                savedPath = "Music/由声/" + fileName;
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_MUSIC), "由声");
                if (!dir.exists() && !dir.mkdirs()) {
                    try { in.close(); } catch (Exception ignored) {}
                    throw new java.io.IOException("未能创建下载目录");
                }
                File f = new File(dir, fileName);
                try {
                    FileOutputStream out = new FileOutputStream(f);
                    long done = copy(in, out, total, progress);
                    if (total > 0 && done < total) throw new java.io.IOException("下载不完整");
                } finally {
                    try { in.close(); } catch (Exception ignored) {}
                }
                MediaScannerConnection.scanFile(ctx,
                        new String[]{f.getAbsolutePath()}, new String[]{"audio/*"}, null);
                savedPath = f.getAbsolutePath();
            }
            if (progress != null) progress.onProgress(100);
            return savedPath;
        }
    }

    private static long copy(InputStream in, OutputStream out, long total, Progress progress) throws Exception {
        long done = 0;
        try {
            byte[] buf = new byte[64 * 1024];
            int n;
            int last = -1;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                done += n;
                if (total > 0 && progress != null) {
                    int p = Math.min(99, (int) (done * 100 / total));
                    if (p != last) {
                        last = p;
                        progress.onProgress(p);
                    }
                }
            }
            return done;
        } finally {
            try { out.flush(); } catch (Exception ignored) {}
            try { out.close(); } catch (Exception ignored) {}
        }
    }

    private static String extFor(String mime) {
        String m = mime == null ? "" : mime.toLowerCase(Locale.ROOT);
        if (m.contains("flac")) return "flac";
        if (m.contains("mp4") || m.contains("m4a") || m.contains("aac")) return "m4a";
        if (m.contains("ogg")) return "ogg";
        if (m.contains("wav")) return "wav";
        return "mp3";
    }

    private static String safe(String s) {
        if (s == null) return "audio";
        s = s.replaceAll("[\\\\/:*?\"<>|\\r\\n]+", "_").trim();
        if (s.isEmpty()) s = "audio";
        return s.length() > 100 ? s.substring(0, 100) : s;
    }
}
