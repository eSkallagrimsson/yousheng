package com.yousheng.app;

import android.content.Context;
import android.content.SharedPreferences;

/** 平台配色：每个音源有各自的主题色，界面跟随当前播放歌曲的音源变色 */
public class Ui {
    public static final int DEFAULT_ACCENT = 0xFF2FD3C6;
    public static final int DIM = 0xFF8A8A8E;

    /** 大屏 / 平板上让主内容居中并限制可读宽度，避免单列被无限拉宽。 */
    public static void applyReadableWidth(android.app.Activity a, int maxWidthDp) {
        if (a == null) return;
        try {
            if (a.getResources().getConfiguration().smallestScreenWidthDp < 600) return;
            int wDp = a.getResources().getConfiguration().screenWidthDp;
            int padDp = Math.max(0, (wDp - maxWidthDp) / 2);
            if (padDp <= 0) return;
            android.view.ViewGroup root = a.findViewById(android.R.id.content);
            if (root == null || root.getChildCount() == 0) return;
            android.view.View child = root.getChildAt(0);
            int px = Math.round(padDp * a.getResources().getDisplayMetrics().density);
            child.setPadding(px, child.getPaddingTop(), px, child.getPaddingBottom());
        } catch (Exception ignored) {}
    }

    public static int color(Context ctx, int resId) {
        return androidx.core.content.ContextCompat.getColor(ctx, resId);
    }

    public static String themeMode(Context ctx) {
        return ctx.getSharedPreferences("yousheng", Context.MODE_PRIVATE)
                .getString("theme_mode", "dark");
    }

    public static boolean isNight(Context ctx) {
        int mode = ctx.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    public static void applyThemeMode(Context ctx, String mode) {
        ctx.getSharedPreferences("yousheng", Context.MODE_PRIVATE)
                .edit().putString("theme_mode", mode == null ? "dark" : mode).apply();
        applySavedTheme(ctx);
    }

    public static void applySavedTheme(Context ctx) {
        String mode = themeMode(ctx);
        int night = "light".equals(mode)
                ? androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
                : ("system".equals(mode)
                ? androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                : androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES);
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(night);
    }

    public static int accentForSource(String source) {
        if (source != null) {
            for (Sources.SourceInfo s : Sources.SOURCES) {
                if (s.key.equals(source)) return parse(s.color);
            }
        }
        return DEFAULT_ACCENT;
    }

    /** 当前应使用的强调色：正在播放曲目的音源色，没有则用最近记录的音源，再否则默认红 */
    public static String sourceName(String key) {
        if (key != null) {
            for (Sources.SourceInfo s : Sources.SOURCES) {
                if (s.key.equals(key)) return s.name;
            }
        }
        return key == null ? "" : key;
    }

    public static String colorMode(Context ctx) {
        return ctx.getSharedPreferences("yousheng", Context.MODE_PRIVATE)
                .getString("color_mode", "off");
    }

    public static void setColorMode(Context ctx, String mode) {
        ctx.getSharedPreferences("yousheng", Context.MODE_PRIVATE)
                .edit().putString("color_mode", mode == null ? "off" : mode).apply();
    }

    public static String colorModeLabel(String mode) {
        if ("auto".equals(mode)) return "跟随当前歌曲";
        if (mode != null && mode.startsWith("fix:")) return "固定 · " + sourceName(mode.substring(4));
        return "关闭";
    }

    public static boolean colorBySource(Context ctx) {
        return !"off".equals(colorMode(ctx));
    }

    public static boolean showSource(Context ctx) {
        android.content.SharedPreferences p = ctx.getSharedPreferences("yousheng", Context.MODE_PRIVATE);
        // 新安装默认显示来源徽标；用户手动关闭后尊重其选择
        return !p.contains("show_source") || p.getBoolean("show_source", true);
    }

    public static void setColorBySource(Context ctx, boolean v) {
        ctx.getSharedPreferences("yousheng", Context.MODE_PRIVATE)
                .edit().putBoolean("color_by_source", v).apply();
    }

    public static void setShowSource(Context ctx, boolean v) {
        ctx.getSharedPreferences("yousheng", Context.MODE_PRIVATE)
                .edit().putBoolean("show_source", v).apply();
    }

    public static int playerAccent(Context ctx, String trackSource) {
        String mode = colorMode(ctx);
        if ("auto".equals(mode)) return accentForSource(trackSource);
        if (mode != null && mode.startsWith("fix:")) return accentForSource(mode.substring(4));
        return DEFAULT_ACCENT;
    }

    public static int accentForCurrent(Context ctx) {
        String mode = colorMode(ctx);
        if (mode != null && mode.startsWith("fix:")) return accentForSource(mode.substring(4));
        if (!"auto".equals(mode)) return DEFAULT_ACCENT;
        MusicService svc = MusicService.instance;
        if (svc != null && svc.current() != null && svc.current().source != null
                && !svc.current().source.isEmpty()) {
            return accentForSource(svc.current().source);
        }
        try {
            SharedPreferences sp = ctx.getSharedPreferences("yousheng", Context.MODE_PRIVATE);
            String src = sp.getString("accent_source", "");
            if (!src.isEmpty()) return accentForSource(src);
        } catch (Exception ignored) {}
        return DEFAULT_ACCENT;
    }

    public static void rememberSource(Context ctx, String source) {
        try {
            ctx.getSharedPreferences("yousheng", Context.MODE_PRIVATE)
                    .edit().putString("accent_source", source == null ? "" : source).apply();
        } catch (Exception ignored) {}
    }

    private static int parse(String s) {
        try { return android.graphics.Color.parseColor(s); }
        catch (Exception e) { return DEFAULT_ACCENT; }
    }
}
