package com.yousheng.app;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 设置页：下拉项均使用自定义底部弹层（OptionSheet），不用系统 AlertDialog 列表 */
public class SettingsActivity extends AppCompatActivity {

    private static final String[] SYNC_SOURCES = {"netease", "bilibili", "qq", "kugou", "kuwo", "fivesing"};

    @Override protected void onResume() {
        super.onResume();
        UpdateManager.maybeInstallPending(this);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_settings);
        Ui.applyReadableWidth(this, 720);
        decorateSettingsRows();
        decorateSwitchRow(R.id.swSource, R.drawable.ic_source);
        decorateSwitchRow(R.id.swPrefetch, R.drawable.ic_clock);
        setupThemeSegmented();

        findViewById(R.id.sBack).setOnClickListener(v -> finish());

        findViewById(R.id.rowColor).setOnClickListener(v -> showColorDialog());
        refreshColorValue();

        final SwitchCompat swSource = findViewById(R.id.swSource);
        swSource.setChecked(Ui.showSource(this));
        swSource.setOnCheckedChangeListener((btn, checked) -> Ui.setShowSource(this, checked));

        findViewById(R.id.rowAccount).setOnClickListener(v -> showAccountDialog());
        findViewById(R.id.rowUpdate).setOnClickListener(v -> showUpdateDialog());
        findViewById(R.id.rowSources).setOnClickListener(v -> showSourceDialog());
        findViewById(R.id.rowSpeed).setOnClickListener(v -> runSourceSpeedTest());

        findViewById(R.id.rowClearHistory).setOnClickListener(v -> {
            final org.json.JSONArray backup = Store.searchHistory();
            Store.clearSearchHistory();
            UndoBar.show(this, "已清除搜索历史", () -> {
                for (int i = backup.length() - 1; i >= 0; i--) {
                    String term = backup.optString(i);
                    if (term != null && !term.trim().isEmpty()) Store.addSearchHistory(term);
                }
            });
        });
        findViewById(R.id.rowBackup).setOnClickListener(v -> backupDialog());
        findViewById(R.id.rowFiles).setOnClickListener(v -> LibraryFilesActivity.menu(this));
        findViewById(R.id.rowDiagnostics).setOnClickListener(v -> showDiagnostics());
        findViewById(R.id.rowBattery).setOnClickListener(v -> showBatteryHelpDialog());
        Sources.setQualityPref(getSharedPreferences("yousheng", MODE_PRIVATE).getInt("quality_pref", 1));
        refreshQualityValue();
        findViewById(R.id.rowQuality).setOnClickListener(v -> showQualityDialog());
        refreshThemeValue();
        findViewById(R.id.rowTheme).setOnClickListener(v -> showThemeDialog());
        android.view.View about = findViewById(R.id.rowAbout);
        if (about != null) {
            about.setOnClickListener(v -> {
                String ver = "";
                try {
                    ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                } catch (Exception ignored) {}
                final String versionText = ver == null ? "" : ver;
                new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle("关于由声")
                        .setMessage("由声 v" + versionText + "\n多源音乐播放器"
                                + "\n\n支持聚合搜索、同步歌单、播放下载、歌词翻译与主题切换。")
                        .setPositiveButton("复制版本信息", (d, w) -> {
                            try {
                                android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                        getSystemService(CLIPBOARD_SERVICE);
                                cm.setPrimaryClip(android.content.ClipData.newPlainText("由声版本",
                                        "由声 " + versionText + " / Android " + android.os.Build.VERSION.RELEASE
                                                + " / " + android.os.Build.MODEL));
                                Toast.makeText(this, "版本信息已复制", Toast.LENGTH_SHORT).show();
                            } catch (Exception ignored) {}
                        })
                        .setNegativeButton("关闭", null)
                        .show();
            });
        }
        android.view.View clearCache = findViewById(R.id.rowClearCache);
        if (clearCache != null) {
            clearCache.setOnClickListener(v -> {
                long bytes = CoverLoader.cacheBytes();
                CoverLoader.clearCache();
                Toast.makeText(this, "已清除封面缓存 " + String.format(java.util.Locale.US,
                        "%.1f MB", bytes / 1048576.0), Toast.LENGTH_SHORT).show();
            });
        }
        SwitchCompat swPrefetch = findViewById(R.id.swPrefetch);
        if (swPrefetch != null) {
            swPrefetch.setChecked(getSharedPreferences("yousheng", MODE_PRIVATE)
                    .getBoolean("prefetch_wifi_only", true));
            swPrefetch.setOnCheckedChangeListener((btn, checked) ->
                    getSharedPreferences("yousheng", MODE_PRIVATE).edit()
                            .putBoolean("prefetch_wifi_only", checked).apply());
        }
        installSettingsSearch();
    }

    private void installSettingsSearch() {
        View back = findViewById(R.id.sBack);
        if (back == null || !(back.getParent() instanceof LinearLayout)) return;
        View header = (View) back.getParent();
        if (!(header.getParent() instanceof LinearLayout)) return;
        final LinearLayout container = (LinearLayout) header.getParent();
        if (container.findViewWithTag("settingsSearch") != null) return;
        final EditText search = new EditText(this);
        search.setTag("settingsSearch");
        search.setSingleLine(true);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setOnEditorActionListener((v, actionId, event) -> {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
            v.clearFocus();
            return true;
        });
        search.setHint("搜索设置，比如音质、同步、缓存");
        search.setTextSize(14);
        search.setTextColor(Ui.color(this, R.color.text));
        search.setHintTextColor(Ui.color(this, R.color.text_dim));
        search.setBackgroundResource(R.drawable.bg_input);
        search.setPadding(dp(14), dp(10), dp(14), dp(10));
        search.setMinHeight(dp(48));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.setMargins(dp(16), dp(4), dp(16), dp(8));
        container.addView(search, 1, slp);
        final TextView none = new TextView(this);
        none.setText("没找到相关设置，换个关键词试试。");
        none.setTextColor(Ui.color(this, R.color.text_dim));
        none.setTextSize(12);
        none.setGravity(android.view.Gravity.CENTER);
        none.setPadding(dp(16), dp(24), dp(16), dp(24));
        none.setVisibility(View.GONE);
        container.addView(none, 2);
        final java.util.Map<View, Integer> initial = new java.util.LinkedHashMap<>();
        for (int i = 3; i < container.getChildCount(); i++) {
            View v = container.getChildAt(i);
            initial.put(v, v.getVisibility());
            if (v instanceof LinearLayout && ((LinearLayout) v).getOrientation() == LinearLayout.VERTICAL) {
                LinearLayout box = (LinearLayout) v;
                for (int k = 0; k < box.getChildCount(); k++) {
                    View child = box.getChildAt(k);
                    initial.put(child, child.getVisibility());
                }
            }
        }
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                String q = s == null ? "" : s.toString().trim().toLowerCase(java.util.Locale.ROOT);
                boolean any = false;
                for (java.util.Map.Entry<View, Integer> e : initial.entrySet()) {
                    View v = e.getKey();
                    boolean match = q.isEmpty() || settingsText(v).toLowerCase(java.util.Locale.ROOT).contains(q);
                    if (!q.isEmpty() && v instanceof TextView && v.getParent() == container && !v.isClickable()) {
                        match = false;
                    }
                    int state = match ? e.getValue() : View.GONE;
                    v.setVisibility(state);
                    if (state == View.VISIBLE) any = true;
                }
                none.setVisibility(any ? View.GONE : View.VISIBLE);
            }
        });
    }

    private String settingsText(View v) {
        if (v instanceof TextView) return ((TextView) v).getText() == null ? "" : ((TextView) v).getText().toString();
        StringBuilder sb = new StringBuilder();
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                sb.append(settingsText(group.getChildAt(i))).append(' ');
            }
        }
        return sb.toString();
    }

    private int dp(float v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }

    private void decorateSettingsRows() {
        decorateRow(R.id.rowTheme, R.drawable.ic_today, "外观模式");
        decorateRow(R.id.rowQuality, R.drawable.ic_note, "网易云 / 5Sing 生效");
        decorateRow(R.id.rowColor, R.drawable.ic_source, "跟随当前歌曲所属平台配色");
        decorateRow(R.id.rowAccount, R.drawable.ic_nav_mine, "登录、同步、写回与清除登录态");
        decorateRow(R.id.rowUpdate, R.drawable.ic_update, "自动检查、跳过版本与安装新版本");
        decorateRow(R.id.rowSources, R.drawable.ic_source, "选择启用的音源并查看健康状态");
        decorateRow(R.id.rowSpeed, R.drawable.ic_clock, "测试各音源的搜索响应速度");
        decorateRow(R.id.rowClearHistory, R.drawable.ic_clock, "清空本机搜索历史");
        decorateRow(R.id.rowBackup, R.drawable.ic_update, "导出或恢复收藏、历史、歌单等");
        decorateRow(R.id.rowFiles, R.drawable.ic_playlist, "导入本地音频，导入或导出歌单 JSON");
        decorateRow(R.id.rowDiagnostics, R.drawable.ic_settings, "查看、分享或清空本机诊断日志");
        decorateRow(R.id.rowClearCache, R.drawable.ic_download, "清理封面内存与地址缓存");
        decorateRow(R.id.rowBattery, R.drawable.ic_clock, "各厂商后台保活、通知与自启动提示");
        decorateRow(R.id.rowAbout, R.drawable.ic_settings, "版本信息与复制的诊断信息");
    }

    private void decorateRow(int id, int iconRes, String subtitle) {
        View row = findViewById(id);
        if (row == null) return;
        int accent = Ui.color(this, R.color.accent);
        if (row instanceof TextView) {
            TextView tv = (TextView) row;
            tv.setCompoundDrawablesWithIntrinsicBounds(iconRes, 0, 0, 0);
            tv.setCompoundDrawablePadding(dp(12));
            tv.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(accent));
            appendSubtitle(tv, subtitle);
            return;
        }
        if (!(row instanceof LinearLayout)) return;
        LinearLayout ll = (LinearLayout) row;
        TextView title = null;
        for (int i = 0; i < ll.getChildCount(); i++) {
            View ch = ll.getChildAt(i);
            if (ch instanceof TextView) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) ch.getLayoutParams();
                if (lp != null && lp.width == 0 && lp.weight > 0) { title = (TextView) ch; break; }
            }
        }
        ImageView icon = new ImageView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(38));
        lp.setMarginEnd(dp(12));
        icon.setLayoutParams(lp);
        icon.setBackgroundResource(R.drawable.bg_icon_tile);
        icon.setPadding(dp(8), dp(8), dp(8), dp(8));
        icon.setImageResource(iconRes);
        icon.setColorFilter(accent);
        icon.setContentDescription(null);
        ll.addView(icon, 0);
        if (title != null && title.getParent() == ll && !hasExistingSubtitle(ll, title)) {
            appendSubtitle(title, subtitle);
        }
    }

    private boolean hasExistingSubtitle(LinearLayout row, TextView title) {
        float limit = 12.5f * getResources().getDisplayMetrics().scaledDensity;
        for (int i = 0; i < row.getChildCount(); i++) {
            View ch = row.getChildAt(i);
            if (ch != title && ch instanceof TextView) {
                TextView tv = (TextView) ch;
                if (tv.getVisibility() == View.VISIBLE && tv.getText().length() > 0 && tv.getTextSize() <= limit) {
                    return true;
                }
            }
        }
        return false;
    }

    private void decorateSwitchRow(int switchId, int iconRes) {
        View sw = findViewById(switchId);
        if (sw == null || !(sw.getParent() instanceof LinearLayout)) return;
        LinearLayout row = (LinearLayout) sw.getParent();
        if (row.getChildCount() > 0 && row.getChildAt(0) instanceof ImageView) return;
        ImageView icon = new ImageView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(38));
        lp.setMarginEnd(dp(12));
        icon.setLayoutParams(lp);
        icon.setBackgroundResource(R.drawable.bg_icon_tile);
        icon.setPadding(dp(8), dp(8), dp(8), dp(8));
        icon.setImageResource(iconRes);
        icon.setColorFilter(Ui.color(this, R.color.accent));
        icon.setContentDescription(null);
        row.addView(icon, 0);
    }

    private void setupThemeSegmented() {
        View old = findViewById(R.id.themeValue);
        if (!(old instanceof TextView) || !(old.getParent() instanceof LinearLayout)) return;
        LinearLayout row = (LinearLayout) old.getParent();
        int index = row.indexOfChild(old);
        row.removeView(old);
        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setGravity(android.view.Gravity.CENTER_VERTICAL);
        String[] modes = {"light", "dark", "system"};
        String[] labels = {"浅色", "深色", "系统"};
        int accent = Ui.color(this, R.color.accent);
        int dim = Ui.color(this, R.color.text_dim);
        String current = Ui.themeMode(this);
        for (int i = 0; i < modes.length; i++) {
            final String mode = modes[i];
            TextView chip = new TextView(this);
            chip.setText(labels[i]);
            chip.setTextSize(12);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setBackgroundResource(R.drawable.bg_chip);
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setSelected(mode.equals(current));
            chip.setTextColor(mode.equals(current) ? accent : dim);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(44), dp(32));
            lp.setMarginStart(dp(4));
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> Ui.applyThemeMode(this, mode));
            seg.addView(chip);
        }
        row.addView(seg, index);
    }

    private void appendSubtitle(TextView tv, String subtitle) {
        if (tv == null || subtitle == null || subtitle.isEmpty()) return;
        CharSequence cur = tv.getText();
        if (cur != null && cur.toString().contains("\n")) return;
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        sb.append(cur == null ? "" : cur);
        int start = sb.length();
        sb.append("\n").append(subtitle);
        sb.setSpan(new android.text.style.RelativeSizeSpan(0.78f), start + 1, sb.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new android.text.style.ForegroundColorSpan(Ui.color(this, R.color.text_dim)),
                start + 1, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        tv.setText(sb);
        tv.setLineSpacing(dp(2), 1f);
    }

    private void refreshThemeValue() {
        TextView tv = findViewById(R.id.themeValue);
        String m = Ui.themeMode(this);
        if (tv != null) tv.setText("light".equals(m) ? "浅色" : ("system".equals(m) ? "跟随系统" : "深色"));
    }

    private void showThemeDialog() {
        final List<String> modes = Arrays.asList("dark", "light", "system");
        final List<String> labels = Arrays.asList("深色", "浅色", "跟随系统");
        int sel = modes.indexOf(Ui.themeMode(this));
        if (sel < 0) sel = 0;
        OptionSheet.show(this, "界面主题", labels, sel, which -> {
            Ui.applyThemeMode(this, modes.get(which));
            refreshThemeValue();
        });
    }

    private void refreshQualityValue() {
        TextView tv = findViewById(R.id.qualityValue);
        int p = Sources.getQualityPref();
        if (tv != null) tv.setText(p == 0 ? "标准" : (p == 2 ? "无损优先" : "高品"));
    }

    private void showQualityDialog() {
        OptionSheet.show(this, "音质偏好（网易云 / 5Sing 生效）",
                Arrays.asList("标准（省流量）", "高品（推荐）", "无损优先"),
                Sources.getQualityPref(), which -> {
                    Sources.setQualityPref(which);
                    getSharedPreferences("yousheng", MODE_PRIVATE).edit()
                            .putInt("quality_pref", which).apply();
                    refreshQualityValue();
                    Toast.makeText(this, "已设置音质偏好，下一首起生效", Toast.LENGTH_SHORT).show();
                });
    }

    private void showDiagnostics() {
        final String text = Diagnostics.dump(this);
        String shown = text.length() > 4000 ? text.substring(0, 4000) + "\n…（已截断，分享可看全文）" : text;
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("诊断日志")
                .setMessage(shown.isEmpty() ? "暂无日志" : shown)
                .setPositiveButton("分享", (d, w) -> {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_SUBJECT, "由声诊断日志");
                    i.putExtra(Intent.EXTRA_TEXT, text);
                    startActivity(Intent.createChooser(i, "分享诊断日志"));
                })
                .setNeutralButton("清空", (d, w) -> {
                    Diagnostics.clear(this);
                    Toast.makeText(this, "诊断日志已清空", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void refreshColorValue() {
        TextView tv = findViewById(R.id.colorValue);
        if (tv != null) tv.setText(Ui.colorModeLabel(Ui.colorMode(this)));
    }

    private void showColorDialog() {
        final List<String> modes = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        modes.add("auto"); labels.add("跟随当前歌曲");
        modes.add("off"); labels.add("关闭（默认主题色）");
        for (Sources.SourceInfo s : Sources.SOURCES) {
            modes.add("fix:" + s.key);
            labels.add("固定 · " + s.name);
        }
        String cur = Ui.colorMode(this);
        int sel = modes.indexOf(cur);
        if (sel < 0) sel = 1;
        OptionSheet.show(this, "按音源变色", labels, sel, which -> {
            Ui.setColorMode(this, modes.get(which));
            refreshColorValue();
        });
    }

    private void showAccountDialog() {
        String[] names = {"网易云音乐", "哔哩哔哩", "QQ音乐", "酷狗音乐", "酷我音乐", "5sing"};
        String[] desc = {"同步歌单 / 我喜欢 / 听歌记录", "同步收藏夹 / 观看记录",
                "网页登录 · 仅文件导入", "同步账号歌单 / 曲目", "同步账号歌单 / 我喜欢的音乐", "网页登录 · 仅文件导入"};
        JSONObject ck = Store.cookies();
        List<OptionSheet.Item> items = new ArrayList<>();
        for (int i = 0; i < SYNC_SOURCES.length && i < names.length; i++) {
            boolean logged = !ck.optString(SYNC_SOURCES[i]).trim().isEmpty();
            items.add(new OptionSheet.Item(names[i], desc[i] + (logged ? " · 已保存凭据" : " · 未保存凭据"), R.drawable.ic_source));
        }
        items.add(new OptionSheet.Item("同步范围", "选择要同步的平台", R.drawable.ic_settings));
        items.add(new OptionSheet.Item("立即同步全部账号", "按当前登录态逐平台同步", R.drawable.ic_update));
        items.add(new OptionSheet.Item("打开同步中心", "详细状态、范围与写回操作", R.drawable.ic_nav_mine));
        items.add(new OptionSheet.Item("清除全部登录状态", "仅清除本机登录态与网页缓存", R.drawable.ic_settings, true));
        OptionSheet.showRich(this, "账号同步", null, items, -1, which -> {
            if (which < SYNC_SOURCES.length) {
                Intent i = new Intent(this, LoginActivity.class);
                i.putExtra(LoginActivity.EXTRA_SOURCE, SYNC_SOURCES[which]);
                startActivity(i);
            } else if (which == SYNC_SOURCES.length) {
                showSyncScopeDialog();
            } else if (which == SYNC_SOURCES.length + 1) {
                showSyncIntroDialog();
            } else if (which == SYNC_SOURCES.length + 2) {
                startActivity(new Intent(this, SyncCenterActivity.class));
            } else {
                SyncCenter.cancelSync();
                Store.setCookies(new JSONObject());
                Store.clearAllSyncState();
                LoginActivity.clearWebSession();
                Toast.makeText(this, "已清除登录状态与网页登录缓存", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void openAppDetails() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) {}
    }

    private void showBatteryHelpDialog() {
        List<OptionSheet.Item> items = new ArrayList<>();
        items.add(new OptionSheet.Item("电池优化设置", "允许由声在后台持续播放与下载", R.drawable.ic_update));
        items.add(new OptionSheet.Item("通知设置", "开启播放控制与下载进度通知", R.drawable.ic_clock));
        items.add(new OptionSheet.Item("应用详情", "安装未知应用、存储、通知等系统权限", R.drawable.ic_settings));
        items.add(new OptionSheet.Item("各品牌后台设置说明", "华为、OPPO、小米、vivo 的手动设置路径", R.drawable.ic_today));
        OptionSheet.showRich(this, "后台运行与电池优化", "系统可能限制后台播放与联网", items, -1, which -> {
            if (which == 0) {
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                } catch (Exception e) {
                    openAppDetails();
                }
            } else if (which == 1) {
                try {
                    if (android.os.Build.VERSION.SDK_INT >= 26) {
                        Intent i = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                        i.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
                        startActivity(i);
                    } else {
                        openAppDetails();
                    }
                } catch (Exception e) {
                    openAppDetails();
                }
            } else if (which == 2) {
                openAppDetails();
            } else {
                String man = String.valueOf(android.os.Build.MANUFACTURER).toLowerCase(java.util.Locale.ROOT);
                String tips;
                if (man.contains("huawei") || man.contains("honor")) {
                    tips = "华为 / 荣耀：设置 → 电池 → 更多电池设置 → 允许自启动/后台活动；手机管家 → 应用启动管理 → 由声设为手动管理并允许自启动、关联启动、后台活动。";
                } else if (man.contains("oppo") || man.contains("realme") || man.contains("oneplus")) {
                    tips = "OPPO / 一加 / 真我：设置 → 应用 → 自启动管理 → 允许由声；设置 → 电池 → 耗电保护 → 由声 → 允许后台运行；多任务卡片中锁定由声。";
                } else if (man.contains("xiaomi") || man.contains("redmi")) {
                    tips = "小米 / Redmi：设置 → 应用设置 → 应用管理 → 由声 → 省电策略 → 无限制；允许自启动；在多任务中锁定由声。";
                } else if (man.contains("vivo") || man.contains("iqoo")) {
                    tips = "vivo / iQOO：设置 → 电池 → 后台耗电管理 → 由声 → 允许后台高耗电；i管家 → 应用管理 → 自启动 → 允许由声。";
                } else {
                    tips = "进入系统设置的应用管理或电池设置，允许由声自启动、后台活动与联网；多任务界面中锁定由声可以减少被系统清理。";
                }
                new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle("后台设置说明")
                        .setMessage(tips + "\n\n应用内已按 Android 版本适配前台播放通知、通知权限和存储权限；系统级后台策略因厂商而异，需在系统设置中手动放行。")
                        .setPositiveButton("知道了", null)
                        .show();
            }
        });
    }

    private void showSyncScopeDialog() {
        final boolean[] checked = {
                Store.syncPlatformEnabled("netease"),
                Store.syncPlatformEnabled("bilibili"),
                Store.syncPlatformEnabled("kugou"),
                Store.syncPlatformEnabled("kuwo")};
        OptionSheet.showMulti(this, "同步范围", new String[]{
                "网易云：我喜欢 / 歌单 / 听歌记录",
                "哔哩哔哩：收藏夹 / 观看记录",
                "酷狗：账号歌单 / 可公开读取的曲目",
                "酷我：账号歌单 / 我喜欢的音乐"}, checked, arr -> {
            Store.setSyncPlatformEnabled("netease", arr[0]);
            Store.setSyncPlatformEnabled("bilibili", arr[1]);
            Store.setSyncPlatformEnabled("kugou", arr[2]);
            Store.setSyncPlatformEnabled("kuwo", arr[3]);
            Toast.makeText(this, "同步范围已保存", Toast.LENGTH_SHORT).show();
        });
    }

    private void showSyncIntroDialog() {
        long last = getSharedPreferences("yousheng", MODE_PRIVATE).getLong("last_sync_ms", 0);
        String lastText = last > 0
                ? new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(new java.util.Date(last))
                : "尚未同步";
        String scopes = "网易云：" + (Store.syncPlatformEnabled("netease") ? "开启" : "关闭")
                + " · 哔哩哔哩：" + (Store.syncPlatformEnabled("bilibili") ? "开启" : "关闭")
                + " · 酷狗：" + (Store.syncPlatformEnabled("kugou") ? "开启" : "关闭")
                + " · 酷我：" + (Store.syncPlatformEnabled("kuwo") ? "开启" : "关闭");
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("同步说明")
                .setMessage("只从云端拉取喜欢的歌曲、歌单和听歌/观看记录到本地。\n"
                        + "不会上传或删除云端的歌单与收藏；同步歌单中的本地改名、加歌和排序会保留。\n\n"
                        + "上次同步：" + lastText + "\n同步范围：" + scopes)
                .setPositiveButton("开始同步", (d, w) -> showSyncDialog())
                .setNegativeButton("取消", null)
                .show();
    }

    private void showSyncDialog() {
        final TextView msg = new TextView(this);
        msg.setPadding(48, 36, 48, 24);
        long lastSync = getSharedPreferences("yousheng", MODE_PRIVATE).getLong("last_sync_ms", 0);
        msg.setText(lastSync > 0
                ? "上次同步：" + new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                .format(new java.util.Date(lastSync)) + "\n正在准备同步…"
                : "正在准备同步…");
        final androidx.appcompat.app.AlertDialog dlg = new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("账号同步")
                .setView(msg)
                .setCancelable(false)
                .setNegativeButton("取消同步", (d, w) -> SyncCenter.cancelSync())
                .create();
        dlg.show();
        SyncCenter.syncAll(report -> runOnUiThread(() -> {
            if (dlg.isShowing()) dlg.dismiss();
            getSharedPreferences("yousheng", MODE_PRIVATE).edit()
                    .putLong("last_sync_ms", System.currentTimeMillis()).apply();
            Store.setLastSyncReport(report);
            Toast.makeText(this, report, Toast.LENGTH_LONG).show();
        }), text -> runOnUiThread(() -> {
            if (dlg.isShowing()) msg.setText(text);
        }));
    }

    private void showUpdateDialog() {
        List<String> items = Arrays.asList("检查更新", "高级 · 设置更新地址");
        OptionSheet.show(this, "检查更新", items, -1, which -> {
            if (which == 0) UpdateManager.check(this);
            else UpdateManager.promptUrl(this, true);
        });
    }

    private void showSourceDialog() {
        final String[] names = new String[Sources.SOURCES.size()];
        final boolean[] checked = new boolean[Sources.SOURCES.size()];
        List<String> enabled = Store.enabledSources();
        for (int i = 0; i < Sources.SOURCES.size(); i++) {
            names[i] = Sources.SOURCES.get(i).name;
            checked[i] = enabled.contains(Sources.SOURCES.get(i).key);
        }
        OptionSheet.showMulti(this, "音源设置", names, checked, arr -> {
            List<String> keys = new ArrayList<>();
            for (int i = 0; i < arr.length; i++) {
                if (arr[i]) keys.add(Sources.SOURCES.get(i).key);
            }
            Store.setEnabledSources(keys);
            Toast.makeText(this, "已启用 " + keys.size() + " 个源", Toast.LENGTH_SHORT).show();
        });
    }

    private void runSourceSpeedTest() {
        Toast.makeText(this, "正在测速…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final List<String> report = new ArrayList<>();
            for (Sources.SourceInfo s : Sources.SOURCES) {
                long t0 = System.currentTimeMillis();
                int count = -1;
                try { count = Sources.search(s.key, "热门", 1).size(); } catch (Exception ignored) {}
                long ms = System.currentTimeMillis() - t0;
                SourceHealth.record(getApplicationContext(), s.key, count > 0, ms);
                report.add(s.name + " · " + (count < 0 ? "不可用" : (count + " 首")) + " · " + ms + "ms");
            }
            report.add("— 历史健康统计 —");
            report.addAll(SourceHealth.summaryLines(getApplicationContext()));
            runOnUiThread(() -> OptionSheet.show(this, "音源测速结果", report, -1, which -> {}));
        }).start();
    }

    private void backupDialog() {
        List<String> items = Arrays.asList("导出备份到文件", "从备份文件恢复");
        OptionSheet.show(this, "备份与恢复", items, -1, which -> {
            final java.io.File dir = new java.io.File(getExternalFilesDir(null), "backup");
            if (!dir.exists()) dir.mkdirs();
            final java.io.File f = new java.io.File(dir, "yousheng_backup.json");
            if (which == 0) {
                try {
                    java.io.FileOutputStream out = new java.io.FileOutputStream(f);
                    out.write(Store.exportAll().getBytes("UTF-8"));
                    out.close();
                    Toast.makeText(this, "已备份到：" + f.getAbsolutePath(), Toast.LENGTH_LONG).show();
                } catch (Exception e) {
                    Toast.makeText(this, "备份失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            } else {
                if (!f.exists()) {
                    Toast.makeText(this, "没有找到备份文件：" + f.getAbsolutePath(), Toast.LENGTH_LONG).show();
                    return;
                }
                try {
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    java.io.FileInputStream in = new java.io.FileInputStream(f);
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    in.close();
                    String msg = Store.importAll(new String(bos.toByteArray(), "UTF-8"));
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                } catch (Exception e) {
                    Toast.makeText(this, "恢复失败", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }
}
