package com.yousheng.app;

import android.os.Bundle;
import androidx.appcompat.widget.SwitchCompat;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 同步中心：账号状态、上次同步、分平台开关、手动同步与退出。 */
public class SyncCenterActivity extends AppCompatActivity {

    private TextView status, last, hint, syncBtn;
    private SwitchCompat netease, bilibili;
    private boolean syncing = false;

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
        findViewById(R.id.scBack).setOnClickListener(v -> finish());

        netease.setChecked(Store.syncPlatformEnabled("netease"));
        bilibili.setChecked(Store.syncPlatformEnabled("bilibili"));
        netease.setOnCheckedChangeListener((b1, checked) -> Store.setSyncPlatformEnabled("netease", checked));
        bilibili.setOnCheckedChangeListener((b1, checked) -> Store.setSyncPlatformEnabled("bilibili", checked));

        syncBtn.setOnClickListener(v -> {
            if (syncing) {
                SyncCenter.cancelSync();
                hint.setText("正在取消同步，已完成的平台数据会保留…");
                return;
            }
            syncing = true;
            syncBtn.setText("取消同步");
            hint.setText("正在准备同步…");
            SyncCenter.syncAll(report -> runOnUiThread(() -> {
                syncing = false;
                syncBtn.setText("立即同步");
                getSharedPreferences("yousheng", MODE_PRIVATE).edit()
                        .putLong("last_sync_ms", System.currentTimeMillis()).apply();
                Store.setLastSyncReport(report);
                hint.setText(report);
                refresh();
                Toast.makeText(this, "同步结束", Toast.LENGTH_SHORT).show();
            }), text -> runOnUiThread(() -> {
                if (!isFinishing()) hint.setText(text);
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
                    Store.setCookies(new JSONObject());
                    LoginActivity.clearWebSession();
                    Toast.makeText(this, "已退出全部账号", Toast.LENGTH_SHORT).show();
                    refresh();
                })
                .setNegativeButton("取消", null).show());

        refresh();
    }

    private void refresh() {
        JSONObject ck = Store.cookies();
        boolean ne = !ck.optString("netease").trim().isEmpty();
        boolean bl = !ck.optString("bilibili").trim().isEmpty();
        String neNick = Store.syncNickname("netease");
        String blNick = Store.syncNickname("bilibili");
        status.setText("网易云同步：" + (Store.syncPlatformEnabled("netease") ? "开启" : "关闭")
                + " · 哔哩哔哩同步：" + (Store.syncPlatformEnabled("bilibili") ? "开启" : "关闭"));
        TextView names = findViewById(R.id.scNames);
        if (names != null) {
            names.setText("网易云：" + (ne ? "已登录" + (neNick.isEmpty() ? "" : "（" + neNick + "）") : "未登录")
                    + "\n哔哩哔哩：" + (bl ? "已登录" + (blNick.isEmpty() ? "" : "（" + blNick + "）") : "未登录"));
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
        if (!report.isEmpty()) hint.setText("最近同步结果：\n" + report);
        long t = getSharedPreferences("yousheng", MODE_PRIVATE).getLong("last_sync_ms", 0);
        last.setText("上次同步：" + (t > 0
                ? new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date(t))
                : "尚未同步"));
    }
}
