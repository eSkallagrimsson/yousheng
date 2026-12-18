package com.yousheng.app;

import android.content.Intent;
import android.os.Bundle;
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
            Store.clearSearchHistory();
            Toast.makeText(this, "已清除搜索历史", Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.rowBackup).setOnClickListener(v -> backupDialog());
        findViewById(R.id.rowDiagnostics).setOnClickListener(v -> showDiagnostics());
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
        String[] baseLabels = {
                "网易云音乐 · 同步歌单/我喜欢/听歌记录",
                "哔哩哔哩 · 同步收藏夹/观看记录",
                "QQ音乐 · 保存登录态",
                "酷狗音乐 · 保存登录态",
                "酷我音乐 · 保存登录态",
                "5sing · 保存登录态"};
        JSONObject ck = Store.cookies();
        List<String> items = new ArrayList<>();
        for (int i = 0; i < SYNC_SOURCES.length && i < baseLabels.length; i++) {
            items.add(baseLabels[i] + (ck.optString(SYNC_SOURCES[i]).trim().isEmpty() ? " · 未登录" : " · 已登录"));
        }
        items.add("同步范围（选择要同步的平台）");
        items.add("立即同步全部账号");
        items.add("打开同步中心");
        items.add("清除全部登录状态");
        OptionSheet.show(this, "账号同步", items, -1, which -> {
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
                Store.setCookies(new JSONObject());
                LoginActivity.clearWebSession();
                Toast.makeText(this, "已清除登录状态与网页登录缓存", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showSyncScopeDialog() {
        final boolean[] checked = {
                Store.syncPlatformEnabled("netease"),
                Store.syncPlatformEnabled("bilibili")};
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("同步范围")
                .setMultiChoiceItems(new String[]{
                        "网易云：我喜欢 / 歌单 / 听歌记录",
                        "哔哩哔哩：收藏夹 / 观看记录"}, checked,
                        (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("保存", (d, w) -> {
                    Store.setSyncPlatformEnabled("netease", checked[0]);
                    Store.setSyncPlatformEnabled("bilibili", checked[1]);
                    Toast.makeText(this, "同步范围已保存", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null).show();
    }

    private void showSyncIntroDialog() {
        long last = getSharedPreferences("yousheng", MODE_PRIVATE).getLong("last_sync_ms", 0);
        String lastText = last > 0
                ? new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(new java.util.Date(last))
                : "尚未同步";
        String scopes = "网易云：" + (Store.syncPlatformEnabled("netease") ? "开启" : "关闭")
                + " · 哔哩哔哩：" + (Store.syncPlatformEnabled("bilibili") ? "开启" : "关闭");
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
