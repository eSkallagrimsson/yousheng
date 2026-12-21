package com.yousheng.app;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class TrackAdapter extends RecyclerView.Adapter<TrackAdapter.VH> {

    public interface OnClick {
        void onClick(Track t, int pos);
        void onLongClick(Track t, int pos);
        default void onMore(Track t, int pos) { onLongClick(t, pos); }
    }

    private final List<Track> data = new ArrayList<>();
    private final OnClick onClick;
    private long lastClickTime = 0;

    public TrackAdapter(OnClick click) { this.onClick = click; }

    public void setData(List<Track> list) {
        data.clear();
        if (list != null) data.addAll(list);
        notifyDataSetChanged();
    }

    public List<Track> getData() { return data; }

    /** 拖动排序时同步内部数据顺序。 */
    public void moveItem(int from, int to) {
        if (from < 0 || to < 0 || from >= data.size() || to >= data.size() || from == to) return;
        if (from < to) {
            for (int i = from; i < to; i++) java.util.Collections.swap(data, i, i + 1);
        } else {
            for (int i = from; i > to; i--) java.util.Collections.swap(data, i, i - 1);
        }
        notifyItemMoved(from, to);
    }

    /** 追加一页结果（用于分页加载） */
    public void addData(List<Track> list) {
        if (list == null || list.isEmpty()) return;
        int start = data.size();
        data.addAll(list);
        notifyItemRangeInserted(start, list.size());
    }

    @NonNull @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_track, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Track t = data.get(position);
        h.title.setText(t.title);
        h.artist.setText(t.artist.isEmpty() ? "未知歌手" : t.artist);
        Entitlement.annotate(h.artist, t);
        h.dur.setText(fmt(t.duration));
        String entLabel = Entitlement.label(t);
        h.itemView.setContentDescription(t.title + "，" + (t.artist.isEmpty() ? "未知歌手" : t.artist)
                + (entLabel.isEmpty() ? "" : "，" + entLabel));
        boolean showSrc = Ui.showSource(h.itemView.getContext());
        if (showSrc) {
            h.source.setVisibility(View.VISIBLE);
            h.source.setText(Ui.sourceName(t.source));
            h.source.setTextColor(Ui.colorBySource(h.itemView.getContext())
                    ? Ui.accentForSource(t.source) : Ui.DEFAULT_ACCENT);
        } else {
            h.source.setVisibility(View.GONE);
        }
        CoverLoader.load(h.cover, t);
        h.itemView.setOnClickListener(v -> {
            long now = System.currentTimeMillis();
            if (now - lastClickTime < 250) return;   // 防双击
            lastClickTime = now;
            onClick.onClick(t, position);
        });
        h.itemView.setOnLongClickListener(v -> {
            onClick.onLongClick(t, position);
            return true;
        });
        if (h.more != null) {
            h.more.setOnClickListener(v -> {
                int pos = h.getAdapterPosition();
                if (pos >= 0 && pos < data.size()) onClick.onMore(data.get(pos), pos);
            });
        }
    }

    @Override public int getItemCount() { return data.size(); }

    private static String fmt(int sec) {
        if (sec <= 0) return "";
        return String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60);
    }

    static class VH extends RecyclerView.ViewHolder {
        TextView title, artist, dur, source, more;
        android.widget.ImageView cover;
        VH(@NonNull View v) {
            super(v);
            title = v.findViewById(R.id.tTitle);
            artist = v.findViewById(R.id.tArtist);
            dur = v.findViewById(R.id.tDur);
            source = v.findViewById(R.id.tSource);
            more = v.findViewById(R.id.tMore);
            cover = v.findViewById(R.id.tCover);
        }
    }
}
