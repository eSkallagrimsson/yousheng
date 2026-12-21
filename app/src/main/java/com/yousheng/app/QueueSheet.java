package com.yousheng.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

/** 从播放页唤起的播放队列底部面板。 */
public final class QueueSheet implements MusicService.Listener {
    private final Activity act;
    private final Dialog dialog;
    private final RecyclerView list;
    private final QueueActivity.QueueAdapter adapter;
    private final TextView empty, title;
    private final Handler undoHandler = new Handler(Looper.getMainLooper());
    private LinearLayout contentRoot;
    private TextView undoBanner;
    private MusicService service;
    private boolean bound;

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            service = ((MusicService.LocalBinder) b).getService();
            service.addListener(QueueSheet.this);
            bound = true;
            refresh();
        }
        @Override public void onServiceDisconnected(ComponentName n) {
            bound = false;
            service = null;
        }
    };

    private QueueSheet(Activity act) {
        this.act = act;
        dialog = new Dialog(act);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.activity_queue);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screen = act.getResources().getDisplayMetrics().heightPixels;
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, (int) (screen * 0.72f));
            w.setGravity(Gravity.BOTTOM);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.5f);
            w.setWindowAnimations(R.style.SheetAnim);
        }
        View root = dialog.findViewById(android.R.id.content);
        if (root instanceof View) {
            View content = ((android.view.ViewGroup) root).getChildAt(0);
            if (content != null) {
                content.setBackgroundResource(R.drawable.bg_sheet);
                if (content instanceof LinearLayout) contentRoot = (LinearLayout) content;
                SheetDrag.attach(dialog, content, dialog.findViewById(R.id.qTitle));
            }
        }
        list = dialog.findViewById(R.id.qList);
        empty = dialog.findViewById(R.id.qEmpty);
        title = dialog.findViewById(R.id.qTitle);
        View qb = dialog.findViewById(R.id.qBack);
        qb.setContentDescription("关闭播放队列");
        qb.setOnClickListener(v -> dialog.dismiss());
        dialog.findViewById(R.id.qClear).setOnClickListener(v -> {
            if (service == null) return;
            new AlertDialog.Builder(act).setTitle("清空播放队列？")
                    .setPositiveButton("清空", (d, ok) -> clearQueueWithUndo())
                    .setNegativeButton("取消", null).show();
        });
        adapter = new QueueActivity.QueueAdapter();
        list.setLayoutManager(new LinearLayoutManager(act));
        list.setAdapter(adapter);
        ItemTouchHelper helper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN, ItemTouchHelper.LEFT) {
            @Override public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh,
                                           @NonNull RecyclerView.ViewHolder target) {
                int from = vh.getAdapterPosition();
                int to = target.getAdapterPosition();
                if (from < 0 || to < 0 || service == null) return false;
                service.moveQueueItem(from, to);
                adapter.notifyItemMoved(from, to);
                return true;
            }
            @Override public void onSwiped(@NonNull RecyclerView.ViewHolder vh, int dir) {
                int pos = vh.getAdapterPosition();
                if (pos < 0 || service == null) return;
                final MusicService svc = service;
                final List<Track> backup = new ArrayList<>(svc.getQueue());
                if (pos >= backup.size()) return;
                final int backupIndex = svc.getIndex();
                final String removedTitle = backup.get(pos).title;
                svc.removeFromQueue(pos);
                refresh();
                showUndoBanner("已移出：" + removedTitle, () -> {
                    svc.setQueue(backup, backupIndex);
                    if (service == svc) refresh();
                });
            }
        });
        helper.attachToRecyclerView(list);
        adapter.setListener(pos -> { if (service != null) service.playAt(pos); });
        dialog.setOnDismissListener(d -> {
            clearUndoBanner();
            if (service != null) service.removeListener(QueueSheet.this);
            if (bound) {
                try { act.unbindService(conn); } catch (Exception ignored) {}
                bound = false;
            }
            service = null;
        });
        act.bindService(new Intent(act, MusicService.class), conn, Context.BIND_AUTO_CREATE);
    }

    public static QueueSheet show(Activity act) {
        if (act == null || act.isFinishing()) return null;
        QueueSheet sheet = new QueueSheet(act);
        sheet.dialog.show();
        return sheet;
    }

    public void dismiss() {
        if (dialog.isShowing()) dialog.dismiss();
    }

    public boolean isShowing() {
        return dialog.isShowing();
    }

    private void showUndoBanner(String message, final Runnable undo) {
        clearUndoBanner();
        if (contentRoot == null) return;
        undoBanner = new TextView(act);
        undoBanner.setText(message + "  ·  撤销");
        undoBanner.setContentDescription(message + "，点击撤销");
        undoBanner.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        undoBanner.setTextColor(Ui.color(act, R.color.accent));
        undoBanner.setTextSize(13);
        undoBanner.setGravity(Gravity.CENTER);
        undoBanner.setPadding(dp(12), dp(10), dp(12), dp(10));
        undoBanner.setBackgroundResource(R.drawable.bg_chip);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), dp(6), dp(4), dp(6));
        contentRoot.addView(undoBanner, lp);
        undoBanner.setOnClickListener(v -> {
            clearUndoBanner();
            undo.run();
        });
        undoHandler.postDelayed(this::clearUndoBanner, 5000);
    }

    private void clearUndoBanner() {
        undoHandler.removeCallbacksAndMessages(null);
        if (undoBanner != null) {
            ViewGroup parent = (ViewGroup) undoBanner.getParent();
            if (parent != null) parent.removeView(undoBanner);
            undoBanner = null;
        }
    }

    private int dp(float v) {
        return Math.round(act.getResources().getDisplayMetrics().density * v);
    }

    private void clearQueueWithUndo() {
        if (service == null) return;
        final MusicService svc = service;
        final List<Track> backup = new ArrayList<>(svc.getQueue());
        final int backupIndex = svc.getIndex();
        svc.clearQueue();
        refresh();
        dialog.dismiss();
        UndoBar.show(act, "已清空播放队列", () -> {
            svc.setQueue(backup, backupIndex);
            if (service == svc) refresh();
        });
    }

    private void refresh() {
        if (service == null || adapter == null) return;
        adapter.setData(service.getQueue(), service.getIndex());
        boolean isEmpty = service.getQueue().isEmpty();
        empty.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        list.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
        title.setText("播放队列（" + service.getQueue().size() + "）");
    }

    @Override public void onTrackChanged(Track t) { act.runOnUiThread(this::refresh); }
    @Override public void onStateChanged() { act.runOnUiThread(this::refresh); }
}
