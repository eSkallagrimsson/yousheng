package com.yousheng.app;

import android.content.Intent;
import android.os.Bundle;
import androidx.appcompat.widget.SwitchCompat;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 同步中心：账号状态、上次同步、分平台开关、手动同步与退出。 */
public class SyncCenterActivity extends AppCompatActivity {

    private TextView status, last, hint, syncBtn;
    private SwitchCompat netease, bilibili, kugou, kuwo;
    private boolean syncing = false;
    private int syncGeneration = 0;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store.prepare(this);
        setContentView(R.layout.activity_sync_center);
        Ui.applyReadableWidth(this, 720);
        status = findViewById(R.id.scStatus);
        last = findViewById(R.id.scLast);
        hint = findViewById(R.id.scHint);
        syncBtn = findViewById(R.id.scSync);
        netease = findViewById(R.id.scNetease);
        bilibili = findViewById(R.id.scBilibili);
        kugou = findViewById(R.id.scKugou);
        kuwo = findViewById(R.id.scKuwo);
        findViewById(R.id.scBack).setOnClickListener(v -> finish());
        View neteaseAvatar = findViewById(R.id.scAvatarNetease);
        if (neteaseAvatar != null) {
            neteaseAvatar.setContentDescription("登录网易云音乐");
            neteaseAvatar.setOnClickListener(v -> startActivity(
                    new Intent(this, LoginActivity.class).putExtra("source", "netease")));
        }
        View bilibiliAvatar = findViewById(R.id.scAvatarBilibili);
        if (bilibiliAvatar != null) {
            bilibiliAvatar.setContentDescription("登录哔哩哔哩");
            bilibiliAvatar.setOnClickListener(v -> startActivity(
                    new Intent(this, LoginActivity.class).putExtra("source", "bilibili")));
        }

        netease.setChecked(Store.syncPlatformEnabled("netease"));
        bilibili.setChecked(Store.syncPlatformEnabled("bilibili"));
        kugou.setChecked(Store.syncPlatformEnabled("kugou"));
        kuwo.setChecked(Store.syncPlatformEnabled("kuwo"));
        netease.setOnCheckedChangeListener((b1, checked) -> Store.setSyncPlatformEnabled("netease", checked));
        bilibili.setOnCheckedChangeListener((b1, checked) -> Store.setSyncPlatformEnabled("bilibili", checked));
        kugou.setOnCheckedChangeListener((b1, checked) -> Store.setSyncPlatformEnabled("kugou", checked));
        kuwo.setOnCheckedChangeListener((b1, checked) -> Store.setSyncPlatformEnabled("kuwo", checked));

        syncBtn.setOnClickListener(v -> {
            if (syncing) {
                SyncCenter.cancelSync();
                hint.setText("正在取消同步，已完成的平台数据会保留…");
                return;
            }
            syncing = true;
            final int generation = ++syncGeneration;
            syncBtn.setText("取消同步");
            hint.setText("正在准备同步…");
            SyncCenter.syncAll(report -> runOnUiThread(() -> {
                if (generation != syncGeneration) return;
                getSharedPreferences("yousheng", MODE_PRIVATE).edit()
                        .putLong("last_sync_ms", System.currentTimeMillis()).apply();
                Store.setLastSyncReport(report);
                if (isFinishing() || isDestroyed()) return;
                syncing = false;
                syncBtn.setText("立即同步");
                hint.setText(report);
                refresh();
                Toast.makeText(this, "同步结束", Toast.LENGTH_SHORT).show();
            }), text -> runOnUiThread(() -> {
                if (generation == syncGeneration && !isFinishing() && !isDestroyed()) hint.setText(text);
            }));
        });

        TextView pushLikes = findViewById(R.id.scPushLikes);
        if (pushLikes != null) {
            pushLikes.setOnClickListener(v -> {
                pushLikes.setEnabled(false);
                hint.setText("正在把本地收藏变化写回网易云…");
                new Thread(() -> {
                    final String report = SyncCenter.pushNeteaseLikes();
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        pushLikes.setEnabled(true);
                        hint.setText(report);
                        Toast.makeText(this, report, Toast.LENGTH_LONG).show();
                        refresh();
                    });
                }).start();
            });
        }
        findViewById(R.id.scLogout).setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("退出全部账号")
                .setMessage("将清除已保存的登录 Cookie 和网页登录缓存，本地收藏、歌单和下载不受影响。")
                .setPositiveButton("退出", (d, w) -> {
                    SyncCenter.cancelSync();
                    syncGeneration++;
                    syncing = false;
                    syncBtn.setText("立即同步");
                    Store.setCookies(new JSONObject());
                    Store.clearAllSyncState();
                    LoginActivity.clearWebSession();
                    Toast.makeText(this, "已退出全部账号", Toast.LENGTH_SHORT).show();
                    refresh();
                })
                .setNegativeButton("取消", null).show());

        refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!syncing) refresh();
    }

    private void showPlatformPicker() {
        final String[] ids = {"netease", "bilibili", "kugou", "kuwo", "qq", "fivesing"};
        final String[] labels = {"网易云音乐", "哔哩哔哩", "酷狗音乐", "酷我音乐", "QQ 音乐", "5sing"};
        JSONObject ck = Store.cookies();
        List<OptionSheet.Item> items = new ArrayList<>();
        for (int i = 0; i < ids.length; i++) {
            boolean saved = !ck.optString(ids[i]).trim().isEmpty();
            String sub = i >= 4 ? "网页登录 · 支持歌单文件导入" : "点击登录或更新凭据";
            items.add(new OptionSheet.Item(labels[i], (saved ? "凭据已保存 · " : "未登录 · ") + sub,
                    R.drawable.ic_nav_mine));
        }
        OptionSheet.showRich(this, "账号登录与凭据", "保存凭据后仍需平台确认有效性",
                items, -1, which -> startActivity(new Intent(this, LoginActivity.class)
                        .putExtra("source", ids[which])));
    }

    private void refresh() {
        JSONObject ck = Store.cookies();
        boolean ne = !ck.optString("netease").trim().isEmpty();
        boolean bl = !ck.optString("bilibili").trim().isEmpty();
        boolean kg = !ck.optString("kugou").trim().isEmpty();
        boolean kw = !ck.optString("kuwo").trim().isEmpty();
        String neNick = Store.syncNickname("netease");
        String blNick = Store.syncNickname("bilibili");
        String kgNick = Store.syncNickname("kugou");
        String kwNick = Store.syncNickname("kuwo");
        status.setText("网易云：" + (Store.syncPlatformEnabled("netease") ? "开启" : "关闭")
                + " · 哔哩哔哩：" + (Store.syncPlatformEnabled("bilibili") ? "开启" : "关闭")
                + " · 酷狗：" + (Store.syncPlatformEnabled("kugou") ? "开启" : "关闭")
                + " · 酷我：" + (Store.syncPlatformEnabled("kuwo") ? "开启" : "关闭"));
        TextView names = findViewById(R.id.scNames);
        if (names != null) {
            names.setContentDescription("账号登录与凭据管理");
            names.setOnClickListener(v -> showPlatformPicker());
            boolean qq = !ck.optString("qq").trim().isEmpty();
            boolean fs = !ck.optString("fivesing").trim().isEmpty();
            names.setText("网易云：" + (ne ? "已保存凭据" + (neNick.isEmpty() ? "" : "（" + neNick + "）") : "未保存凭据")
                    + "\n哔哩哔哩：" + (bl ? "已保存凭据" + (blNick.isEmpty() ? "" : "（" + blNick + "）") : "未保存凭据")
                    + "\n酷狗：" + (kg ? "已保存凭据" + (kgNick.isEmpty() ? "" : "（" + kgNick + "）") : "未保存凭据")
                    + "\n酷我：" + (kw ? "已保存凭据" + (kwNick.isEmpty() ? "" : "（" + kwNick + "）") : "未保存凭据")
                    + "\nQQ 音乐：" + (qq ? "已保存凭据 · 仅文件导入" : "未保存凭据 · 仅文件导入")
                    + "\n5sing：" + (fs ? "已保存凭据 · 仅文件导入" : "未保存凭据 · 仅文件导入"));
        }
        TextView na = findViewById(R.id.scAvatarNetease);
        TextView ba = findViewById(R.id.scAvatarBilibili);
        if (na != null) {
            na.setText(neNick.isEmpty() ? "网" : neNick.substring(0, 1));
            na.setAlpha(ne ? 1f : 0.4f);
        }
        if (ba != null) {
            ba.setText(blNick.isEmpty() ? "哔" : blNick.substring(0, 1));
            ba.setAlpha(bl ? 1f : 0.4f);
        }
        TextView log = findViewById(R.id.scLog);
        if (log != null) {
            String lg = Store.syncLog();
            log.setText(lg == null || lg.isEmpty() ? "最近同步日志会显示在这里" : lg);
        }
        String report = Store.lastSyncReport();
        if (!report.isEmpty()) {
            hint.setText("最近同步结果：\n" + report);
        } else if (!syncing) {
            hint.setText("只从云端拉取数据；同步歌单的改名、加歌、排序仅保存在本机。"
                    + "本地取消收藏不会被同步补回。");
        }
        long t = getSharedPreferences("yousheng", MODE_PRIVATE).getLong("last_sync_ms", 0);
        last.setText("上次同步：" + (t > 0
                ? new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date(t))
                : "尚未同步"));
    }
}
