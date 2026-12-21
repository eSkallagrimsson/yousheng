package com.yousheng.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 正式的“我的歌单”页面：歌单列表、歌单详情、播放全部、重命名、删除、移除歌曲、新建与导入。 */
public class PlaylistActivity extends AppCompatActivity {

    private RecyclerView recycler;
    private TextView title, hint, empty, action1, action2;

    private MusicService service;
    private boolean bound = false;

    private boolean detail = false;
    private boolean reorderMode = false;
    private int playlistId = -1;
    private String playlistName = "";
    private final List<Track> tracks = new ArrayList<>();

    private TrackAdapter trackAdapter;
    private PlaylistAdapter playlistAdapter;

    private static class PlItem {
        int id;
        String name;
        int count;
        String cover;
        String origin;
    }

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            service = ((MusicService.LocalBinder) b).getService();
            bound = true;
        }
        @Override public void onServiceDisconnected(ComponentName n) {
            bound = false;
            service = null;
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store.prepare(this);
        setContentView(R.layout.activity_playlists);
        Ui.applyReadableWidth(this, 720);
        recycler = findViewById(R.id.plRecycler);
        title = findViewById(R.id.plTitle);
        hint = findViewById(R.id.plHint);
        empty = findViewById(R.id.plEmpty);
        action1 = findViewById(R.id.plAction1);
        action2 = findViewById(R.id.plAction2);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        new androidx.recyclerview.widget.ItemTouchHelper(
                new androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback(
                        androidx.recyclerview.widget.ItemTouchHelper.UP
                                | androidx.recyclerview.widget.ItemTouchHelper.DOWN, 0) {
                    @Override public int getMovementFlags(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh) {
                        return (detail && reorderMode) ? makeMovementFlags(
                                androidx.recyclerview.widget.ItemTouchHelper.UP
                                        | androidx.recyclerview.widget.ItemTouchHelper.DOWN, 0)
                                : makeMovementFlags(0, 0);
                    }
                    @Override public boolean onMove(@NonNull RecyclerView rv,
                                                    @NonNull RecyclerView.ViewHolder a,
                                                    @NonNull RecyclerView.ViewHolder b) {
                        int from = a.getAdapterPosition(), to = b.getAdapterPosition();
                        if (from < 0 || to < 0) return false;
                        trackAdapter.moveItem(from, to);
                        return true;
                    }
                    @Override public void onSwiped(@NonNull RecyclerView.ViewHolder vh, int direction) {}
                    @Override public void clearView(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh) {
                        super.clearView(rv, vh);
                        if (detail && reorderMode) {
                            tracks.clear();
                            tracks.addAll(trackAdapter.getData());
                            Store.reorderPlaylist(playlistId, tracks);
                            hint.setText("顺序已保存，可继续长按拖动调整");
                        }
                    }
                }).attachToRecyclerView(recycler);

        trackAdapter = new TrackAdapter(new TrackAdapter.OnClick() {
            @Override public void onClick(Track t, int pos) {
                if (service == null) {
                    Toast.makeText(PlaylistActivity.this, "播放服务尚未就绪", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (tracks.isEmpty()) return;
                service.setQueue(new ArrayList<>(tracks), Math.max(0, Math.min(pos, tracks.size() - 1)));
            }
            @Override public void onLongClick(Track t, int pos) {
                if (reorderMode) return;
                showTrackMenu(t);
            }
        });
        playlistAdapter = new PlaylistAdapter(item -> openPlaylist(item));

        findViewById(R.id.plBack).setOnClickListener(v -> {
            if (detail) showListMode();
            else finish();
        });
        action1.setOnClickListener(v -> {
            if (detail) playAll();
            else promptCreate();
        });
        action2.setOnClickListener(v -> {
            if (detail) showPlaylistMenu();
            else promptImport();
        });

        bindService(new Intent(this, MusicService.class), conn, Context.BIND_AUTO_CREATE);
        showListMode();
    }

    private void showListMode() {
        detail = false;
        reorderMode = false;
        playlistId = -1;
        playlistName = "";
        title.setText("我的歌单");
        action1.setText("新建");
        action2.setText("导入");
        hint.setText("点击歌单查看 · 支持新建和导入网易云歌单");
        recycler.setAdapter(playlistAdapter);
        reloadPlaylists();
    }

    private void reloadPlaylists() {
        new Thread(() -> {
            final List<PlItem> items = new ArrayList<>();
            JSONArray all = Store.playlistSummaries();
            for (int i = 0; i < all.length(); i++) {
                JSONObject o = all.optJSONObject(i);
                if (o == null) continue;
                PlItem it = new PlItem();
                it.id = o.optInt("id");
                it.name = o.optString("name");
                it.count = o.optInt("count", 0);
                it.cover = Store.playlistCover(it.id);
                it.origin = Store.playlistOrigin(it.id);
                items.add(it);
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || detail) return;
                playlistAdapter.setItems(items);
                boolean isEmpty = items.isEmpty();
                empty.setText("还没有歌单，点这里新建，或导入网易云歌单");
                empty.setOnClickListener(v -> promptCreate());
                empty.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
                recycler.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
            });
        }).start();
    }

    private void openPlaylist(PlItem item) {
        detail = true;
        reorderMode = false;
        playlistId = item.id;
        playlistName = item.name;
        title.setText(playlistName);
        action1.setText("播放全部");
        action2.setText("更多");
        String origin = Store.playlistOrigin(playlistId);
        boolean synced = !origin.isEmpty() || item.name.startsWith("网易云·") || item.name.startsWith("B站·");
        hint.setText(synced
                ? "同步歌单：改名/加歌/排序仅保存在本机，不写回云端 · 长按可移除"
                : "点击歌曲播放 · 长按可移除");
        recycler.setAdapter(trackAdapter);
        reloadDetail();
    }

    private void reloadDetail() {
        final int pid = playlistId;
        new Thread(() -> {
            JSONArray a = Store.playlistItems(pid);
            final List<Track> fresh = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) fresh.add(Track.fromJson(a.optJSONObject(i)));
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !detail || pid != playlistId) return;
                tracks.clear();
                tracks.addAll(fresh);
                trackAdapter.setData(tracks);
                boolean isEmpty = tracks.isEmpty();
                empty.setText("这个歌单还没有歌曲\n点此去发现歌曲");
                empty.setOnClickListener(v -> {
                    Intent i = new Intent(this, MainActivity.class);
                    i.putExtra("open_page", "discover");
                    i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(i);
                });
                empty.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
                recycler.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
            });
        }).start();
    }

    private void playAll() {
        if (tracks.isEmpty()) {
            Toast.makeText(this, "歌单里还没有歌曲", Toast.LENGTH_SHORT).show();
            return;
        }
        if (service == null) {
            Toast.makeText(this, "播放服务尚未就绪", Toast.LENGTH_SHORT).show();
            return;
        }
        service.setQueue(new ArrayList<>(tracks), 0);
        Toast.makeText(this, "开始播放「" + playlistName + "」", Toast.LENGTH_SHORT).show();
    }

    private void showTrackMenu(Track t) {
        List<OptionSheet.Item> items = new ArrayList<>();
        items.add(new OptionSheet.Item("下一首播放", "插入到当前歌曲之后", R.drawable.ic_play));
        items.add(new OptionSheet.Item("从歌单中移除", "仅影响这个歌单，可撤销", R.drawable.ic_playlist, true));
        OptionSheet.showRich(this, t.title, t.artist, items, -1, which -> {
            if (which == 0) {
                if (service == null) {
                    Toast.makeText(this, "播放服务尚未就绪", Toast.LENGTH_SHORT).show();
                    return;
                }
                service.playNext(t);
                Toast.makeText(this, "下一首播放", Toast.LENGTH_SHORT).show();
            } else {
                Store.removeFromPlaylist(playlistId, t.key());
                reloadDetail();
                UndoBar.show(PlaylistActivity.this, "已从歌单移除", () -> {
                    Store.addToPlaylist(playlistId, t);
                    reloadDetail();
                });
            }
        });
    }

    private void showPlaylistMenu() {
        final String rk = Store.remoteKeyForPlaylist(playlistId);
        List<OptionSheet.Item> items = new ArrayList<>();
        items.add(new OptionSheet.Item("添加歌曲…", "搜索并多选添加到这个歌单", R.drawable.ic_search));
        items.add(new OptionSheet.Item("随机播放全部", "打乱顺序播放当前歌单", R.drawable.ic_shuffle));
        items.add(new OptionSheet.Item("批量移除…", "多选歌曲一次移除", R.drawable.ic_playlist));
        items.add(new OptionSheet.Item(reorderMode ? "完成顺序调整" : "调整顺序",
                "长按拖动歌曲保存新顺序", R.drawable.ic_playlist));
        items.add(new OptionSheet.Item("重命名歌单", "只修改本地显示名称", R.drawable.ic_settings));
        if (rk.startsWith("netease:") || rk.startsWith("bilibili:")) {
            items.add(new OptionSheet.Item("同步修改到云端…", "手动写回云端，排序仅本地", R.drawable.ic_update));
        }
        items.add(new OptionSheet.Item("删除歌单", "本机歌单与云端账号不受影响", R.drawable.ic_playlist, true));
        OptionSheet.showRich(this, playlistName, null, items, -1, which -> {
            if (which < 0 || which >= items.size()) return;
            String cmd = items.get(which).title;
            if (cmd.startsWith("添加歌曲")) promptAddTracks();
            else if (cmd.startsWith("随机播放")) playRandomAll();
            else if (cmd.startsWith("批量移除")) promptBatchRemove();
            else if (cmd.startsWith("调整顺序") || cmd.startsWith("完成顺序")) toggleReorderMode();
            else if (cmd.startsWith("重命名")) promptRename();
            else if (cmd.startsWith("同步修改")) confirmCloudPush();
            else confirmDelete();
        });
    }

    private void confirmCloudPush() {
        final String rk = Store.remoteKeyForPlaylist(playlistId);
        final boolean bili = rk.startsWith("bilibili:");
        new AlertDialog.Builder(this)
                .setTitle(bili ? "同步修改到 B 站" : "同步修改到网易云")
                .setMessage("将把改名、本地新增的" + (bili ? " B 站" : "网易云")
                        + "歌曲、本地移除的云端歌曲写回云端。\n\n排序与其他平台的歌曲只保留在本机。确认写回？")
                .setPositiveButton("写回云端", (d, w) -> {
                    hint.setText("正在写回云端…");
                    final List<Track> snapshot = new ArrayList<>(tracks);
                    final int id = playlistId;
                    final String name = playlistName;
                    new Thread(() -> {
                        final String report = bili
                                ? SyncCenter.pushBilibiliPlaylist(id, name, snapshot)
                                : SyncCenter.pushNeteasePlaylist(id, name, snapshot);
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            hint.setText(report);
                            Toast.makeText(this, report, Toast.LENGTH_LONG).show();
                        });
                    }).start();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void toggleReorderMode() {
        reorderMode = !reorderMode;
        if (reorderMode) {
            hint.setText("长按歌曲拖动调整顺序，完成后点「更多 → 完成顺序调整」");
            Toast.makeText(this, "已进入顺序调整：长按拖动", Toast.LENGTH_SHORT).show();
        } else {
            hint.setText("点击歌曲播放 · 长按可移除");
            Toast.makeText(this, "已退出顺序调整", Toast.LENGTH_SHORT).show();
        }
    }

    private void promptBatchRemove() {
        if (tracks.isEmpty()) {
            Toast.makeText(this, "歌单里还没有歌曲", Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] labels = new String[tracks.size()];
        for (int i = 0; i < tracks.size(); i++) labels[i] = tracks.get(i).title;
        final boolean[] checked = new boolean[tracks.size()];
        OptionSheet.showMulti(this, "批量移除歌曲", labels, checked, arr -> {
            List<Track> copy = new ArrayList<>(tracks);
            final List<Track> removedTracks = new ArrayList<>();
            for (int i = 0; i < copy.size(); i++) {
                if (arr[i]) {
                    Store.removeFromPlaylist(playlistId, copy.get(i).key());
                    removedTracks.add(copy.get(i));
                }
            }
            if (removedTracks.isEmpty()) return;
            Toast.makeText(this, "已移除 " + removedTracks.size() + " 首", Toast.LENGTH_SHORT).show();
            reloadDetail();
            final int pid = playlistId;
            UndoBar.show(this, "已移除 " + removedTracks.size() + " 首", () -> {
                for (Track tt : removedTracks) Store.addToPlaylist(pid, tt);
                reloadDetail();
            });
        });
    }

    private void promptAddTracks() {
        final EditText e = new EditText(this);
        e.setHint("输入歌名或歌手，联网搜索后添加到这个歌单");
        new AlertDialog.Builder(this).setTitle("添加歌曲").setView(e)
                .setPositiveButton("搜索", (d, w) -> {
                    String kw = e.getText().toString().trim();
                    if (kw.isEmpty()) return;
                    hint.setText("正在搜索可添加的歌曲…");
                    new Thread(() -> {
                        List<Track> res = Sources.searchAll(kw, Store.enabledSources(), 1);
                        runOnUiThread(() -> {
                            if (isFinishing()) return;
                            if (res == null || res.isEmpty()) {
                                hint.setText("没有找到可添加的歌曲");
                                Toast.makeText(this, "没有找到结果", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            showAddResults(res.size() > 15 ? res.subList(0, 15) : res);
                        });
                    }).start();
                })
                .setNegativeButton("取消", null).show();
    }

    private void showAddResults(List<Track> res) {
        final String[] labels = new String[res.size()];
        for (int i = 0; i < res.size(); i++) {
            Track t = res.get(i);
            labels[i] = t.title + " - " + t.artist + "（" + Ui.sourceName(t.source) + "）";
        }
        final boolean[] checked = new boolean[res.size()];
        OptionSheet.showMulti(this, "选择要添加的歌曲", labels, checked, arr -> {
            int added = 0;
            for (int i = 0; i < res.size(); i++) {
                if (arr[i] && Store.addToPlaylist(playlistId, res.get(i))) added++;
            }
            if (added == 0) return;
            hint.setText("已添加 " + added + " 首，长按歌曲可移除");
            Toast.makeText(this, "已添加 " + added + " 首", Toast.LENGTH_SHORT).show();
            reloadDetail();
        });
    }

    private void playRandomAll() {
        if (tracks.isEmpty()) {
            Toast.makeText(this, "歌单里还没有歌曲", Toast.LENGTH_SHORT).show();
            return;
        }
        if (service == null) {
            Toast.makeText(this, "播放服务尚未就绪", Toast.LENGTH_SHORT).show();
            return;
        }
        List<Track> copy = new ArrayList<>(tracks);
        java.util.Collections.shuffle(copy);
        service.setQueue(copy, 0);
        Toast.makeText(this, "已随机播放全部 " + copy.size() + " 首", Toast.LENGTH_SHORT).show();
    }

    private void promptCreate() {
        EditText e = new EditText(this);
        e.setHint("歌单名称");
        new AlertDialog.Builder(this).setTitle("新建歌单").setView(e)
                .setPositiveButton("创建", (d, w) -> {
                    String name = e.getText().toString().trim();
                    if (name.isEmpty()) return;
                    Store.createPlaylist(name);
                    reloadPlaylists();
                    Toast.makeText(this, "已创建歌单", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null).show();
    }

    private void promptRename() {
        EditText e = new EditText(this);
        e.setText(playlistName);
        new AlertDialog.Builder(this).setTitle("重命名歌单").setView(e)
                .setPositiveButton("保存", (d, w) -> {
                    String name = e.getText().toString().trim();
                    if (name.isEmpty()) return;
                    Store.renamePlaylist(playlistId, name);
                    playlistName = name;
                    title.setText(name);
                    Toast.makeText(this, "已重命名", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null).show();
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this).setTitle("删除歌单？")
                .setMessage("将删除「" + playlistName + "」，收藏和下载记录不受影响。")
                .setPositiveButton("删除", (d, w) -> {
                    final String removedName = playlistName;
                    final List<Track> backup = new ArrayList<>(tracks);
                    Store.deletePlaylist(playlistId);
                    showListMode();
                    UndoBar.show(this, "已删除歌单「" + removedName + "」", () -> {
                        int restored = Store.createPlaylist(removedName);
                        if (restored >= 0) {
                            for (Track t : backup) Store.addToPlaylist(restored, t);
                        }
                        showListMode();
                    });
                })
                .setNegativeButton("取消", null).show();
    }

    private void promptImport() {
        EditText e = new EditText(this);
        e.setHint("粘贴网易云歌单链接或歌单 ID");
        new AlertDialog.Builder(this).setTitle("导入网易云歌单").setView(e)
                .setPositiveButton("导入", (d, w) -> {
                    String text = e.getText().toString().trim();
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{3,})").matcher(text);
                    if (!m.find()) {
                        Toast.makeText(this, "没有识别到歌单 ID", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    final String plId = m.group(1);
                    hint.setText("正在导入歌单 " + plId + "…");
                    new Thread(() -> {
                        try {
                            List<Track> list = Sources.importNeteasePlaylist(plId);
                            if (list.isEmpty()) {
                                runOnUiThread(() -> {
                                    if (isFinishing()) return;
                                    hint.setText("歌单为空或解析失败");
                                    Toast.makeText(this, "歌单为空或解析失败", Toast.LENGTH_SHORT).show();
                                });
                                return;
                            }
                            int n = Store.upsertPlaylist("网易云歌单 " + plId, list);
                            runOnUiThread(() -> {
                                if (isFinishing()) return;
                                hint.setText("点击歌单查看 · 支持新建和导入网易云歌单");
                                String msg = n >= 200 ? "已导入前 200 首（单次最多 200 首）" : "已导入 " + n + " 首";
                                Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                                showListMode();
                            });
                        } catch (Exception ex) {
                            runOnUiThread(() -> {
                                if (isFinishing()) return;
                                hint.setText("导入失败，请检查链接和网络");
                                Toast.makeText(this, "导入失败：" + ex.getMessage(), Toast.LENGTH_SHORT).show();
                            });
                        }
                    }).start();
                })
                .setNegativeButton("取消", null).show();
    }

    @Override public void onBackPressed() {
        if (detail) { showListMode(); return; }
        super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (bound) { try { unbindService(conn); } catch (Exception ignored) {} bound = false; }
        super.onDestroy();
    }

    private interface OnPickItem { void onPick(PlItem item); }

    private static class PlaylistAdapter extends RecyclerView.Adapter<PlaylistAdapter.VH> {
        private final List<PlItem> items = new ArrayList<>();
        private final OnPickItem listener;

        PlaylistAdapter(OnPickItem l) { listener = l; }

        void setItems(List<PlItem> list) {
            items.clear();
            if (list != null) items.addAll(list);
            notifyDataSetChanged();
        }

        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_playlist, parent, false);
            return new VH(v);
        }

        @Override public void onBindViewHolder(@NonNull VH h, int position) {
            PlItem it = items.get(position);
            h.name.setText(it.name);
            String origin = it.origin == null ? "" : it.origin;
            if (origin.isEmpty() && it.name.startsWith("网易云·")) origin = "网易云";
            if (origin.isEmpty() && it.name.startsWith("B站·")) origin = "哔哩哔哩";
            h.count.setText(origin.isEmpty()
                    ? "本地歌单 · " + it.count + " 首 · 可编辑"
                    : origin + " 同步 · " + it.count + " 首 · 可编辑");
            h.itemView.setContentDescription(it.name + "，" + h.count.getText());
            if (it.cover != null && !it.cover.isEmpty()) {
                h.cover.setPadding(0, 0, 0, 0);
                h.cover.setColorFilter(null);
                CoverLoader.load(h.cover, it.cover);
            } else {
                int pad = Math.round(13 * h.itemView.getResources().getDisplayMetrics().density);
                h.cover.setPadding(pad, pad, pad, pad);
                h.cover.setImageResource(R.drawable.ic_playlist);
                h.cover.setColorFilter(androidx.core.content.ContextCompat.getColor(
                        h.itemView.getContext(), R.color.text));
            }
            h.itemView.setOnClickListener(v -> {
                int pos = h.getAdapterPosition();
                if (pos >= 0 && pos < items.size()) listener.onPick(items.get(pos));
            });
        }

        @Override public int getItemCount() { return items.size(); }

        static class VH extends RecyclerView.ViewHolder {
            TextView name, count;
            android.widget.ImageView cover;
            VH(@NonNull View v) {
                super(v);
                name = v.findViewById(R.id.plRowName);
                count = v.findViewById(R.id.plRowCount);
                cover = v.findViewById(R.id.plRowCover);
            }
        }
    }
}
