package com.yousheng.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Color;
import android.os.Bundle;
import android.os.IBinder;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/** 播放队列：点击播放、长按拖动排序、左滑移除、清空 */
public class QueueActivity extends AppCompatActivity implements MusicService.Listener {

    private MusicService service;
    private boolean bound = false;
    private RecyclerView list;
    private QueueAdapter adapter;
    private TextView empty, qTitle;

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            service = ((MusicService.LocalBinder) b).getService();
            service.addListener(QueueActivity.this);
            bound = true;
            refresh();
        }
        @Override public void onServiceDisconnected(ComponentName n) { bound = false; service = null; }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_queue);
        list = findViewById(R.id.qList);
        empty = findViewById(R.id.qEmpty);
        qTitle = findViewById(R.id.qTitle);

        findViewById(R.id.qBack).setOnClickListener(v -> finish());
        findViewById(R.id.qClear).setOnClickListener(v -> {
            if (service == null) return;
            new AlertDialog.Builder(this).setTitle("清空播放队列？")
                    .setPositiveButton("清空", (d, w) -> {
                        final MusicService svc = service;
                        if (svc == null) return;
                        final List<Track> backup = new ArrayList<>(svc.getQueue());
                        final int backupIndex = svc.getIndex();
                        svc.clearQueue();
                        refresh();
                        UndoBar.show(this, "已清空播放队列", () -> {
                            svc.setQueue(backup, backupIndex);
                            if (service == svc) refresh();
                        });
                    })
                    .setNegativeButton("取消", null).show();
        });

        adapter = new QueueAdapter();
        list.setLayoutManager(new LinearLayoutManager(this));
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
                final String title = backup.get(pos).title;
                svc.removeFromQueue(pos);
                refresh();
                UndoBar.show(QueueActivity.this, "已移出：" + title, () -> {
                    svc.setQueue(backup, backupIndex);
                    if (service == svc) refresh();
                });
            }
        });
        helper.attachToRecyclerView(list);

        adapter.setListener(pos -> {
            if (service != null) service.playAt(pos);
        });

        bindService(new Intent(this, MusicService.class), conn, Context.BIND_AUTO_CREATE);
    }

    private void refresh() {
        if (service == null) return;
        adapter.setData(service.getQueue(), service.getIndex());
        boolean isEmpty = service.getQueue().isEmpty();
        empty.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        list.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
        qTitle.setText("播放队列（" + service.getQueue().size() + "）");
    }

    @Override public void onTrackChanged(Track t) { runOnUiThread(this::refresh); }
    @Override public void onStateChanged() { runOnUiThread(this::refresh); }

    @Override protected void onDestroy() {
        if (service != null) service.removeListener(this);
        if (bound) { try { unbindService(conn); } catch (Exception ignored) {} bound = false; }
        super.onDestroy();
    }

    interface OnItemClick { void onClick(int pos); }

    static class QueueAdapter extends RecyclerView.Adapter<QueueAdapter.VH> {
        private List<Track> data = new ArrayList<>();
        private int current = -1;
        private OnItemClick listener;

        void setListener(OnItemClick l) { listener = l; }

        void setData(List<Track> q, int idx) {
            data = new ArrayList<>(q);
            current = idx;
            notifyDataSetChanged();
        }

        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_queue, parent, false);
            return new VH(v);
        }

        @Override public void onBindViewHolder(@NonNull VH h, int position) {
            Track t = data.get(position);
            h.idx.setText(String.valueOf(position + 1));
            h.name.setText(t.title);
            h.sub.setText(Ui.showSource(h.itemView.getContext()) ? (t.artist + " · " + Ui.sourceName(t.source)) : t.artist);
            boolean on = position == current;
            h.name.setTextColor((on ? Ui.color(h.itemView.getContext(), R.color.accent) : Ui.color(h.itemView.getContext(), R.color.text)));
            h.cur.setVisibility(on ? View.VISIBLE : View.GONE);
            h.itemView.setOnClickListener(v -> {
                int pos = h.getAdapterPosition();
                if (pos >= 0 && listener != null) listener.onClick(pos);
            });
        }

        @Override public int getItemCount() { return data.size(); }

        static class VH extends RecyclerView.ViewHolder {
            TextView idx, name, sub, cur;
            VH(@NonNull View v) {
                super(v);
                idx = v.findViewById(R.id.qIdx);
                name = v.findViewById(R.id.qName);
                sub = v.findViewById(R.id.qSub);
                cur = v.findViewById(R.id.qCur);
            }
        }
    }
}
