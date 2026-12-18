package com.yousheng.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.Request;
import okhttp3.Response;

/** 极简封面加载器：内存缓存 + 线程池 + OkHttp */
public class CoverLoader {

    private static final LruCache<String, Bitmap> CACHE =
            new LruCache<String, Bitmap>(8 * 1024 * 1024) {
                @Override protected int sizeOf(String key, Bitmap value) {
                    return value.getByteCount();
                }
            };

    public interface ColorCallback { void onColor(int color); }

    /** 提取封面主色，用于播放页动态渐变与进度条配色。 */
    public static void dominantColor(final String url, final ColorCallback cb) {
        if (cb == null || url == null || url.isEmpty()) return;
        String u = url;
        if (u.startsWith("//")) u = "https:" + u;
        final String fu = u;
        Bitmap cached = CACHE.get(fu);
        if (cached != null) { cb.onColor(averageColor(cached)); return; }
        POOL.execute(() -> {
            try {
                Request.Builder rb = Http.req(fu);
                if (fu.contains("126.net") || fu.contains("163.com")) rb.header("Referer", "https://music.163.com/");
                else if (fu.contains("qpic.cn") || fu.contains("y.qq.com") || fu.contains("gtimg.cn")) rb.header("Referer", "https://y.qq.com/");
                else if (fu.contains("kugou.com")) rb.header("Referer", "https://www.kugou.com/");
                else if (fu.contains("kuwo.cn")) rb.header("Referer", "https://www.kuwo.cn/");
                else if (fu.contains("hdslb.com") || fu.contains("bilibili.com")) rb.header("Referer", "https://www.bilibili.com/");
                try (Response r = Http.CLIENT.newCall(rb.build()).execute()) {
                    if (!r.isSuccessful()) return;
                    byte[] bytes = r.body().bytes();
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = 2;
                    Bitmap bm = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
                    if (bm == null) return;
                    CACHE.put(fu, bm);
                    cb.onColor(averageColor(bm));
                }
            } catch (Throwable ignored) {}
        });
    }

    private static int averageColor(Bitmap bm) {
        try {
            long r = 0, g = 0, b = 0, n = 0;
            int w = bm.getWidth(), h = bm.getHeight();
            int step = Math.max(1, Math.min(w, h) / 32);
            for (int y = 0; y < h; y += step) {
                for (int x = 0; x < w; x += step) {
                    int px = bm.getPixel(x, y);
                    if (android.graphics.Color.alpha(px) < 128) continue;
                    int pr = android.graphics.Color.red(px);
                    int pg = android.graphics.Color.green(px);
                    int pb = android.graphics.Color.blue(px);
                    int mx = Math.max(pr, Math.max(pg, pb));
                    int mn = Math.min(pr, Math.min(pg, pb));
                    if (mx > 245 && mn > 232) continue;
                    r += pr; g += pg; b += pb; n++;
                }
            }
            if (n == 0) return 0xFF2FD3C6;
            return android.graphics.Color.rgb((int) (r / n), (int) (g / n), (int) (b / n));
        } catch (Throwable e) {
            return 0xFF2FD3C6;
        }
    }

    public static long cacheBytes() {
        return CACHE.size();
    }

    public static void clearCache() {
        CACHE.evictAll();
        RESOLVED.evictAll();
    }

    /** 已经查过的曲目封面地址；空字符串表示查不到，本次运行内不再重复请求 */
    private static final LruCache<String, String> RESOLVED = new LruCache<>(512);

    private static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    private static final ExecutorService RESOLVER = Executors.newFixedThreadPool(2);

    /** 给歌曲列表 / 迷你播放器用：没有封面时异步补封面，并回填到 Track.cover。 */
    public static void load(ImageView iv, Track t) {
        if (iv == null) return;
        if (t == null) { placeholder(iv); return; }
        String url = t.cover;
        if (url != null && !url.isEmpty()) { load(iv, url); return; }
        String key = t.key();
        if (key == null || key.equals(":")) key = "meta:" + t.title + "|" + t.artist;
        final String cacheKey = key;
        final String known = RESOLVED.get(cacheKey);
        if (known != null) {
            if (!known.isEmpty()) {
                t.cover = known;
                load(iv, known);
            } else {
                placeholder(iv);
            }
            return;
        }
        placeholder(iv);
        final String tag = "track:" + cacheKey;
        iv.setTag(tag);
        final Track ft = t;
        RESOLVER.execute(() -> {
            String found = "";
            try {
                Http.setThreadClient(Http.SHORT);
                found = Sources.coverFor(ft);
            } catch (Throwable ignored) {
            } finally {
                Http.clearThreadClient();
            }
            final String got = found == null ? "" : found;
            RESOLVED.put(cacheKey, got);
            if (got.isEmpty()) return;
            ft.cover = got;
            iv.post(() -> {
                if (tag.equals(iv.getTag())) load(iv, got);
            });
        });
    }

    public static void load(ImageView iv, String url) {
        if (iv == null) return;
        if (url == null || url.isEmpty()) {
            placeholder(iv);
            return;
        }
        if (url.startsWith("//")) url = "https:" + url;
        final String u = url;
        Bitmap cached = CACHE.get(u);
        if (cached != null) {
            show(iv, cached);
            return;
        }
        placeholder(iv);
        iv.setTag(u);
        POOL.execute(() -> {
            try {
                Request.Builder rb = Http.req(u);
                if (u.contains("qpic.cn") || u.contains("y.qq.com") || u.contains("gtimg.cn")) rb.header("Referer", "https://y.qq.com/");
                else if (u.contains("kugou.com")) rb.header("Referer", "https://www.kugou.com/");
                else if (u.contains("kuwo.cn")) rb.header("Referer", "https://www.kuwo.cn/");
                else if (u.contains("126.net") || u.contains("163.com")) rb.header("Referer", "https://music.163.com/");
                else if (u.contains("hdslb.com") || u.contains("bilibili.com")) rb.header("Referer", "https://www.bilibili.com/");
                Request req = rb.build();
                try (Response r = Http.CLIENT.newCall(req).execute()) {
                    if (!r.isSuccessful()) return;
                    byte[] bytes = r.body().bytes();
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
                    int sample = 1;
                    int maxSide = Math.max(bounds.outWidth, bounds.outHeight);
                    while (maxSide / (sample * 2) >= 256) sample *= 2;
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = sample;
                    Bitmap bm = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
                    if (bm == null) return;
                    CACHE.put(u, bm);
                    iv.post(() -> {
                        if (u.equals(iv.getTag())) show(iv, bm);
                    });
                }
            } catch (Throwable ignored) {}
        });
    }

    /** 给发现页唱片架卡片加载真实封面背景（圆角 + 压暗，保证白字可读）。 */
    public static void loadCardBackground(final android.view.View v, final String url,
                                          final int radiusPx, final int scrimColor) {
        if (v == null || url == null || url.isEmpty()) return;
        String u = url;
        if (u.startsWith("//")) u = "https:" + u;
        final String fu = u;
        Bitmap cached = CACHE.get(fu);
        if (cached != null) { applyCardBackground(v, cached, radiusPx, scrimColor); return; }
        POOL.execute(() -> {
            try {
                Request.Builder rb = Http.req(fu);
                if (fu.contains("126.net") || fu.contains("163.com")) rb.header("Referer", "https://music.163.com/");
                try (Response r = Http.CLIENT.newCall(rb.build()).execute()) {
                    if (!r.isSuccessful()) return;
                    byte[] bytes = r.body().bytes();
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
                    int sample = 1;
                    int maxSide = Math.max(bounds.outWidth, bounds.outHeight);
                    while (maxSide / (sample * 2) >= 256) sample *= 2;
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = sample;
                    Bitmap bm = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
                    if (bm == null) return;
                    CACHE.put(fu, bm);
                    v.post(() -> applyCardBackground(v, bm, radiusPx, scrimColor));
                }
            } catch (Throwable ignored) {}
        });
    }

    private static void applyCardBackground(android.view.View v, Bitmap bm, int radiusPx, int scrimColor) {
        try {
            androidx.core.graphics.drawable.RoundedBitmapDrawable d =
                    androidx.core.graphics.drawable.RoundedBitmapDrawableFactory.create(v.getResources(), bm);
            d.setCornerRadius(radiusPx);
            if (scrimColor != 0) d.setColorFilter(scrimColor, android.graphics.PorterDuff.Mode.SRC_ATOP);
            v.setBackground(d);
        } catch (Throwable ignored) {}
    }

    private static void placeholder(ImageView iv) {
        int p = Math.round(iv.getResources().getDisplayMetrics().density * 12);
        iv.setImageDrawable(null);
        iv.setPadding(p, p, p, p);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setImageResource(R.drawable.ic_music_ph);
        iv.setAlpha(1f);
        iv.setTag(null);
    }

    private static void show(ImageView iv, Bitmap bm) {
        iv.setPadding(0, 0, 0, 0);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setImageBitmap(bm);
        iv.setAlpha(0f);
        iv.animate().alpha(1f).setDuration(200).start();
    }
}
