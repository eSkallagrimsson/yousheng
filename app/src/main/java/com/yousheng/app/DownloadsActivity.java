package com.yousheng.app;

import android.content.ContentUris;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 下载管理：后台任务进度/重试/取消 + 可播放、可删除的已下载歌曲。 */
public class DownloadsActivity extends AppCompatActivity {

    private LinearLayout container;
    private TextView hint;
    private List<WorkInfo> jobs = new ArrayList<>();
    private int renderSeq = 0;

    private static class LocalMedia {
        Uri uri;
        long size;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store.prepare(this);
        setContentView(R.layout.activity_downloads);
        Ui.applyReadableWidth(this, 720);
        container = findViewById(R.id.dlContainer);
        hint = findViewById(R.id.dlHint);

        findViewById(R.id.dlBack).setOnClickListener(v -> finish());
        findViewById(R.id.dlRefresh).setOnClickListener(v -> {
            render();
            Toast.makeText(this, "已刷新", Toast.LENGTH_SHORT).show();
        });

        WorkManager.getInstance(this)
                .getWorkInfosByTagLiveData(Downloader.TAG)
                .observe(this, infos -> {
                    jobs = infos == null ? new ArrayList<>() : infos;
                    render();
                });
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        if (container == null) return;
        final int seq = ++renderSeq;
        final List<WorkInfo> active = new ArrayList<>();
        for (WorkInfo w : jobs) {
            if (w.getState() == WorkInfo.State.SUCCEEDED
                    || w.getState() == WorkInfo.State.CANCELLED) continue;
            active.add(w);
        }
        final JSONArray saved = Store.downloads();
        stopDownloadSkeleton();
        container.removeAllViews();
        hint.setText("下载在后台进行，退出应用后也会继续"
                + (active.isEmpty() ? "" : " · 进行中/等待中 " + active.size() + " 个")
                + (saved.length() > 0 ? " · 正在读取本地文件信息…" : ""));
        if (!active.isEmpty()) {
            addSection("后台任务");
            for (WorkInfo w : active) addJobRow(w);
        }
        if (saved.length() == 0) {
            renderUi(active, saved, new ArrayList<>(), 0);
            return;
        }
        addSection("已下载歌曲（" + saved.length() + "）");
        addDownloadSkeleton();
        new Thread(() -> {
            final List<LocalMedia> metas = new ArrayList<>();
            long total = 0;
            for (int i = 0; i < saved.length(); i++) {
                JSONObject o = saved.optJSONObject(i);
                LocalMedia lm = o == null ? null : findLocal(o.optString("savedPath"));
                metas.add(lm);
                if (lm != null && lm.size > 0) total += lm.size;
            }
            final long totalBytes = total;
            runOnUiThread(() -> {
                if (seq != renderSeq || isFinishing() || isDestroyed()) return;
                renderUi(active, saved, metas, totalBytes);
            });
        }).start();
    }

    @Override protected void onDestroy() {
        stopDownloadSkeleton();
        super.onDestroy();
    }

    private android.animation.ObjectAnimator downloadSkeletonAnim;

    private void addDownloadSkeleton() {
        for (int i = 0; i < 3; i++) {
            View row = getLayoutInflater().inflate(R.layout.item_skeleton_row, container, false);
            container.addView(row);
        }
        downloadSkeletonAnim = android.animation.ObjectAnimator.ofFloat(container, "alpha", 0.45f, 1f);
        downloadSkeletonAnim.setDuration(700);
        downloadSkeletonAnim.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        downloadSkeletonAnim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        downloadSkeletonAnim.start();
    }

    private void stopDownloadSkeleton() {
        if (downloadSkeletonAnim != null) {
            downloadSkeletonAnim.cancel();
            downloadSkeletonAnim = null;
        }
        if (container != null) container.setAlpha(1f);
    }

    private void renderUi(List<WorkInfo> active, JSONArray saved, List<LocalMedia> metas, long totalBytes) {
        stopDownloadSkeleton();
        container.removeAllViews();
        hint.setText("下载在后台进行，退出应用后也会继续"
                + (active.isEmpty() ? "" : " · 进行中/等待中 " + active.size() + " 个")
                + (totalBytes > 0 ? " · 已占用 " + formatSize(totalBytes) : ""));
        if (!active.isEmpty()) {
            addSection("后台任务");
            for (WorkInfo w : active) addJobRow(w);
        }
        final List<Track> paused = Downloader.pausedTracks(this);
        if (!paused.isEmpty()) {
            addSection("已暂停（" + paused.size() + "）");
            for (final Track pt : paused) {
                addActionRow(pt.title, pt.artist + " · 已暂停，继续时重新加入下载队列", "继续", v -> {
                    Downloader.unpause(this, pt);
                    Downloader.enqueue(this, pt);
                    Toast.makeText(this, "已重新加入下载队列", Toast.LENGTH_SHORT).show();
                    render();
                }, -1);
            }
        }
        if (saved.length() > 0) {
            addSection("已下载歌曲（" + saved.length() + "）");
            for (int i = saved.length() - 1; i >= 0; i--) {
                JSONObject o = saved.optJSONObject(i);
                if (o == null) continue;
                LocalMedia lm = i < metas.size() ? metas.get(i) : null;
                addSavedRow(Track.fromJson(o), o.optString("savedPath"), lm);
            }
        } else if (active.isEmpty() && paused.isEmpty()) {
            LinearLayout card = card();
            TextView tv = new TextView(this);
            tv.setText("还没有下载任务");
            tv.setTextColor(Ui.color(this, R.color.text));
            tv.setTextSize(15);
            tv.setGravity(Gravity.CENTER);
            card.addView(tv);
            TextView tip = new TextView(this);
            tip.setText("在歌曲上长按选择「下载到本地」，或在播放页顶部点击下载按钮");
            tip.setTextColor(Ui.color(this, R.color.text_dim));
            tip.setTextSize(12);
            tip.setGravity(Gravity.CENTER);
            tip.setPadding(0, dp(8), 0, dp(8));
            card.addView(tip);
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.CENTER);
            TextView go = actionText("去发现歌曲");
            go.setOnClickListener(v -> {
                Intent i = new Intent(this, MainActivity.class);
                i.putExtra("open_page", "discover");
                i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(i);
                finish();
            });
            actions.addView(go);
            card.addView(actions);
            container.addView(card);
        }
    }

    private void addJobRow(WorkInfo w) {
        Track t = Downloader.trackForWork(this, w);
        String title = t == null ? "下载任务" : t.title;
        String artist = t == null ? "" : (t.artist == null ? "" : t.artist);
        int percent = w.getProgress().getInt(Downloader.KEY_PERCENT, 0);
        String state;
        int bar = -1;
        if (w.getState() == WorkInfo.State.ENQUEUED) {
            int tries = w.getRunAttemptCount();
            state = tries > 0 ? "等待重试（已尝试 " + tries + " 次）" : "排队中（等待网络）";
        } else if (w.getState() == WorkInfo.State.BLOCKED) state = "等待前置任务";
        else if (w.getState() == WorkInfo.State.RUNNING) {
            state = "下载中 " + percent + "%";
            bar = percent;
        } else if (w.getState() == WorkInfo.State.FAILED) {
            String err = w.getOutputData().getString(Downloader.KEY_ERROR);
            state = "失败：" + (err == null || err.isEmpty() ? "下载失败" : err);
        } else {
            state = w.getState().toString();
        }
        final Track ft = t;
        boolean running = w.getState() == WorkInfo.State.RUNNING
                || w.getState() == WorkInfo.State.ENQUEUED
                || w.getState() == WorkInfo.State.BLOCKED;
        String action = running ? "取消" : "重试";
        View.OnClickListener listener = v -> {
            if (running) {
                WorkManager.getInstance(this).cancelWorkById(w.getId());
                Toast.makeText(this, "已取消下载", Toast.LENGTH_SHORT).show();
            } else if (ft != null) {
                Downloader.retry(this, ft);
                Toast.makeText(this, "已重新加入下载队列", Toast.LENGTH_SHORT).show();
            }
        };
        if (running && ft != null) {
            addActionRow(title, artist + " · " + state, "暂停", v -> {
                Downloader.pause(this, ft);
                WorkManager.getInstance(this).cancelWorkById(w.getId());
                Toast.makeText(this, "已暂停，可在“已暂停”中继续", Toast.LENGTH_SHORT).show();
            }, action, listener, bar);
        } else {
            addActionRow(title, artist + " · " + state, action, listener, bar);
        }
    }

    private void addSavedRow(final Track t, final String path, final LocalMedia lm) {
        String sub = t.artist + " · " + (lm != null && lm.size > 0 ? formatSize(lm.size) : "大小未知")
                + (lm == null || lm.uri == null ? " · 本地文件未找到" : "");
        LinearLayout card = card();
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        ImageView cover = new ImageView(this);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(48), dp(48));
        clp.rightMargin = dp(12);
        cover.setLayoutParams(clp);
        cover.setBackgroundResource(R.drawable.bg_cover);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setContentDescription("歌曲封面");
        CoverLoader.load(cover, t);
        top.addView(cover);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView tvTitle = new TextView(this);
        tvTitle.setText(t.title == null ? "" : t.title);
        tvTitle.setTextColor(Ui.color(this, R.color.text));
        tvTitle.setTextSize(14.5f);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(tvTitle);
        TextView tvSub = new TextView(this);
        tvSub.setText(sub);
        tvSub.setTextColor(Ui.color(this, R.color.text_dim));
        tvSub.setTextSize(11.5f);
        tvSub.setPadding(0, dp(3), 0, 0);
        tvSub.setSingleLine(true);
        tvSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(tvSub);
        top.addView(col);
        card.addView(top);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, dp(6), 0, 0);
        TextView info = actionText("文件位置");
        info.setOnClickListener(v -> new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("文件位置")
                .setMessage((path == null ? "" : path)
                        + "\n\n" + (lm != null && lm.uri != null ? "本地文件可播放" : "本地文件未找到"))
                .setPositiveButton("关闭", null).show());
        actions.addView(info);
        TextView open = actionText("打开播放");
        open.setOnClickListener(v -> openLocal(t, lm));
        actions.addView(open);
        TextView remove = actionText("删除");
        remove.setOnClickListener(v -> confirmDelete(t, path, lm));
        actions.addView(remove);
        card.addView(actions);
        container.addView(card);
    }

    private void openLocal(Track t, LocalMedia lm) {
        if (lm == null || lm.uri == null) {
            Toast.makeText(this, "本地文件未找到，可重新下载", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(lm.uri, "audio/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "选择播放器"));
        } catch (Exception e) {
            Toast.makeText(this, "没有可用的播放器", Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmDelete(final Track t, final String path, final LocalMedia lm) {
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("删除下载")
                .setMessage("将删除《" + t.title + "》的本地文件和下载记录。")
                .setPositiveButton("删除", (d, w) -> {
                    Thread job = new Thread(() -> {
                        boolean fileGone = false;
                        try {
                            if (lm != null && lm.uri != null) {
                                fileGone = getContentResolver().delete(lm.uri, null, null) > 0;
                            } else if (path != null && path.startsWith("/")) {
                                File f = new File(path);
                                fileGone = !f.exists() || f.delete();
                            }
                        } catch (Exception ignored) {}
                        Store.deleteDownload(path);
                        final boolean fg = fileGone;
                        runOnUiThread(() -> {
                            Toast.makeText(this, fg ? "已删除本地文件和记录" : "已移除下载记录",
                                    Toast.LENGTH_SHORT).show();
                            render();
                        });
                    });
                    confirmUndoDelete(job);
                })
                .setNegativeButton("取消", null).show();
    }

    private void confirmUndoDelete(final Thread job) {
        final androidx.appcompat.app.AlertDialog box = new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("即将删除下载")
                .setMessage("8 秒内可以撤销。到期后将删除本地文件和下载记录。")
                .setNegativeButton("撤销", null)
                .setPositiveButton("立即删除", (d, w) -> job.start())
                .create();
        final android.os.CountDownTimer[] timer = new android.os.CountDownTimer[1];
        final boolean[] started = {false};
        box.setOnShowListener(d -> {
            timer[0] = new android.os.CountDownTimer(8000, 1000) {
                @Override public void onTick(long millisUntilFinished) {
                    if (isDestroyed() || isFinishing() || !box.isShowing()) {
                        cancel();
                        try { box.dismiss(); } catch (Exception ignored) {}
                        return;
                    }
                    box.setMessage("将在 " + Math.max(1, (millisUntilFinished + 999) / 1000)
                            + " 秒后删除本地文件和下载记录。");
                }
                @Override public void onFinish() {
                    if (isDestroyed() || isFinishing() || !box.isShowing()) return;
                    if (!started[0]) { started[0] = true; job.start(); }
                    try { box.dismiss(); } catch (Exception ignored) {}
                }
            }.start();
        });
        box.setOnDismissListener(d -> {
            if (timer[0] != null) timer[0].cancel();
        });
        box.show();
    }

    private void addSection(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Ui.color(this, R.color.text_dim));
        tv.setTextSize(12);
        tv.setPadding(0, dp(16), 0, dp(6));
        container.addView(tv);
    }

    private void addActionRow(String title, String sub, String actionText, View.OnClickListener action, int progress) {
        addActionRow(title, sub, actionText, action, null, null, progress);
    }

    private void addActionRow(String title, String sub, String actionText, View.OnClickListener action,
                              String action2Text, View.OnClickListener action2, int progress) {
        LinearLayout card = card();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView tvTitle = new TextView(this);
        tvTitle.setText(title == null ? "" : title);
        tvTitle.setTextColor(Ui.color(this, R.color.text));
        tvTitle.setTextSize(14.5f);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(tvTitle);
        TextView tvSub = new TextView(this);
        tvSub.setText(sub == null ? "" : sub);
        tvSub.setTextColor(Ui.color(this, R.color.text_dim));
        tvSub.setTextSize(11.5f);
        tvSub.setPadding(0, dp(3), 0, 0);
        col.addView(tvSub);
        row.addView(col);

        TextView tvAction = actionText(actionText);
        tvAction.setOnClickListener(action);
        row.addView(tvAction);
        if (action2 != null) {
            TextView tvAction2 = actionText(action2Text);
            tvAction2.setOnClickListener(action2);
            row.addView(tvAction2);
        }
        card.addView(row);

        if (progress >= 0) {
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100);
            pb.setProgress(Math.max(0, Math.min(100, progress)));
            pb.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.accentForCurrent(this)));
            pb.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    Ui.color(this, R.color.line)));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(4));
            plp.topMargin = dp(8);
            pb.setLayoutParams(plp);
            card.addView(pb);
        }
        container.addView(card);
    }

    private TextView actionText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Ui.color(this, R.color.accent));
        tv.setTextSize(13);
        tv.setPadding(dp(12), dp(8), dp(4), dp(8));
        tv.setBackgroundResource(R.drawable.bg_chip);
        return tv;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        card.setLayoutParams(lp);
        return card;
    }

    private LocalMedia findLocal(String path) {
        if (path == null || path.isEmpty()) return null;
        LocalMedia m = new LocalMedia();
        try {
            if (Build.VERSION.SDK_INT >= 29 && path.startsWith("Music/由声/")) {
                String name = path.substring("Music/由声/".length());
                String rel = Environment.DIRECTORY_MUSIC + "/由声/";
                try (Cursor c = getContentResolver().query(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        new String[]{MediaStore.Audio.Media._ID, MediaStore.Audio.Media.SIZE},
                        MediaStore.Audio.Media.RELATIVE_PATH + "=? AND "
                                + MediaStore.Audio.Media.DISPLAY_NAME + "=?",
                        new String[]{rel, name}, null)) {
                    if (c != null && c.moveToFirst()) {
                        m.uri = ContentUris.withAppendedId(
                                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0));
                        m.size = c.getLong(1);
                    }
                }
            } else if (path.startsWith("/")) {
                File f = new File(path);
                if (f.exists()) m.size = f.length();
                try (Cursor c = getContentResolver().query(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        new String[]{MediaStore.Audio.Media._ID, MediaStore.Audio.Media.SIZE},
                        MediaStore.Audio.Media.DATA + "=?", new String[]{path}, null)) {
                    if (c != null && c.moveToFirst()) {
                        m.uri = ContentUris.withAppendedId(
                                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0));
                        if (m.size <= 0) m.size = c.getLong(1);
                    }
                }
            }
        } catch (Exception ignored) {}
        return (m.uri != null || m.size > 0) ? m : null;
    }

    private String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    private int dp(int v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }
}
