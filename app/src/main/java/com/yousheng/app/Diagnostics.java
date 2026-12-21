package com.yousheng.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 轻量诊断日志：记录搜索/播放/下载/同步失败和崩溃堆栈，设置页可查看、分享、清空。 */
public final class Diagnostics {

    private static final String PREF = "diagnostics";
    private static final String KEY = "events";
    private static final int MAX = 120;
    private static final String CRASH_FILE = "crash_log.txt";

    private Diagnostics() {}

    public static synchronized void log(Context ctx, String category, String message) {
        if (ctx == null) return;
        try {
            SharedPreferences sp = ctx.getApplicationContext()
                    .getSharedPreferences(PREF, Context.MODE_PRIVATE);
            JSONArray arr;
            try { arr = new JSONArray(sp.getString(KEY, "[]")); }
            catch (Exception e) { arr = new JSONArray(); }
            JSONObject o = new JSONObject();
            o.put("time", new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()));
            o.put("cat", category == null ? "" : category);
            o.put("msg", scrub(message));
            arr.put(o);
            while (arr.length() > MAX) arr.remove(0);
            sp.edit().putString(KEY, arr.toString()).apply();
        } catch (Exception ignored) {}
    }

    private static String scrub(String message) {
        if (message == null) return "";
        String out = message;
        out = out.replaceAll("(?i)(cookie|set-cookie)\\s*[:=]\\s*[^\\s,;]+", "$1=***");
        out = out.replaceAll("(?i)(token|authorization|sessdata|bili_jct|__csrf)\\s*[:=]\\s*[^\\s,;]+", "$1=***");
        out = out.replaceAll("https?://[^\\s?]+\\?[^\\s]+", "https://***");
        return out;
    }

    /** 崩溃处理里同步追加堆栈到文件，避免异步写丢失。 */
    public static synchronized void writeCrashSync(Context ctx, Throwable t) {
        if (ctx == null || t == null) return;
        try {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            String text = "[" + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                    .format(new Date()) + "]\n" + sw + "\n";
            File f = new File(ctx.getApplicationContext().getFilesDir(), CRASH_FILE);
            if (f.exists() && f.length() > 128 * 1024) f.delete();
            FileOutputStream out = new FileOutputStream(f, true);
            out.write(text.getBytes("UTF-8"));
            out.close();
        } catch (Exception ignored) {}
    }

    public static synchronized String dump(Context ctx) {
        StringBuilder sb = new StringBuilder();
        if (ctx == null) return "";
        try {
            SharedPreferences sp = ctx.getApplicationContext()
                    .getSharedPreferences(PREF, Context.MODE_PRIVATE);
            JSONArray arr = new JSONArray(sp.getString(KEY, "[]"));
            sb.append("最近事件（").append(arr.length()).append("）\n");
            for (int i = arr.length() - 1; i >= 0; i--) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                sb.append(o.optString("time")).append(" [").append(o.optString("cat"))
                        .append("] ").append(scrub(o.optString("msg"))).append("\n");
            }
        } catch (Exception ignored) {}
        try {
            File f = new File(ctx.getApplicationContext().getFilesDir(), CRASH_FILE);
            if (f.exists() && f.length() > 0) {
                byte[] all = new byte[(int) Math.min(f.length(), 64 * 1024)];
                java.io.FileInputStream in = new java.io.FileInputStream(f);
                int n = in.read(all);
                in.close();
                if (n > 0) {
                    sb.append("\n—— 崩溃日志 ——\n");
                    sb.append(new String(all, 0, n, "UTF-8"));
                }
            }
        } catch (Exception ignored) {}
        return sb.toString();
    }

    public static synchronized void clear(Context ctx) {
        if (ctx == null) return;
        try {
            ctx.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .edit().remove(KEY).apply();
            File f = new File(ctx.getApplicationContext().getFilesDir(), CRASH_FILE);
            if (f.exists()) f.delete();
        } catch (Exception ignored) {}
    }
}
