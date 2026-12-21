package com.yousheng.app;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity implements MusicService.Listener {

    private EditText searchInput;
    private TextView statusText, npTitle, npArtist;
    private View searchBar;
    private RecyclerView list;
    private TrackAdapter adapter;
    private MusicService service;
    private boolean bound = false;
    private final List<Track> currentList = new ArrayList<>();
    private String tab = "search";
    private int page = 1;
    private boolean loadingMore = false;
    private boolean hasMore = true;
    private int searchSeq = 0;
    private String lastKeyword = "";
    private Sources.SearchSession activeSearch;
    private int searchDone = 0, searchTotal = 0, searchOkCount = 0, searchFailCount = 0;
    private int pageDone = 0, pageTotal = 0;
    private boolean pageAny = false;
    private final java.util.HashSet<String> searchSeen = new java.util.HashSet<>();
    private android.animation.ObjectAnimator listSkeletonAnim;
    private static final int REQ_MEDIA = 1001;
    private static final int REQ_NOTIFY = 1002;
    private boolean pendingLocalAfterPermission = false;

    // 网易云风格三页导航
    private LinearLayout pageList, discoverHeader, pageSearch, hotList, mineGrid, discoverRecent;
    private View pageDiscover;
    private View pageMine;
    private LinearLayout mineEntries;
    private TextView favCount;
    private String currentPage = "discover";
    private int discoverScrollY = 0, mineScrollY = 0;
    private TextView searchClear;
    private final java.util.Map<String, List<Track>> searchSources = new java.util.HashMap<>();
    private static final String[] SHELF_KEYWORDS = {"华语热歌", "欧美流行", "轻音乐", "粤语经典", "古风国风", "电子舞曲"};
    private static final int[] SHELF_CARD_IDS = {R.id.pcard1, R.id.pcard2, R.id.pcard3, R.id.pcard4, R.id.pcard5, R.id.pcard6};
    private final java.util.Map<Integer, android.animation.ObjectAnimator> shelfPulse = new java.util.HashMap<>();
    private final java.util.Set<String> shelfFetching = new java.util.HashSet<>();
    private final List<Track> searchFull = new ArrayList<>();
    private String searchFilterSource = "";
    private int searchFilterDur = 0;
    private int searchSort = 0;

    private static class ScreenState {
        String page, tab, title, status, keyword, lastKeyword, filterSource;
        int filterDur, sort, listPos, listOffset, pageNum, scrollY;
        boolean hasMore;
        List<Track> list = new ArrayList<>();
        List<Track> full = new ArrayList<>();
    }

    private final java.util.ArrayDeque<ScreenState> backStack = new java.util.ArrayDeque<>();

    private ScreenState captureScreen() {
        ScreenState s = new ScreenState();
        s.page = currentPage;
        s.tab = tab;
        s.title = ((TextView) findViewById(R.id.listTitle)).getText().toString();
        s.status = statusText == null ? "" : statusText.getText().toString();
        s.keyword = searchInput == null ? "" : searchInput.getText().toString();
        s.lastKeyword = lastKeyword;
        s.filterSource = searchFilterSource;
        s.filterDur = searchFilterDur;
        s.sort = searchSort;
        s.pageNum = page;
        s.hasMore = hasMore;
        s.list = new ArrayList<>(currentList);
        s.full = new ArrayList<>(searchFull);
        if ("discover".equals(currentPage) && pageDiscover instanceof android.widget.ScrollView) {
            s.scrollY = ((android.widget.ScrollView) pageDiscover).getScrollY();
        } else if ("mine".equals(currentPage) && pageMine instanceof android.widget.ScrollView) {
            s.scrollY = ((android.widget.ScrollView) pageMine).getScrollY();
        }
        try {
            LinearLayoutManager lm = (LinearLayoutManager) list.getLayoutManager();
            if (lm != null) {
                s.listPos = lm.findFirstVisibleItemPosition();
                android.view.View v = lm.findViewByPosition(s.listPos);
                s.listOffset = v == null ? 0 : v.getTop() - list.getPaddingTop();
            }
        } catch (Exception ignored) {}
        return s;
    }

    private void restoreScreen(ScreenState s) {
        cancelActiveSearch();
        chartSeq++;
        if (!"list".equals(s.page)) {
            showPage(s.page);
            if (searchInput != null) searchInput.setText(s.keyword == null ? "" : s.keyword);
            if ("discover".equals(s.page) && pageDiscover instanceof android.widget.ScrollView) {
                discoverScrollY = s.scrollY;
                final android.widget.ScrollView sc = (android.widget.ScrollView) pageDiscover;
                sc.post(() -> sc.scrollTo(0, s.scrollY));
            } else if ("mine".equals(s.page) && pageMine instanceof android.widget.ScrollView) {
                mineScrollY = s.scrollY;
                final android.widget.ScrollView sc = (android.widget.ScrollView) pageMine;
                sc.post(() -> sc.scrollTo(0, s.scrollY));
            }
            return;
        }
        currentPage = "list";
        tab = s.tab == null ? "" : s.tab;
        if (searchInput != null) searchInput.setText(s.keyword == null ? "" : s.keyword);
        pageDiscover.setVisibility(View.GONE);
        pageList.setVisibility(View.VISIBLE);
        pageSearch.setVisibility(View.GONE);
        pageMine.setVisibility(View.GONE);
        if (searchBar != null) searchBar.setVisibility(View.VISIBLE);
        statusText.setVisibility(View.VISIBLE);
        clearStatusAction();
        tintNav(R.id.navDiscoverIcon, R.id.navDiscoverText, false);
        tintNav(R.id.navSearchIcon, R.id.navSearchText, false);
        tintNav(R.id.navMineIcon, R.id.navMineText, false);
        ((TextView) findViewById(R.id.listTitle)).setText(s.title == null ? "" : s.title);
        currentList.clear();
        currentList.addAll(s.list);
        searchFull.clear();
        searchFull.addAll(s.full);
        searchFilterSource = s.filterSource == null ? "" : s.filterSource;
        searchFilterDur = s.filterDur;
        searchSort = s.sort;
        lastKeyword = s.lastKeyword == null ? "" : s.lastKeyword;
        page = s.pageNum;
        hasMore = s.hasMore;
        adapter.setData(currentList);
        statusText.setText(s.status == null ? "" : s.status);
        updateListAction();
        final int pos = Math.max(0, s.listPos);
        final int off = s.listOffset;
        list.post(() -> {
            try {
                LinearLayoutManager lm = (LinearLayoutManager) list.getLayoutManager();
                if (lm != null) lm.scrollToPositionWithOffset(pos, off);
            } catch (Exception ignored) {}
        });
        hideKeyboard();
    }
    private final android.os.Handler npHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable npTick = new Runnable() {
        @Override public void run() {
            updateNpProgress();
            npHandler.postDelayed(this, 500);
        }
    };
    private final java.util.Map<Integer, List<Track>> chartCache = new java.util.HashMap<>();
    private boolean chartsLoading = false;
    private int chartSeq = 0;
    private final List<Track> todayPicks = new ArrayList<>();
    private String todayPickDay = "";
    private boolean todayLoading = false;

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            service = ((MusicService.LocalBinder) binder).getService();
            service.addListener(MainActivity.this);
            bound = true;
            refreshNowPlaying();
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            bound = false;
            service = null;
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store.init(this);
        Relays.init(this);
        Sources.setQualityPref(getSharedPreferences("yousheng", MODE_PRIVATE).getInt("quality_pref", 1));
        Sources.COOKIES.clear();
        JSONObject ck = Store.cookies();
        java.util.Iterator<String> it = ck.keys();
        while (it.hasNext()) {
            String k = it.next();
            String v = ck.optString(k);
            if (v != null && !v.isEmpty()) Sources.COOKIES.put(k, v);
        }

        setContentView(R.layout.activity_main);
        Ui.applyReadableWidth(this, 720);
        searchInput = findViewById(R.id.searchInput);
        searchClear = findViewById(R.id.searchClear);
        if (searchClear != null) {
            searchClear.setOnClickListener(v -> searchInput.setText(""));
            searchInput.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                    if (searchClear != null) searchClear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                }
                @Override public void afterTextChanged(android.text.Editable s) {}
            });
        }
        View pn = findViewById(R.id.profileName);
        if (pn != null) pn.setOnClickListener(v -> editNickname());
        View pa = findViewById(R.id.profileAvatar);
        if (pa != null) pa.setOnClickListener(v -> editNickname());
        updateSearchHint();
        searchBar = findViewById(R.id.searchBar);
        statusText = findViewById(R.id.statusText);
        npTitle = findViewById(R.id.npTitle);
        npArtist = findViewById(R.id.npArtist);
        list = findViewById(R.id.list);

        adapter = new TrackAdapter(new TrackAdapter.OnClick() {
            @Override public void onClick(Track t, int pos) {
                playList(currentList, pos);
            }
            @Override public void onLongClick(Track t, int pos) {
                showTrackMenu(t);
            }
        });
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        list.setHasFixedSize(true);
        list.setItemAnimator(null);
        list.setItemViewCacheSize(12);
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView rv, int dx, int dy) {
                if (dy <= 0) return;
                LinearLayoutManager lm = (LinearLayoutManager) list.getLayoutManager();
                if (lm == null) return;
                int last = lm.findLastVisibleItemPosition();
                if (last >= currentList.size() - 3 && "search".equals(tab)) loadMore();
            }
        });

        findViewById(R.id.searchBtn).setOnClickListener(v -> doSearch());
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) { doSearch(); return true; }
            return false;
        });
        searchInput.setOnLongClickListener(v -> {
            JSONArray h = Store.searchHistory();
            if (h.length() == 0) { Toast.makeText(this, "暂无搜索历史", Toast.LENGTH_SHORT).show(); return true; }
            List<String> items = new ArrayList<>();
            for (int i = 0; i < h.length(); i++) items.add(h.optString(i));
            items.add("清除搜索历史");
            OptionSheet.show(this, "搜索历史", items, -1, which -> {
                if (which == items.size() - 1) Store.clearSearchHistory();
                else { searchInput.setText(items.get(which)); doSearch(); }
            });
            return true;
        });

        // 网易云风格：底部导航 发现 / 搜索 / 我的
        pageList = findViewById(R.id.pageList);
        pageDiscover = findViewById(R.id.pageDiscover);
        discoverRecent = findViewById(R.id.discoverRecent);
        discoverHeader = findViewById(R.id.discoverHeader);
        pageSearch = findViewById(R.id.pageSearch);
        pageMine = findViewById(R.id.pageMine);
        hotList = findViewById(R.id.hotList);
        mineGrid = findViewById(R.id.mineGrid);
        favCount = findViewById(R.id.favCount);
        mineEntries = findViewById(R.id.mineEntries);
        buildHotList();
        buildMinePage();

        findViewById(R.id.entryDaily).setOnClickListener(v -> showDaily());
        findViewById(R.id.entryFm).setOnClickListener(v -> startFm());
        findViewById(R.id.entryRank).setOnClickListener(v -> showChartPicker());
        findViewById(R.id.entryPlaylist).setOnClickListener(v -> startActivity(new Intent(this, PlaylistActivity.class)));
        findViewById(R.id.entryDownload).setOnClickListener(v -> startActivity(new Intent(this, DownloadsActivity.class)));
        findViewById(R.id.favCard).setOnClickListener(v -> showFavorites());
        findViewById(R.id.recentMore).setOnClickListener(v -> showHistory());
        findViewById(R.id.heroBanner).setOnClickListener(v -> onHeroClick());
        findViewById(R.id.pcard4).setOnClickListener(v -> openShelf("粤语经典", R.id.pcard4));
        findViewById(R.id.pcard5).setOnClickListener(v -> openShelf("古风国风", R.id.pcard5));
        findViewById(R.id.pcard6).setOnClickListener(v -> openShelf("电子舞曲", R.id.pcard6));
        findViewById(R.id.rank1).setOnClickListener(v -> openChart(3778678, "热歌榜"));
        findViewById(R.id.rank2).setOnClickListener(v -> openChart(3779629, "新歌榜"));
        findViewById(R.id.rank3).setOnClickListener(v -> openChart(19723756, "飙升榜"));
        findViewById(R.id.pcard1).setOnClickListener(v -> openShelf("华语热歌", R.id.pcard1));
        findViewById(R.id.pcard2).setOnClickListener(v -> openShelf("欧美流行", R.id.pcard2));
        findViewById(R.id.pcard3).setOnClickListener(v -> openShelf("轻音乐", R.id.pcard3));

        findViewById(R.id.navDiscover).setOnClickListener(v -> { backStack.clear(); showPage("discover"); });
        findViewById(R.id.navSearch).setOnClickListener(v -> { backStack.clear(); showPage("search"); });
        findViewById(R.id.navMine).setOnClickListener(v -> { backStack.clear(); showPage("mine"); });
        findViewById(R.id.shelfRefresh).setOnClickListener(v -> preloadShelfCards(true));
        android.content.SharedPreferences uiPrefs = getSharedPreferences("yousheng", MODE_PRIVATE);
        String savedKw = uiPrefs.getString("ui_last_keyword", "");
        if (!savedKw.isEmpty()) searchInput.setText(savedKw);
        String savedPage = uiPrefs.getString("ui_last_page", "discover");
        showPage("search".equals(savedPage) || "mine".equals(savedPage) ? savedPage : "discover");

        findViewById(R.id.playBtn).setOnClickListener(v -> {
            if (service == null) return;
            if (service.current() == null && !currentList.isEmpty()) {
                playList(currentList, 0);
            } else {
                service.toggle();
            }
        });
        findViewById(R.id.nextBtn).setOnClickListener(v -> { if (service != null) service.next(); });
        android.view.View.OnClickListener openPlayer = v -> {
            Intent player = new Intent(this, PlayerActivity.class);
            android.view.View cover = findViewById(R.id.npCover);
            if (cover != null) {
                androidx.core.app.ActivityOptionsCompat options =
                        androidx.core.app.ActivityOptionsCompat.makeSceneTransitionAnimation(
                                this, cover, "playerCover");
                startActivity(player, options.toBundle());
            } else {
                startActivity(player);
            }
        };
        findViewById(R.id.bottomClick).setOnClickListener(openPlayer);
        android.view.View miniCover = findViewById(R.id.npCover);
        if (miniCover != null) miniCover.setOnClickListener(openPlayer);

        Intent svc = new Intent(this, MusicService.class);
        bindService(svc, conn, Context.BIND_AUTO_CREATE);
        try {
            androidx.core.content.ContextCompat.startForegroundService(this, svc);
        } catch (Exception ignored) {
            // 后台启动受限时忽略；绑定本身仍可用，点播放时会再拉起服务
        }

        maybeShowOnboarding();
        BackgroundSync.schedule(this);

        statusText.setText("");

        String sc = getIntent() == null ? null : getIntent().getStringExtra("shortcut");
        if (sc != null) {
            if ("search".equals(sc)) showPage("search");
            else if ("daily".equals(sc)) showDaily();
            else if ("queue".equals(sc)) startActivity(new Intent(this, QueueActivity.class));
        }
        String openPage = getIntent() == null ? null : getIntent().getStringExtra("open_page");
        if ("discover".equals(openPage)) { backStack.clear(); showPage("discover"); }
    }

    private void maybeShowOnboarding() {
        android.content.SharedPreferences sp = getSharedPreferences("yousheng", MODE_PRIVATE);
        if (sp.getBoolean("onboarding_done", false)) return;
        new AlertDialog.Builder(this)
                .setTitle("欢迎使用由声")
                .setMessage("① 发现与搜索\n聚合多个音源，可按来源、时长筛选结果。\n\n"
                        + "② 歌单与同步\n可登录账号同步歌单和收藏，同步歌单也能改名、加歌、调整顺序。\n\n"
                        + "③ 播放与下载\n支持歌词、换源、后台下载和本地文件管理。")
                .setCancelable(false)
                .setPositiveButton("开始使用", (d, w) -> {
                    sp.edit().putBoolean("onboarding_done", true).apply();
                    showPermissionRationale();
                })
                .show();
    }

    private void showPermissionRationale() {
        new AlertDialog.Builder(this)
                .setTitle("权限说明")
                .setMessage("读取音频：用于扫描和播放本地音乐。\n通知：用于显示播放控制和下载进度。\n\n"
                        + "可以先点“稍后”，需要时再在系统设置中开启。")
                .setPositiveButton("继续授权", (d, w) -> requestRuntimePermissions())
                .setNegativeButton("稍后", null)
                .show();
    }

    private String mediaPermission() {
        return android.os.Build.VERSION.SDK_INT >= 33
                ? android.Manifest.permission.READ_MEDIA_AUDIO
                : android.Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    private boolean hasMediaPermission() {
        return checkSelfPermission(mediaPermission()) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private void requestRuntimePermissions() {
        if (!hasMediaPermission()) {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[]{android.Manifest.permission.READ_MEDIA_AUDIO}, REQ_MEDIA);
            } else if (android.os.Build.VERSION.SDK_INT >= 29) {
                requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_MEDIA);
            } else {
                requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE,
                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_MEDIA);
            }
            return;
        }
        requestNotificationPermission();
    }

    private void requestNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
        }
    }

    private void showPermissionDenied(String what) {
        new AlertDialog.Builder(this)
                .setTitle(what + "权限未开启")
                .setMessage("部分功能暂时不可用。可以在系统设置中为「由声」开启权限后返回继续使用。")
                .setPositiveButton("去设置", (d, w) -> {
                    try {
                        startActivity(new android.content.Intent(
                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:" + getPackageName())));
                    } catch (Exception e) {
                        try {
                            startActivity(new android.content.Intent(
                                    android.provider.Settings.ACTION_APPLICATION_SETTINGS));
                        } catch (Exception ignored) {}
                    }
                })
                .setNegativeButton("暂不", null)
                .show();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean granted = grantResults.length > 0
                && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQ_MEDIA) {
            if (granted) {
                requestNotificationPermission();
                if (pendingLocalAfterPermission) {
                    pendingLocalAfterPermission = false;
                    showLocal();
                }
            } else {
                pendingLocalAfterPermission = false;
                showPermissionDenied("读取音频");
            }
        } else if (requestCode == REQ_NOTIFY) {
            if (!granted) Toast.makeText(this, "通知权限未开启，播放和下载通知可能不会显示", Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------ 搜索
    /** 取消正在进行的搜索并让所有尚未回来的回调失效。 */
    private void cancelActiveSearch() {
        if (activeSearch != null) {
            activeSearch.cancel();
            activeSearch = null;
        }
        searchSeq++;
        loadingMore = false;
    }

    private void cancelSearchByUser() {
        if (activeSearch == null) return;
        cancelActiveSearch();
        statusText.setOnClickListener(null);
        statusText.setClickable(false);
        statusText.setText(currentList.isEmpty()
                ? "已取消搜索" : "已取消搜索，保留 " + currentList.size() + " 首");
    }

    private void updateSearchHint() {
        if (searchInput == null) return;
        int n = Store.enabledSources().size();
        searchInput.setHint("搜歌曲 / 歌手 · " + n + " 源聚合");
    }

    private void editNickname() {
        final EditText et = new EditText(this);
        et.setText(getSharedPreferences("yousheng", MODE_PRIVATE).getString("local_nickname", "本地用户"));
        new AlertDialog.Builder(this).setTitle("修改昵称").setView(et)
                .setPositiveButton("保存", (d, w) -> {
                    String nick = et.getText().toString().trim();
                    if (nick.isEmpty()) nick = "本地用户";
                    getSharedPreferences("yousheng", MODE_PRIVATE).edit()
                            .putString("local_nickname", nick).apply();
                    TextView pn = findViewById(R.id.profileName);
                    if (pn != null) pn.setText(nick);
                    TextView pa = findViewById(R.id.profileAvatar);
                    if (pa != null) pa.setText(nick.trim().isEmpty() ? "由" : nick.trim().substring(0, 1).toUpperCase(java.util.Locale.ROOT));
                }).setNegativeButton("取消", null).show();
    }

    private void recordSearchSources(List<Track> tracks) {
        if (tracks == null) return;
        for (Track t : tracks) {
            if (t == null) continue;
            String k = Sources.mergeKey(t);
            List<Track> l = searchSources.get(k);
            if (l == null) { l = new ArrayList<>(); searchSources.put(k, l); }
            boolean has = false;
            for (Track a : l) if (a.key().equals(t.key())) { has = true; break; }
            if (!has) l.add(t);
        }
    }

    private boolean isDefaultSearchView() {
        return searchFilterSource.isEmpty() && searchFilterDur == 0 && searchSort == 0;
    }

    private String searchSortLabel() {
        switch (searchSort) {
            case 1: return "标题";
            case 2: return "时长短→长";
            case 3: return "时长长→短";
            case 4: return "来源";
            default: return "相关度";
        }
    }

    private String searchDurLabel() {
        switch (searchFilterDur) {
            case 1: return "3 分钟以内";
            case 2: return "3–6 分钟";
            case 3: return "6 分钟以上";
            default: return "全部";
        }
    }

    private void updateListAction() {
        TextView act = findViewById(R.id.listAction);
        if (act == null) return;
        boolean show = "list".equals(currentPage) && "search".equals(tab) && !searchFull.isEmpty();
        act.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            StringBuilder sb = new StringBuilder();
            if (!searchFilterSource.isEmpty()) {
                sb.append("来源：").append(Ui.sourceName(searchFilterSource)).append(" · ");
            }
            if (searchFilterDur != 0) sb.append(searchDurLabel()).append(" · ");
            if (searchSort != 0) sb.append(searchSortLabel()).append(" · ");
            if (sb.length() > 3) sb.setLength(sb.length() - 3);
            act.setText(sb.length() == 0 ? "筛选 · 排序" : sb.toString());
            act.setOnClickListener(v -> showSearchFilter());
        } else {
            act.setOnClickListener(null);
        }
        renderSearchFilterChips(show);
    }

    private void addFilterChip(LinearLayout box, String text, Runnable onClick) {
        float den = getResources().getDisplayMetrics().density;
        TextView chip = new TextView(this);
        chip.setText(text);
        chip.setTextColor(Ui.color(this, R.color.accent));
        chip.setTextSize(12);
        chip.setSingleLine(true);
        chip.setPadding((int) (10 * den), (int) (6 * den), (int) (10 * den), (int) (6 * den));
        chip.setBackgroundResource(R.drawable.bg_chip);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = (int) (6 * den);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(v -> onClick.run());
        box.addView(chip);
    }

    private void renderSearchFilterChips(boolean show) {
        View scroll = findViewById(R.id.searchFilterChipScroll);
        LinearLayout box = findViewById(R.id.searchFilterChips);
        if (scroll == null || box == null) return;
        box.removeAllViews();
        if (!show || isDefaultSearchView()) {
            scroll.setVisibility(View.GONE);
            return;
        }
        scroll.setVisibility(View.VISIBLE);
        if (!searchFilterSource.isEmpty()) {
            addFilterChip(box, "来源：" + Ui.sourceName(searchFilterSource) + " ×", () -> {
                searchFilterSource = "";
                applySearchView(true);
            });
        }
        if (searchFilterDur != 0) {
            addFilterChip(box, searchDurLabel() + " ×", () -> {
                searchFilterDur = 0;
                applySearchView(true);
            });
        }
        if (searchSort != 0) {
            addFilterChip(box, "排序：" + searchSortLabel() + " ×", () -> {
                searchSort = 0;
                applySearchView(true);
            });
        }
        addFilterChip(box, "清除筛选", () -> {
            searchFilterSource = "";
            searchFilterDur = 0;
            searchSort = 0;
            applySearchView(true);
        });
    }

    private int dp(float v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }

    private void showListSkeleton(boolean show) {
        View sk = findViewById(R.id.listSkeleton);
        View rv = findViewById(R.id.list);
        if (sk == null || rv == null) return;
        if (show) {
            if (sk instanceof LinearLayout && ((LinearLayout) sk).getChildCount() == 0) {
                LinearLayout box = (LinearLayout) sk;
                for (int i = 0; i < 6; i++) {
                    box.addView(getLayoutInflater().inflate(R.layout.item_skeleton_row, box, false));
                }
            }
            rv.setVisibility(View.GONE);
            sk.setVisibility(View.VISIBLE);
            if (listSkeletonAnim == null) {
                listSkeletonAnim = android.animation.ObjectAnimator.ofFloat(sk, "alpha", 1f, 0.42f);
                listSkeletonAnim.setDuration(700);
                listSkeletonAnim.setRepeatMode(android.animation.ValueAnimator.REVERSE);
                listSkeletonAnim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            }
            if (!listSkeletonAnim.isStarted()) listSkeletonAnim.start();
        } else {
            if (listSkeletonAnim != null) listSkeletonAnim.cancel();
            sk.setAlpha(1f);
            sk.setVisibility(View.GONE);
            rv.setVisibility(View.VISIBLE);
        }
    }

    private void clearStatusAction() {
        if (statusText == null) return;
        statusText.setBackground(null);
        statusText.setGravity(android.view.Gravity.START);
        statusText.setPadding(dp(18), 0, dp(18), dp(4));
        statusText.setClickable(false);
        statusText.setOnClickListener(null);
        statusText.setTextColor(Ui.color(this, R.color.text_dim));
    }

    private void setStatusAction(CharSequence text, Runnable action) {
        if (statusText == null) return;
        statusText.setText(text);
        statusText.setTextColor(Ui.accentForCurrent(this));
        statusText.setGravity(android.view.Gravity.CENTER);
        statusText.setPadding(dp(18), dp(10), dp(18), dp(10));
        statusText.setBackgroundResource(R.drawable.bg_chip);
        statusText.setClickable(true);
        statusText.setOnClickListener(v -> action.run());
    }

    private void setStatusNormal(CharSequence text) {
        if (statusText == null) return;
        statusText.setText(text);
        clearStatusAction();
    }

    private void applySearchView(boolean resetScroll) {
        List<Track> view = SearchFilters.apply(searchFull, searchFilterSource, searchFilterDur,
                searchSort, Ui::sourceName);
        currentList.clear();
        currentList.addAll(view);
        adapter.setData(currentList);
        if (resetScroll && list != null) list.scrollToPosition(0);
        updateListAction();
        if (!isDefaultSearchView() && statusText != null && "search".equals(tab) && activeSearch == null) {
            if (currentList.isEmpty() && !searchFull.isEmpty()) {
                setStatusAction("没有符合筛选的结果 · 点击清除筛选", () -> {
                    searchFilterSource = "";
                    searchFilterDur = 0;
                    searchSort = 0;
                    applySearchView(true);
                });
            } else if (!currentList.isEmpty()) {
                setStatusNormal("筛选后显示 " + currentList.size() + " / " + searchFull.size()
                        + " 首 · 点右上角调整");
            }
        }
    }

    private void showSearchFilter() {
        String[] items = {
                "来源：" + (searchFilterSource.isEmpty() ? "全部" : Ui.sourceName(searchFilterSource)),
                "时长：" + searchDurLabel(),
                "排序：" + searchSortLabel(),
                "重置筛选"};
        OptionSheet.show(this, "筛选与排序", java.util.Arrays.asList(items), -1, which -> {
            if (which == 0) pickSearchSource();
            else if (which == 1) pickSearchDuration();
            else if (which == 2) pickSearchSort();
            else {
                searchFilterSource = ""; searchFilterDur = 0; searchSort = 0;
                applySearchView(true);
            }
        });
    }

    private void pickSearchSource() {
        final List<String> keys = new ArrayList<>(Store.enabledSources());
        if (!searchFilterSource.isEmpty() && !keys.contains(searchFilterSource)) keys.add(searchFilterSource);
        final String[] labels = new String[keys.size() + 1];
        labels[0] = "全部来源";
        for (int i = 0; i < keys.size(); i++) labels[i + 1] = Ui.sourceName(keys.get(i));
        int sel = searchFilterSource.isEmpty() ? 0 : keys.indexOf(searchFilterSource) + 1;
        OptionSheet.show(this, "按来源筛选", java.util.Arrays.asList(labels), sel, which -> {
            searchFilterSource = which == 0 ? "" : keys.get(which - 1);
            applySearchView(true);
        });
    }

    private void pickSearchDuration() {
        OptionSheet.show(this, "按时长筛选",
                java.util.Arrays.asList("全部时长", "3 分钟以内", "3–6 分钟", "6 分钟以上"),
                searchFilterDur, which -> {
                    searchFilterDur = which;
                    applySearchView(true);
                });
    }

    private void pickSearchSort() {
        OptionSheet.show(this, "排序方式",
                java.util.Arrays.asList("相关度（原始顺序）", "标题", "时长从短到长", "时长从长到短", "来源"),
                searchSort, which -> {
                    searchSort = which;
                    applySearchView(true);
                });
    }

    private void doSearch() {
        String kw = searchInput.getText().toString().trim();
        if (kw.isEmpty()) return;
        new Thread(() -> Store.addSearchHistory(kw)).start();
        lastKeyword = kw;
        searchSources.clear();
        searchFull.clear();
        searchFilterSource = "";
        searchFilterDur = 0;
        searchSort = 0;
        page = 1;
        hasMore = true;
        loadingMore = false;
        searchSeen.clear();
        searchDone = 0;
        searchOkCount = 0;
        searchFailCount = 0;
        showListPage("搜索结果");
        tab = "search";
        tintNav(R.id.navSearchIcon, R.id.navSearchText, true);
        currentList.clear();
        adapter.setData(currentList);
        showListSkeleton(true);
        final int seq = ++searchSeq;
        final List<String> keys = Store.enabledSources();
        searchTotal = Sources.countTargets(keys);
        clearStatusAction();
        statusText.setClickable(true);
        statusText.setOnClickListener(v -> cancelSearchByUser());
        statusText.setText("正在搜索… 点此取消");
        activeSearch = Sources.searchProgress(kw, keys, 1, new Sources.SearchProgressListener() {
            @Override public void onSourceResult(String key, List<Track> tracks, boolean ok, long tookMs) {
                SourceHealth.record(getApplicationContext(), key, ok, tookMs);
                if (!ok) Diagnostics.log(getApplicationContext(), "search",
                        key + " 搜索失败，" + tookMs + "ms");
                runOnUiThread(() -> {
                    if (seq != searchSeq) return;
                    searchDone++;
                    if (ok) searchOkCount++; else searchFailCount++;
                    if (ok && tracks != null && !tracks.isEmpty()) {
                        recordSearchSources(tracks);
                        List<Track> fresh = new ArrayList<>();
                        for (Track t : tracks) {
                            if (t != null && searchSeen.add(Sources.mergeKey(t))) fresh.add(t);
                        }
                        if (!fresh.isEmpty()) {
                            searchFull.addAll(fresh);
                            if (isDefaultSearchView()) {
                                currentList.addAll(fresh);
                                adapter.addData(fresh);
                            } else {
                                applySearchView(false);
                            }
                            showListSkeleton(false);
                        }
                    }
                    if (activeSearch != null) {
                        statusText.setText("正在搜索 " + searchDone + "/" + searchTotal
                                + " 源 · 已找到 " + searchFull.size() + " 首 · 点此取消");
                    }
                });
            }
            @Override public void onFinished() {
                runOnUiThread(() -> {
                    if (seq != searchSeq) return;
                    activeSearch = null;
                    showListSkeleton(false);
                    statusText.setOnClickListener(null);
                    statusText.setClickable(false);
                    tintNav(R.id.navSearchIcon, R.id.navSearchText, true);
                    if (searchFull.isEmpty()) {
                        setStatusAction((searchFailCount > 0
                                ? "没有找到结果，部分音源失败（" + searchFailCount + "）" : "没有找到结果")
                                + " · 点击重试", () -> doSearch());
                    } else {
                        setStatusNormal("找到 " + searchFull.size() + " 首（" + searchOkCount + "/"
                                + searchTotal + " 个源返回"
                                + (searchFailCount > 0 ? "，" + searchFailCount + " 个失败" : "") + "）");
                    }
                    updateListAction();
                });
            }
        });
    }

    /** 滚动到底加载下一页：同样逐源返回、可取消，不再等 8 秒整页阻塞。 */
    private void loadMore() {
        if (loadingMore || activeSearch != null || !hasMore || lastKeyword.isEmpty()) return;
        loadingMore = true;
        final int next = page + 1;
        final int seq = searchSeq;
        pageDone = 0;
        pageAny = false;
        final List<String> keys = Store.enabledSources();
        pageTotal = Sources.countTargets(keys);
        statusText.setClickable(true);
        statusText.setOnClickListener(v -> {
            if (activeSearch != null) {
                activeSearch.cancel();
                activeSearch = null;
            }
            loadingMore = false;
            searchSeq++;
            statusText.setOnClickListener(null);
            statusText.setClickable(false);
            statusText.setText("已取消加载下一页");
        });
        statusText.setText("正在加载第 " + next + " 页 · 0/" + pageTotal + " 源 · 点此取消");
        activeSearch = Sources.searchProgress(lastKeyword, keys, next, new Sources.SearchProgressListener() {
            @Override public void onSourceResult(String key, List<Track> tracks, boolean ok, long tookMs) {
                SourceHealth.record(getApplicationContext(), key, ok, tookMs);
                runOnUiThread(() -> {
                    if (seq != searchSeq) return;
                    pageDone++;
                    if (tracks != null && !tracks.isEmpty()) {
                        pageAny = true;
                        recordSearchSources(tracks);
                        List<Track> fresh = new ArrayList<>();
                        for (Track t : tracks) {
                            if (t != null && searchSeen.add(Sources.mergeKey(t))) fresh.add(t);
                        }
                        if (!fresh.isEmpty()) {
                            searchFull.addAll(fresh);
                            if (isDefaultSearchView()) {
                                currentList.addAll(fresh);
                                adapter.addData(fresh);
                            } else {
                                applySearchView(false);
                            }
                            showListSkeleton(false);
                        }
                    }
                    if (activeSearch != null && "search".equals(tab)) {
                        statusText.setText("正在加载第 " + next + " 页 · " + pageDone + "/" + pageTotal
                                + " 源 · 已找到 " + searchFull.size() + " 首 · 点此取消");
                    }
                });
            }
            @Override public void onFinished() {
                runOnUiThread(() -> {
                    if (seq != searchSeq) return;
                    activeSearch = null;
                    loadingMore = false;
                    statusText.setOnClickListener(null);
                    statusText.setClickable(false);
                    page = next;
                    if (searchFull.isEmpty() && searchFailCount > 0) {
                        statusText.setText("没有找到结果，部分音源请求失败 · 点此重试");
                        statusText.setClickable(true);
                        statusText.setOnClickListener(v -> doSearch());
                    } else if (!pageAny) {
                        hasMore = false;
                        statusText.setText("没有更多了（共 " + searchFull.size() + " 首）");
                    } else {
                        statusText.setText("找到 " + searchFull.size() + " 首（已加载到第 " + page + " 页）");
                    }
                    updateListAction();
                });
            }
        });
    }

    private void showList(List<Track> tracks) {
        adapter.setData(tracks);
        if (list != null) list.scrollToPosition(0);
    }

    private void showFavorites() {
        showListPage("我喜欢的音乐");
        tab = "favorites";
        currentList.clear();
        adapter.setData(currentList);
        statusText.setText("正在加载收藏…");
        showListSkeleton(true);
        new Thread(() -> {
            JSONArray a = Store.favorites();
            final List<Track> out = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) out.add(Track.fromJson(a.optJSONObject(i)));
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !"favorites".equals(tab)) return;
                showListSkeleton(false);
                currentList.clear();
                currentList.addAll(out);
                showList(currentList);
                clearStatusAction();
                if (out.isEmpty()) {
                    setStatusAction("还没有收藏 · 点这里去发现歌曲", () -> {
                        backStack.clear();
                        showPage("discover");
                    });
                } else {
                    statusText.setText("我喜欢的音乐 · " + out.size() + " 首");
                }
            });
        }).start();
    }

    private void showHistory() {
        showListPage("最近播放");
        tab = "history";
        currentList.clear();
        adapter.setData(currentList);
        statusText.setText("正在加载最近播放…");
        showListSkeleton(true);
        new Thread(() -> {
            JSONArray a = Store.history();
            final List<Track> out = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) out.add(Track.fromJson(a.optJSONObject(i)));
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !"history".equals(tab)) return;
                showListSkeleton(false);
                currentList.clear();
                currentList.addAll(out);
                showList(currentList);
                clearStatusAction();
                if (out.isEmpty()) {
                    setStatusAction("还没有播放记录 · 点这里去发现歌曲", () -> {
                        backStack.clear();
                        showPage("discover");
                    });
                } else {
                    statusText.setText("最近播放 · " + out.size() + " 首");
                }
            });
        }).start();
    }

    private void showLocal() {
        if (!hasMediaPermission()) {
            pendingLocalAfterPermission = true;
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[]{android.Manifest.permission.READ_MEDIA_AUDIO}, REQ_MEDIA);
            } else if (android.os.Build.VERSION.SDK_INT >= 29) {
                requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_MEDIA);
            } else {
                // Android 8/9 写公共下载目录还需要存储写权限，与读取一起请求。
                requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE,
                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_MEDIA);
            }
            return;
        }
        statusText.setText("扫描本地音乐…");
        new Thread(() -> {
            List<Track> out = LocalMusic.scan(this);
            runOnUiThread(() -> {
                showListPage("本地音乐");
                tab = "local";
                currentList.clear();
                currentList.addAll(out);
                showList(currentList);
                statusText.setText("本地音乐 " + out.size() + " 首");
            });
        }).start();
    }

    private void showDownloads() {
        startActivity(new Intent(this, DownloadsActivity.class));
    }

    private void showPlaylists() {
        startActivity(new Intent(this, PlaylistActivity.class));
    }

    private void promptNewPlaylist() {
        EditText e = new EditText(this);
        new AlertDialog.Builder(this)
                .setTitle("新建歌单")
                .setView(e)
                .setPositiveButton("确定", (d, w) -> {
                    String name = e.getText().toString().trim();
                    if (!name.isEmpty()) Store.createPlaylist(name);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void promptImportPlaylist() {
        EditText e = new EditText(this);
        e.setHint("粘贴网易云歌单链接或歌单 ID");
        new AlertDialog.Builder(this).setTitle("导入歌单").setView(e)
                .setPositiveButton("导入", (d, w) -> {
                    String text = e.getText().toString().trim();
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{3,})").matcher(text);
                    if (!m.find()) { Toast.makeText(this, "没有识别到歌单 ID", Toast.LENGTH_SHORT).show(); return; }
                    final String plId = m.group(1);
                    statusText.setText("正在导入歌单 " + plId + "…");
                    new Thread(() -> {
                        try {
                            List<Track> tracks = Sources.importNeteasePlaylist(plId);
                            if (tracks.isEmpty()) {
                                runOnUiThread(() -> Toast.makeText(this, "歌单为空或解析失败", Toast.LENGTH_SHORT).show());
                                return;
                            }
                            int n = Store.upsertPlaylist("网易云歌单 " + plId, tracks);
                            runOnUiThread(() -> {
                                statusText.setText("已导入歌单 " + n + " 首");
                                Toast.makeText(this, "已导入歌单 " + n + " 首", Toast.LENGTH_LONG).show();
                                refreshMine();
                            });
                        } catch (Exception ex) {
                            runOnUiThread(() -> Toast.makeText(this, "导入失败：" + ex.getMessage(), Toast.LENGTH_SHORT).show());
                        }
                    }).start();
                })
                .setNegativeButton("取消", null).show();
    }

    private void loadPlaylist(int id) {
        JSONArray a = Store.playlistItems(id);
        List<Track> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) out.add(Track.fromJson(a.optJSONObject(i)));
        showListPage("歌单");
        tab = "playlist";
        currentList.clear();
        currentList.addAll(out);
        showList(currentList);
    }

    // ------------------------------------------------------------ 播放
    private void playList(List<Track> tracks, int index) {
        if (tracks == null || tracks.isEmpty()) return;
        if (service == null) {
            Toast.makeText(this, "服务尚未就绪", Toast.LENGTH_SHORT).show();
            return;
        }
        service.setQueue(tracks, index);
    }

    // ------------------------------------------------------------ 菜单/设置
    private void showTrackMenu(Track t) {
        final List<Track> alts = searchSources.get(Sources.mergeKey(t));
        final List<OptionSheet.Item> items = new ArrayList<>();
        items.add(new OptionSheet.Item("下一首播放", "插入到当前歌曲之后", R.drawable.ic_play));
        items.add(new OptionSheet.Item("加入播放队列", "添加到队列末尾", R.drawable.ic_playlist));
        items.add(new OptionSheet.Item("查看歌手", "搜索该歌手的其他歌曲", R.drawable.ic_search));
        items.add(new OptionSheet.Item("收藏 / 取消收藏", "在「我喜欢的音乐」中管理", R.drawable.ic_heart));
        items.add(new OptionSheet.Item("加入歌单", "添加到已有歌单或新建歌单", R.drawable.ic_playlist));
        items.add(new OptionSheet.Item("下载到本地", "后台下载，可在下载管理查看", R.drawable.ic_download));
        if (alts != null && alts.size() > 1) {
            items.add(new OptionSheet.Item("切换音源", "当前找到 " + alts.size() + " 个来源", R.drawable.ic_source));
        }
        OptionSheet.showRich(this, t.title, t.artist, items, -1, which -> {
            if (which == 0) {
                if (service != null) {
                    service.playNext(t);
                    Toast.makeText(this, "下一首播放", Toast.LENGTH_SHORT).show();
                }
            } else if (which == 1) {
                if (service != null) {
                    service.addToQueue(t);
                    Toast.makeText(this, "已加入播放队列", Toast.LENGTH_SHORT).show();
                }
            } else if (which == 2) {
                if (t.artist != null && !t.artist.trim().isEmpty()) doQuickSearch(t.artist);
                else Toast.makeText(this, "没有歌手信息", Toast.LENGTH_SHORT).show();
            } else if (which == 3) {
                boolean on = Store.toggleFavorite(t);
                Toast.makeText(this, on ? "已收藏" : "已取消收藏", Toast.LENGTH_SHORT).show();
                if (!on) UndoBar.show(this, "已取消收藏", () -> Store.toggleFavorite(t));
            } else if (which == 4) {
                addToPlaylist(t);
            } else if (which == 5) {
                Downloader.enqueue(this, t);
                Toast.makeText(this, "已加入后台下载队列，可在「下载管理」查看进度", Toast.LENGTH_LONG).show();
            } else if (which == 6 && alts != null) {
                final List<String> labels = new ArrayList<>();
                for (Track a : alts) labels.add(Ui.sourceName(a.source));
                OptionSheet.show(this, "选择音源", labels, -1, idx -> {
                    if (idx >= 0 && idx < alts.size()) switchToSource(t, alts.get(idx));
                });
            }
        });
    }

    private void switchToSource(Track original, Track alt) {
        String mk = Sources.mergeKey(original);
        int pos = -1;
        for (int i = 0; i < currentList.size(); i++) {
            if (mk.equals(Sources.mergeKey(currentList.get(i)))) { pos = i; break; }
        }
        if (pos < 0) { playList(java.util.Collections.singletonList(alt), 0); return; }
        currentList.set(pos, alt);
        adapter.setData(currentList);
        playList(currentList, pos);
        Toast.makeText(this, "已切换到 " + Ui.sourceName(alt.source), Toast.LENGTH_SHORT).show();
    }

    private void addToPlaylist(Track t) {
        JSONArray all = Store.playlistSummaries();
        final List<Integer> ids = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        for (int i = 0; i < all.length(); i++) {
            JSONObject o = all.optJSONObject(i);
            ids.add(o.optInt("id"));
            names.add(o.optString("name"));
        }
        names.add("＋ 新建歌单");
        OptionSheet.show(this, "加入歌单", names, -1, which -> {
            if (which == ids.size()) {
                EditText e = new EditText(this);
                new AlertDialog.Builder(this).setTitle("新建歌单").setView(e)
                        .setPositiveButton("确定", (dd, w) -> {
                            String name = e.getText().toString().trim();
                            if (name.isEmpty()) return;
                            int id = Store.createPlaylist(name);
                            Store.addToPlaylist(id, t);
                        }).show();
            } else {
                boolean ok = Store.addToPlaylist(ids.get(which), t);
                Toast.makeText(this, ok ? "已加入" : "已在歌单里", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void retintNav() {
        if ("search".equals(currentPage)) tintNav(R.id.navSearchIcon, R.id.navSearchText, true);
        else if ("mine".equals(currentPage)) tintNav(R.id.navMineIcon, R.id.navMineText, true);
        else tintNav(R.id.navDiscoverIcon, R.id.navDiscoverText, true);
    }

    private void showSettingsDialog() {
        final boolean color = Ui.colorBySource(this);
        final boolean src = Ui.showSource(this);
        String[] items = {
                (color ? "☑ " : "☐ ") + "按音源变色（跟随当前歌曲所属平台配色）",
                (src ? "☑ " : "☐ ") + "歌曲列表显示来源",
                "清除搜索历史"
        };
        OptionSheet.show(this, "设置", java.util.Arrays.asList(items), -1, which -> {
            if (which == 0) {
                Ui.setColorBySource(this, !color);
                retintNav();
                if (adapter != null) adapter.notifyDataSetChanged();
                showSettingsDialog();
            } else if (which == 1) {
                Ui.setShowSource(this, !src);
                if (adapter != null) adapter.notifyDataSetChanged();
                showSettingsDialog();
            } else {
                Store.clearSearchHistory();
                Toast.makeText(this, "已清除搜索历史", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showSourceDialog() {
        String[] names = new String[Sources.SOURCES.size()];
        boolean[] checked = new boolean[Sources.SOURCES.size()];
        List<String> enabled = Store.enabledSources();
        for (int i = 0; i < Sources.SOURCES.size(); i++) {
            names[i] = Sources.SOURCES.get(i).name;
            checked[i] = enabled.contains(Sources.SOURCES.get(i).key);
        }
        OptionSheet.showMulti(this, "选择音源", names, checked, arr -> {
            List<String> keys = new ArrayList<>();
            for (int i = 0; i < arr.length; i++) {
                if (arr[i]) keys.add(Sources.SOURCES.get(i).key);
            }
            Store.setEnabledSources(keys);
            statusText.setText("已启用 " + keys.size() + " 个源");
        });
    }

    /** 逐个音源做一次搜索并计时 */
    private void testSources(List<String> keys) {
        statusText.setText("正在测试音源…");
        new Thread(() -> {
            StringBuilder sb = new StringBuilder();
            for (String key : keys) {
                String name = key;
                for (Sources.SourceInfo si : Sources.SOURCES) {
                    if (si.key.equals(key)) name = si.name;
                }
                long t0 = System.currentTimeMillis();
                int count = -1;
                try { count = Sources.search(key, "热门", 1).size(); } catch (Exception ignored) {}
                long ms = System.currentTimeMillis() - t0;
                sb.append(name).append("：").append(count < 0 ? "失败" : (count + " 首")).append("，").append(ms).append("ms\n");
            }
            final String report = sb.toString();
            runOnUiThread(() -> {
                statusText.setText("音源测试完成");
                new AlertDialog.Builder(this).setTitle("音源测试").setMessage(report)
                        .setPositiveButton("知道了", null).show();
            });
        }).start();
    }

    private void showCookieDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        String[] keys = {"netease", "qq", "kuwo", "kugou"};
        String[] names = {"网易云 Cookie", "QQ音乐 Cookie", "酷我 Cookie", "酷狗 Cookie"};
        EditText[] inputs = new EditText[keys.length];
        JSONObject cur = Store.cookies();
        for (int i = 0; i < keys.length; i++) {
            TextView tv = new TextView(this);
            tv.setText(names[i]);
            tv.setTextColor(Ui.color(this, R.color.text_dim));
            box.addView(tv);
            EditText e = new EditText(this);
            e.setHint("粘贴 Cookie");
            e.setText(cur.optString(keys[i]));
            e.setSingleLine(false);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            inputs[i] = e;
            box.addView(e);
        }
        new AlertDialog.Builder(this)
                .setTitle("账号 Cookie（可选）")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    JSONObject o = new JSONObject();
                    try {
                        for (int i = 0; i < keys.length; i++) {
                            String v = inputs[i].getText().toString().trim();
                            if (!v.isEmpty()) o.put(keys[i], v);
                        }
                    } catch (Exception ignored) {}
                    Store.setCookies(o);
                    Toast.makeText(this, "Cookie 已保存", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void updateNpProgress() {
        android.widget.ProgressBar pb = findViewById(R.id.npProgress);
        if (pb == null) return;
        int p = service == null ? 0 : service.getPosition();
        int d = service == null ? 0 : service.getDuration();
        if (d > 0) pb.setProgress(Math.max(0, Math.min(100, (int) (p * 100L / d))));
        else pb.setProgress(0);
    }

    // ------------------------------------------------------------ 播放状态回调
    private void refreshNowPlaying() {
        if (service == null) return;
        Track t = service.current();
        if (t == null) {
            npTitle.setText("未在播放");
            npArtist.setText("选择一首歌开始");
        } else {
            npTitle.setText(t.title);
            String st = service.getPlaybackStatusLabel();
            npArtist.setText(t.artist + (service.isFmMode() ? " · FM 模式" : "")
                    + (st.isEmpty() ? "" : " · " + st));
            CoverLoader.load((android.widget.ImageView) findViewById(R.id.npCover), t);
        }
        android.widget.ImageView p = findViewById(R.id.playBtn);
        p.setImageResource(service.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
    }

    // ------------------------------------------------------------ 网易云风格导航
    private void showPage(String p) {
        cancelActiveSearch();
        showListSkeleton(false);
        chartSeq++;
        if ("discover".equals(currentPage) && pageDiscover instanceof android.widget.ScrollView) {
            discoverScrollY = ((android.widget.ScrollView) pageDiscover).getScrollY();
        } else if ("mine".equals(currentPage) && pageMine instanceof android.widget.ScrollView) {
            mineScrollY = ((android.widget.ScrollView) pageMine).getScrollY();
        }
        currentPage = p;
        boolean d = "discover".equals(p), s = "search".equals(p), m = "mine".equals(p);
        tintNav(R.id.navDiscoverIcon, R.id.navDiscoverText, d);
        tintNav(R.id.navSearchIcon, R.id.navSearchText, s);
        tintNav(R.id.navMineIcon, R.id.navMineText, m);
        pageDiscover.setVisibility(d ? View.VISIBLE : View.GONE);
        pageList.setVisibility(View.GONE);
        pageSearch.setVisibility(s ? View.VISIBLE : View.GONE);
        pageMine.setVisibility(m ? View.VISIBLE : View.GONE);
        if (searchBar != null) searchBar.setVisibility(m ? View.GONE : View.VISIBLE);
        statusText.setVisibility(m ? View.GONE : View.VISIBLE);
        statusText.setOnClickListener(null);
        statusText.setClickable(false);
        if (!m) statusText.setText("");
        if (d) {
            loadDiscover();
            if (pageDiscover instanceof android.widget.ScrollView) {
                final android.widget.ScrollView sc = (android.widget.ScrollView) pageDiscover;
                sc.post(() -> sc.scrollTo(0, discoverScrollY));
            }
        } else if (m) {
            refreshMine();
            if (pageMine instanceof android.widget.ScrollView) {
                final android.widget.ScrollView sc = (android.widget.ScrollView) pageMine;
                sc.post(() -> sc.scrollTo(0, mineScrollY));
            }
        } else if (s) {
            buildHotList();
        }
        hideKeyboard();
    }

    private void hideKeyboard() {
        try {
            android.view.inputmethod.InputMethodManager im =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null && searchInput != null) im.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
        } catch (Exception ignored) {}
    }

    private void tintNav(int iconId, int textId, boolean on) {
        int c = on ? Ui.accentForCurrent(this) : Ui.DIM;
        android.widget.ImageView iv = findViewById(iconId);
        iv.setColorFilter(c);
        iv.setScaleX(on ? 1.15f : 1f);
        iv.setScaleY(on ? 1.15f : 1f);
        TextView tv = findViewById(textId);
        tv.setTextColor(c);
        tv.setTypeface(null, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
    }

    /** 进入列表页（隐藏发现头部/搜索/我的） */
    private void showListPage(String title) {
        if (backStack.size() >= 12) backStack.removeLast();
        backStack.push(captureScreen());
        cancelActiveSearch();
        showListSkeleton(false);
        chartSeq++;
        pageDiscover.setVisibility(View.GONE);
        pageList.setVisibility(View.VISIBLE);
        pageSearch.setVisibility(View.GONE);
        pageMine.setVisibility(View.GONE);
        if (searchBar != null) searchBar.setVisibility(View.VISIBLE);
        statusText.setVisibility(View.VISIBLE);
        clearStatusAction();
        statusText.setText("");
        ((TextView) findViewById(R.id.listTitle)).setText(title);
        View listAction = findViewById(R.id.listAction);
        if (listAction != null) listAction.setVisibility(View.GONE);
        currentPage = "list";
        tintNav(R.id.navDiscoverIcon, R.id.navDiscoverText, false);
        tintNav(R.id.navSearchIcon, R.id.navSearchText, false);
        tintNav(R.id.navMineIcon, R.id.navMineText, false);
        hideKeyboard();
    }

    /** 发现页：最近播放预览（静态行，整页可滚动） */
    private void loadDiscover() {
        tab = "discover";
        new Thread(() -> {
            JSONArray a = Store.history();
            final List<Track> out = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) out.add(Track.fromJson(a.optJSONObject(i)));
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !"discover".equals(currentPage)) return;
                currentList.clear();
                currentList.addAll(out);
                fillRecent(out);
            });
        }).start();
        loadTodayPicks();
        loadCharts();
        preloadShelfCards(false);
    }

    private Sources.PlaylistInfo loadShelfCache(android.content.SharedPreferences sp, String keyword) {
        try {
            String raw = sp.getString("shelf_cache_v2_" + keyword, "");
            if (raw == null || raw.isEmpty()) return null;
            JSONObject o = new JSONObject(raw);
            if (!Recommend.dayKey().equals(o.optString("day"))) return null;
            Sources.PlaylistInfo info = new Sources.PlaylistInfo();
            info.id = o.optString("id");
            info.name = o.optString("name");
            info.cover = o.optString("cover");
            info.trackCount = o.optInt("trackCount");
            info.playCount = o.optLong("playCount");
            return info.name.isEmpty() ? null : info;
        } catch (Exception e) { return null; }
    }

    private void saveShelfCache(android.content.SharedPreferences sp, String keyword, Sources.PlaylistInfo info) {
        if (info == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("day", Recommend.dayKey());
            o.put("id", info.id);
            o.put("name", info.name);
            o.put("cover", info.cover);
            o.put("trackCount", info.trackCount);
            o.put("playCount", info.playCount);
            sp.edit().putString("shelf_cache_v2_" + keyword, o.toString()).apply();
        } catch (Exception ignored) {}
    }

    private void setShelfLoading(int cardId, boolean loading) {
        View card = findViewById(cardId);
        if (card == null) return;
        android.animation.ObjectAnimator old = shelfPulse.remove(cardId);
        if (old != null) old.cancel();
        if (loading) {
            card.setAlpha(0.62f);
            android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofFloat(card, "alpha", 0.42f, 1f);
            a.setDuration(700);
            a.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            a.setRepeatMode(android.animation.ValueAnimator.REVERSE);
            a.start();
            shelfPulse.put(cardId, a);
        } else {
            card.setAlpha(1f);
        }
    }

    private void preloadShelfCards(boolean force) {
        final android.content.SharedPreferences sp = getSharedPreferences("yousheng", MODE_PRIVATE);
        for (int i = 0; i < SHELF_KEYWORDS.length && i < SHELF_CARD_IDS.length; i++) {
            final String kw = SHELF_KEYWORDS[i];
            final int cardId = SHELF_CARD_IDS[i];
            if (!force) {
                Sources.PlaylistInfo cached = loadShelfCache(sp, kw);
                if (cached != null) {
                    setShelfLoading(cardId, false);
                    updateShelfCard(cardId, cached);
                    continue;
                }
            }
            if (!shelfFetching.add(kw)) continue;
            setShelfLoading(cardId, true);
            final int offset = force ? 1 + new java.util.Random().nextInt(12) : 0;
            new Thread(() -> {
                Sources.PlaylistInfo info = null;
                try { info = Sources.searchPlaylist(kw, offset); } catch (Throwable ignored) {}
                final Sources.PlaylistInfo fin = info;
                runOnUiThread(() -> {
                    shelfFetching.remove(kw);
                    if (isFinishing() || isDestroyed()) return;
                    setShelfLoading(cardId, false);
                    if (fin != null && fin.name != null && !fin.name.isEmpty()) {
                        saveShelfCache(sp, kw, fin);
                        updateShelfCard(cardId, fin);
                    }
                });
            }).start();
        }
    }

    /** 今日推荐：按天缓存；进入发现页时在后台准备，不阻塞滚动。 */
    private void loadTodayPicks() {
        final String day = Recommend.dayKey();
        if (day.equals(todayPickDay) && !todayPicks.isEmpty()) {
            updateHeroText();
            return;
        }
        if (todayLoading) return;
        todayLoading = true;
        updateHeroText();
        new Thread(() -> {
            final List<Track> picks = Recommend.daily(getApplicationContext(), false);
            runOnUiThread(() -> {
                todayLoading = false;
                if (isFinishing() || isDestroyed()) return;
                todayPickDay = day;
                todayPicks.clear();
                // 今日推荐用短批次（最多 12 首）；“每日推荐”页保留完整 30 首，避免两个入口完全重复
                todayPicks.addAll(picks.size() > 12 ? picks.subList(0, 12) : picks);
                updateHeroText();
            });
        }).start();
    }

    private void updateHeroText() {
        TextView hs = findViewById(R.id.heroSub);
        if (hs == null) return;
        if (!todayPicks.isEmpty()) {
            int n = Store.history().length();
            hs.setText((n > 0 ? "根据你最近听的 " + n + " 首歌生成" : "根据你的收藏与偏好生成")
                    + " · 今日 " + todayPicks.size() + " 首");
        } else if (todayLoading) {
            hs.setText("正在为你准备今日推荐…");
        } else {
            hs.setText("根据你的收藏与最近播放挑选 · 点击生成");
        }
    }

    private void onHeroClick() {
        if (!todayPicks.isEmpty()) {
            playList(todayPicks, 0);
            Toast.makeText(this, "开始播放今日推荐 " + todayPicks.size() + " 首", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, todayLoading ? "正在准备今日推荐，请稍候…" : "正在为你准备今日推荐…", Toast.LENGTH_SHORT).show();
        if (!todayLoading) loadTodayPicks();
    }

    private void showChartPicker() {
        final String[] names = {"热歌榜", "新歌榜", "飙升榜", "原创榜", "电音榜",
                "ACG榜", "中文说唱榜", "古典榜"};
        final int[] ids = {3778678, 3779629, 19723756, 2884035, 1978921795,
                71385702, 991319590, 71384707};
        OptionSheet.show(this, "排行榜", java.util.Arrays.asList(names), -1, which -> {
            if (which >= 0 && which < ids.length) openChart(ids[which], names[which]);
        });
    }

    /** 私人 FM：今日推荐/榜单作种子，队列快播完时 MusicService 自动按歌手续播。 */
    /** 唱片架卡片：按关键词找一张真实的网易云公开歌单，加载它的曲目。 */
    private void openShelf(final String keyword) {
        openShelf(keyword, 0);
    }

    private void openShelf(final String keyword, final int cardId) {
        showListPage(keyword);
        final int seq = ++searchSeq;
        currentList.clear();
        adapter.setData(currentList);
        statusText.setText("正在挑选「" + keyword + "」歌单…");
        new Thread(() -> {
            final Sources.PlaylistInfo info = Sources.searchPlaylist(keyword);
            final List<Track> out = new ArrayList<>();
            if (info != null) {
                try {
                    List<Track> all = Sources.importNeteasePlaylist(info.id, 60);
                    int max = Math.min(60, all.size());
                    out.addAll(all.subList(0, max));
                } catch (Exception ignored) {}
            }
            runOnUiThread(() -> {
                if (seq != searchSeq || isFinishing() || isDestroyed()) return;
                if (info == null || out.isEmpty()) {
                    statusText.setText("没有找到这个分类的歌单，请稍后重试");
                    return;
                }
                ((TextView) findViewById(R.id.listTitle)).setText(info.name);
                updateShelfCard(cardId, info);
                tab = "shelf";
                currentList.clear();
                currentList.addAll(out);
                showList(currentList);
                boolean cut = info.trackCount > out.size();
                statusText.setText("网易云歌单 · " + (cut ? "展示前 " + out.size() : out.size()) + " 首"
                        + (info.trackCount > 0 ? "（歌单共 " + info.trackCount + " 首）" : ""));
            });
        }).start();
    }

    private void updateShelfCard(int cardId, Sources.PlaylistInfo info) {
        if (cardId == 0 || info == null) return;
        View card = findViewById(cardId);
        if (!(card instanceof LinearLayout) || ((LinearLayout) card).getChildCount() == 0) return;
        LinearLayout ll = (LinearLayout) card;
        View child = ll.getChildAt(0);
        if (child instanceof TextView) {
            String title = info.name == null || info.name.isEmpty() ? "精选歌单" : info.name;
            long pc = info.playCount;
            String plays;
            if (pc >= 100000000L) plays = String.format(java.util.Locale.US, "%.1f亿", pc / 100000000.0);
            else if (pc >= 10000L) plays = String.format(java.util.Locale.US, "%.1f万", pc / 10000.0);
            else plays = String.valueOf(pc);
            TextView titleView = (TextView) child;
            titleView.setText(title);
            titleView.setMaxLines(2);
            titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            titleView.setTextSize(14.5f);
            titleView.setLineSpacing(2f, 1f);
            TextView meta;
            if (ll.getChildCount() > 1 && ll.getChildAt(1) instanceof TextView) {
                meta = (TextView) ll.getChildAt(1);
            } else {
                meta = new TextView(this);
                meta.setTextSize(10.5f);
                meta.setSingleLine(true);
                meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
                meta.setTextColor(0xE6FFFFFF);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                mlp.topMargin = Math.round(3 * getResources().getDisplayMetrics().density);
                meta.setLayoutParams(mlp);
                ll.addView(meta);
            }
            meta.setText((info.trackCount > 0 ? info.trackCount + "首 · " : "") + plays);
        }
        if (info.cover != null && !info.cover.isEmpty()) {
            int radius = Math.round(14 * getResources().getDisplayMetrics().density);
            CoverLoader.loadCardBackground(card, info.cover, radius, 0x66000000);
        }
    }

    private void startFm() {
        Toast.makeText(this, "正在开启私人 FM…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final List<Track> list = Recommend.initialFm(getApplicationContext());
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (service == null) {
                    Toast.makeText(this, "播放服务尚未就绪，请稍后再试", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (list.isEmpty()) {
                    Toast.makeText(this, "暂时没有可播放的推荐", Toast.LENGTH_SHORT).show();
                    return;
                }
                service.startFm(list, 0);
                Toast.makeText(this, "私人 FM 已开启，播完会自动续歌", Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    private void loadCharts() {
        if (chartsLoading) return;
        if (!chartCache.isEmpty()) { renderChartSubs(); return; }
        chartsLoading = true;
        new Thread(() -> {
            int[] ids = {3778678, 3779629, 19723756};
            for (int id : ids) {
                List<Track> list = Sources.fetchChart(id);
                if (!list.isEmpty()) chartCache.put(id, list);
            }
            chartsLoading = false;
            runOnUiThread(this::renderChartSubs);
        }).start();
    }

    private void renderChartSubs() {
        int[][] map = {{R.id.rank1Sub, 3778678}, {R.id.rank2Sub, 3779629}, {R.id.rank3Sub, 19723756}};
        for (int[] m : map) {
            TextView tv = findViewById(m[0]);
            List<Track> l = chartCache.get(m[1]);
            if (tv != null && l != null && !l.isEmpty()) {
                Track t0 = l.get(0);
                String s = "TOP1 " + t0.title + (t0.artist == null || t0.artist.isEmpty() ? "" : " - " + t0.artist);
                if (s.length() > 18) s = s.substring(0, 18) + "…";
                tv.setText(s);
            }
        }
    }

    private void openChart(final int id, final String title) {
        List<Track> cached = chartCache.get(id);
        showListPage(title);
        tab = "chart";
        if (cached != null && !cached.isEmpty()) {
            currentList.clear();
            currentList.addAll(cached);
            showList(currentList);
            statusText.setText("网易云 · " + title + " · " + cached.size() + " 首");
            return;
        }
        currentList.clear();
        adapter.setData(currentList);
        final int seq = ++chartSeq;
        statusText.setText("正在加载" + title + "…");
        new Thread(() -> {
            final List<Track> list = Sources.fetchChart(id);
            if (!list.isEmpty()) chartCache.put(id, list);
            runOnUiThread(() -> {
                if (seq != chartSeq || isFinishing() || isDestroyed()) return;
                if (list.isEmpty()) {
                    statusText.setText("加载失败，请检查网络后重试");
                    return;
                }
                currentList.clear();
                currentList.addAll(list);
                showList(currentList);
                statusText.setText("网易云 · " + title + " · " + list.size() + " 首");
            });
        }).start();
    }

    private void fillRecent(List<Track> list) {
        if (discoverRecent == null) return;
        discoverRecent.removeAllViews();
        View empty = findViewById(R.id.discoverEmpty);
        if (empty != null) empty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
        float den = getResources().getDisplayMetrics().density;
        int max = Math.min(5, list.size());
        for (int i = 0; i < max; i++) {
            final int idx = i;
            Track t = list.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, (int) (8 * den), 0, (int) (8 * den));
            row.setBackgroundResource(R.drawable.bg_row);

            android.widget.ImageView iv = new android.widget.ImageView(this);
            int sz = (int) (44 * den);
            iv.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
            iv.setBackgroundResource(R.drawable.bg_cover);
            CoverLoader.load(iv, t);
            row.addView(iv);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding((int) (12 * den), 0, 0, 0);
            col.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView title = new TextView(this);
            title.setText(t.title);
            title.setTextColor(Ui.color(this, R.color.text));
            title.setTextSize(15);
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);

            TextView sub = new TextView(this);
            sub.setText(t.artist == null || t.artist.isEmpty() ? "未知歌手" : t.artist);
            sub.setTextColor(Ui.color(this, R.color.text_dim));
            sub.setTextSize(12);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);

            col.addView(title);
            col.addView(sub);
            row.addView(col);

            row.setOnClickListener(v -> playList(currentList, idx));
            discoverRecent.addView(row);
        }
    }

    private void refreshMine() {
        if (mineEntries == null && favCount == null) return;
        new Thread(() -> {
            final int favN = Store.favorites().length();
            final int histN = Store.history().length();
            final JSONArray pls = Store.playlistSummaries();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (favCount != null) favCount.setText(favN + " 首");
                TextView sub = findViewById(R.id.profileSub);
                if (sub != null) sub.setText("由声 · 本地模式 · 收藏 " + favN + " 首 · 历史 " + histN + " 条");
                String nick = getSharedPreferences("yousheng", MODE_PRIVATE)
                        .getString("local_nickname", "本地用户");
                TextView pn = findViewById(R.id.profileName);
                if (pn != null) pn.setText(nick);
                TextView pa = findViewById(R.id.profileAvatar);
                if (pa != null) {
                    String first = nick.trim().isEmpty() ? "由" : nick.trim().substring(0, 1).toUpperCase(java.util.Locale.ROOT);
                    pa.setText(first);
                }
                if (mineEntries == null) return;
                mineEntries.removeAllViews();
                float den = getResources().getDisplayMetrics().density;
                if (pls.length() == 0) {
                    TextView tv = new TextView(this);
                    tv.setText("还没有歌单，在歌曲上长按可加入歌单");
                    tv.setTextColor(Ui.color(this, R.color.text_dim));
                    tv.setTextSize(12);
                    tv.setPadding(0, (int) (8 * den), 0, (int) (8 * den));
                    mineEntries.addView(tv);
                    return;
                }
                for (int i = 0; i < pls.length() && i < 8; i++) {
                    JSONObject o = pls.optJSONObject(i);
                    if (o == null) continue;
                    final int id = o.optInt("id");
                    int n = o.optInt("count", 0);
                    String nm = o.optString("name");
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                    row.setPadding(0, (int) (8 * den), 0, (int) (8 * den));
                    row.setBackgroundResource(R.drawable.bg_row);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = (int) (6 * den);
                    row.setLayoutParams(rlp);
                    TextView badge = new TextView(this);
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams((int) (32 * den), (int) (32 * den));
                    badge.setLayoutParams(blp);
                    badge.setGravity(android.view.Gravity.CENTER);
                    badge.setBackgroundResource(R.drawable.bg_avatar);
                    badge.setTextColor(0xFFFFFFFF);
                    badge.setTextSize(13);
                    badge.setText(nm.isEmpty() ? "♪" : nm.substring(0, 1).toUpperCase(java.util.Locale.ROOT));
                    row.addView(badge);
                    TextView tv = new TextView(this);
                    tv.setText(nm + "  ·  " + n + " 首");
                    tv.setTextColor(Ui.color(this, R.color.text));
                    tv.setTextSize(14);
                    tv.setSingleLine(true);
                    tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                    tlp.leftMargin = (int) (10 * den);
                    tv.setLayoutParams(tlp);
                    row.addView(tv);
                    TextView arrow = new TextView(this);
                    arrow.setText("›");
                    arrow.setTextColor(Ui.color(this, R.color.text_dim));
                    arrow.setTextSize(20);
                    row.addView(arrow);
                    row.setOnClickListener(v -> loadPlaylist(id));
                    mineEntries.addView(row);
                }
            });
        }).start();
    }

    /** 每日推荐：当天固定一批，多源搜索 + 榜单兜底，结果缓存到本地。 */
    private void showDaily() {
        showListPage("每日推荐");
        tab = "daily";
        currentList.clear();
        adapter.setData(currentList);
        loadDailyList(false);
    }

    private void loadDailyList(final boolean force) {
        final int seq = ++searchSeq;
        statusText.setClickable(false);
        statusText.setOnClickListener(null);
        statusText.setText(force ? "正在换一批…" : "正在准备每日推荐…");
        new Thread(() -> {
            final List<Track> out = Recommend.daily(getApplicationContext(), force);
            runOnUiThread(() -> {
                if (seq != searchSeq || isFinishing() || isDestroyed()) return;
                if (out.isEmpty()) {
                    statusText.setText("推荐准备失败，请检查网络后重试");
                    return;
                }
                currentList.clear();
                currentList.addAll(out);
                showList(currentList);
                statusText.setText("每日推荐 " + out.size() + " 首 · 点此换一批");
                statusText.setClickable(true);
                statusText.setOnClickListener(v -> loadDailyList(true));
            });
        }).start();
    }

    /** 备份与恢复 */
    private void showBackupDialog() {
        String[] items = {"导出备份到文件", "从备份文件恢复"};
        OptionSheet.show(this, "备份与恢复", java.util.Arrays.asList(items), -1, which -> {
            final java.io.File dir = new java.io.File(getExternalFilesDir(null), "backup");
            if (!dir.exists()) dir.mkdirs();
            final java.io.File f = new java.io.File(dir, "yousheng_backup.json");
            new Thread(() -> {
                if (which == 0) {
                    try {
                        java.io.FileOutputStream out = new java.io.FileOutputStream(f);
                        out.write(Store.exportAll().getBytes("UTF-8"));
                        out.close();
                        runOnUiThread(() -> Toast.makeText(this,
                                "已备份到：" + f.getAbsolutePath(), Toast.LENGTH_LONG).show());
                    } catch (Exception e) {
                        runOnUiThread(() -> Toast.makeText(this,
                                "备份失败：" + e.getMessage(), Toast.LENGTH_SHORT).show());
                    }
                } else {
                    if (!f.exists()) {
                        runOnUiThread(() -> Toast.makeText(this,
                                "没有找到备份文件：" + f.getAbsolutePath(), Toast.LENGTH_LONG).show());
                        return;
                    }
                    try {
                        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                        java.io.FileInputStream in = new java.io.FileInputStream(f);
                        byte[] buf = new byte[8192]; int n;
                        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                        in.close();
                        final String msg = Store.importAll(new String(bos.toByteArray(), "UTF-8"));
                        runOnUiThread(() -> {
                            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                            refreshMine();
                        });
                    } catch (Exception e) {
                        runOnUiThread(() -> Toast.makeText(this, "恢复失败", Toast.LENGTH_SHORT).show());
                    }
                }
            }).start();
        });
    }

    private void doQuickSearch(String kw) {
        searchInput.setText(kw);
        showPage("search");
        doSearch();
    }

    private void playRandom() {
        if (currentList.isEmpty()) { Toast.makeText(this, "先搜索或播放几首歌", Toast.LENGTH_SHORT).show(); return; }
        int i = (int) (Math.random() * currentList.size());
        playList(currentList, i);
    }

    private void buildHotList() {
        String[] hot = {"周杰伦", "林俊杰", "邓紫棋", "陈奕迅", "薛之谦",
                "毛不易", "告五人", "王心凌", "汪苏泷", "李荣浩"};
        if (hotList == null) return;
        hotList.removeAllViews();
        final float den = getResources().getDisplayMetrics().density;
        JSONArray hist = Store.searchHistory();
        if (hist.length() > 0) {
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(android.view.Gravity.CENTER_VERTICAL);
            head.setPadding(0, (int) (10 * den), 0, (int) (4 * den));
            TextView hh = new TextView(this);
            hh.setText("搜索历史");
            hh.setTextColor(Ui.color(this, R.color.text_dim));
            hh.setTextSize(12);
            hh.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(hh);
            TextView clear = new TextView(this);
            clear.setText("清空");
            clear.setTextColor(Ui.color(this, R.color.accent));
            clear.setTextSize(12);
            clear.setPadding((int) (10 * den), (int) (4 * den), 0, (int) (4 * den));
            clear.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("清空搜索历史？")
                    .setPositiveButton("清空", (d, w) -> new Thread(() -> {
                        Store.clearSearchHistory();
                        runOnUiThread(MainActivity.this::buildHotList);
                    }).start())
                    .setNegativeButton("取消", null).show());
            head.addView(clear);
            hotList.addView(head);

            android.widget.GridLayout grid = new android.widget.GridLayout(this);
            grid.setColumnCount(2);
            for (int i = 0; i < Math.min(hist.length(), 8); i++) {
                final String hk = hist.optString(i);
                TextView chip = new TextView(this);
                chip.setText(hk);
                chip.setTextColor(Ui.color(this, R.color.text));
                chip.setTextSize(13);
                chip.setSingleLine(true);
                chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
                chip.setGravity(android.view.Gravity.CENTER);
                chip.setBackgroundResource(R.drawable.bg_chip);
                chip.setPadding((int) (10 * den), (int) (9 * den), (int) (10 * den), (int) (9 * den));
                android.widget.GridLayout.LayoutParams glp = new android.widget.GridLayout.LayoutParams();
                glp.width = 0;
                glp.columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f);
                int m = (int) (3 * den);
                glp.setMargins(m, m, m, m);
                chip.setLayoutParams(glp);
                chip.setOnClickListener(v -> doQuickSearch(hk));
                chip.setOnLongClickListener(v -> {
                    new AlertDialog.Builder(this).setTitle("删除搜索历史").setMessage(hk)
                            .setPositiveButton("删除", (d, w) -> new Thread(() -> {
                                Store.removeSearchHistory(hk);
                                runOnUiThread(MainActivity.this::buildHotList);
                            }).start())
                            .setNegativeButton("取消", null).show();
                    return true;
                });
                grid.addView(chip);
            }
            hotList.addView(grid);
        }
        TextView hotTitle = new TextView(this);
        hotTitle.setText("热门搜索");
        hotTitle.setTextColor(Ui.color(this, R.color.text_dim));
        hotTitle.setTextSize(12);
        hotTitle.setPadding(0, (int) (16 * den), 0, (int) (4 * den));
        hotList.addView(hotTitle);

        android.widget.GridLayout hgrid = new android.widget.GridLayout(this);
        hgrid.setColumnCount(2);
        for (int idx = 0; idx < hot.length; idx++) {
            final int i = idx;
            TextView chip = new TextView(this);
            chip.setText((i + 1) + "   " + hot[i]);
            chip.setTextColor(i < 3 ? Ui.color(this, R.color.accent) : Ui.color(this, R.color.text));
            chip.setTextSize(13);
            chip.setSingleLine(true);
            chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setBackgroundResource(R.drawable.bg_chip);
            chip.setPadding((int) (10 * den), (int) (9 * den), (int) (10 * den), (int) (9 * den));
            android.widget.GridLayout.LayoutParams glp = new android.widget.GridLayout.LayoutParams();
            glp.width = 0;
            glp.columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f);
            int m = (int) (3 * den);
            glp.setMargins(m, m, m, m);
            chip.setLayoutParams(glp);
            chip.setOnClickListener(v -> doQuickSearch(hot[i]));
            hgrid.addView(chip);
        }
        hotList.addView(hgrid);
    }

    private void buildMinePage() {
        String[] names = {"最近播放", "本地音乐", "下载管理",
                "我的歌单", "备份与恢复", "设置"};
        int[] icons = {R.drawable.ic_clock, R.drawable.ic_local, R.drawable.ic_download,
                R.drawable.ic_playlist, R.drawable.ic_update, R.drawable.ic_settings};
        if (mineGrid == null) return;
        mineGrid.removeAllViews();
        float den = getResources().getDisplayMetrics().density;
        for (int row = 0; row < (names.length + 3) / 4; row++) {
            LinearLayout rowL = new LinearLayout(this);
            rowL.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 4; col++) {
                final int idx = row * 4 + col;
                if (idx >= names.length) {
                    View ph = new View(this);
                    ph.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
                    rowL.addView(ph);
                    continue;
                }
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
                cell.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                cell.setPadding(0, (int) (12 * den), 0, (int) (12 * den));

                android.widget.ImageView iv = new android.widget.ImageView(this);
                int sz = (int) (40 * den);
                iv.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
                iv.setBackgroundResource(R.drawable.bg_round_red);
                int pad = (int) (10 * den);
                iv.setPadding(pad, pad, pad, pad);
                iv.setImageResource(icons[idx]);
                cell.addView(iv);

                TextView tv = new TextView(this);
                tv.setText(names[idx]);
                tv.setTextColor(Ui.color(this, R.color.text_dim));
                tv.setTextSize(11);
                tv.setPadding(0, (int) (8 * den), 0, 0);
                tv.setGravity(android.view.Gravity.CENTER);
                tv.setLayoutParams(new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                cell.addView(tv);

                cell.setOnClickListener(v -> onMineEntry(idx));
                rowL.addView(cell);
            }
            mineGrid.addView(rowL);
        }
    }

    private void onMineEntry(int idx) {
        switch (idx) {
            case 0: showHistory(); break;
            case 1: showLocal(); break;
            case 2: showDownloads(); break;
            case 3: showPlaylists(); break;
            case 4: showBackupDialog(); break;
            case 5: startActivity(new Intent(this, SettingsActivity.class)); break;
        }
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Ui.applyReadableWidth(this, 720);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String sc = intent == null ? null : intent.getStringExtra("shortcut");
        if (sc != null) {
            if ("search".equals(sc)) showPage("search");
            else if ("daily".equals(sc)) showDaily();
            else if ("queue".equals(sc)) startActivity(new Intent(this, QueueActivity.class));
        }
        if (intent != null && "discover".equals(intent.getStringExtra("open_page"))) {
            backStack.clear();
            showPage("discover");
        }
    }

    @Override protected void onPause() {
        super.onPause();
        npHandler.removeCallbacks(npTick);
        try {
            getSharedPreferences("yousheng", MODE_PRIVATE).edit()
                    .putString("ui_last_page", ("search".equals(currentPage) || "mine".equals(currentPage))
                            ? currentPage : "discover")
                    .putString("ui_last_keyword", searchInput == null ? "" : searchInput.getText().toString())
                    .apply();
        } catch (Exception ignored) {}
    }

    @Override protected void onResume() {
        super.onResume();
        UpdateManager.maybeInstallPending(this);
        UpdateManager.autoCheck(this);
        updateSearchHint();
        if (service != null) service.addListener(this);
        npHandler.removeCallbacks(npTick);
        npHandler.post(npTick);
        retintNav();
        if (adapter != null) adapter.notifyDataSetChanged();
        if ("mine".equals(currentPage)) refreshMine();
    }

    @Override public void onTrackChanged(Track t) {
        if (t != null) Ui.rememberSource(this, t.source);
        runOnUiThread(() -> {
            refreshNowPlaying();
            int c = Ui.accentForCurrent(this);
            if ("search".equals(currentPage)) tintNav(R.id.navSearchIcon, R.id.navSearchText, true);
            else if ("mine".equals(currentPage)) tintNav(R.id.navMineIcon, R.id.navMineText, true);
            else tintNav(R.id.navDiscoverIcon, R.id.navDiscoverText, true);
        });
    }
    @Override public void onStateChanged() { runOnUiThread(this::refreshNowPlaying); }

    @Override public void onPlaybackError(Track t, String message) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            String title = (t == null || t.title == null || t.title.isEmpty()) ? "" : "《" + t.title + "》";
            Toast.makeText(this, title + "播放失败：" + message, Toast.LENGTH_LONG).show();
        });
    }

    @Override public void onBackPressed() {
        if ("list".equals(currentPage) && !backStack.isEmpty()) {
            restoreScreen(backStack.pop());
            return;
        }
        if (!"discover".equals(currentPage)) { backStack.clear(); showPage("discover"); return; }
        super.onBackPressed();
    }

    @Override protected void onDestroy() {
        cancelActiveSearch();
        if (service != null) service.removeListener(this);
        if (bound) { unbindService(conn); bound = false; }
        super.onDestroy();
    }

    // ------------------------------------------------------------ 账号同步
    private static final String[] SYNC_SOURCES = {"netease", "bilibili", "qq", "kugou", "kuwo", "fivesing"};

    private void showAccountDialog() {
        String[] items = {
                "网易云音乐 · 登录并同步歌单/我喜欢/听歌记录",
                "哔哩哔哩 · 登录并同步收藏夹/观看记录",
                "QQ音乐 · 登录（保存登录态）",
                "酷狗音乐 · 登录（保存登录态）",
                "酷我音乐 · 登录（保存登录态）",
                "5sing · 登录（保存登录态）",
                "立即同步全部账号",
                "清除全部登录状态"
        };
        OptionSheet.show(this, "账号与同步", java.util.Arrays.asList(items), -1, which -> {
            if (which < SYNC_SOURCES.length) {
                Intent i = new Intent(this, LoginActivity.class);
                i.putExtra(LoginActivity.EXTRA_SOURCE, SYNC_SOURCES[which]);
                startActivityForResult(i, 99);
            } else if (which == SYNC_SOURCES.length) {
                doSync();
            } else {
                JSONObject c = Store.cookies();
                java.util.Iterator<String> it = c.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    Sources.COOKIES.remove(k);
                }
                SyncCenter.cancelSync();
                Store.setCookies(new JSONObject());
                Store.clearAllSyncState();
                LoginActivity.clearWebSession();
                statusText.setText("已清除登录状态");
            }
        });
    }

    private void doSync() {
        statusText.setText("正在同步账号数据…");
        SyncCenter.syncAll(report -> {
            statusText.setText(report.replace("\n", " · "));
            Toast.makeText(this, report, Toast.LENGTH_LONG).show();
            refreshMine();
        });
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 99) doSync();
    }
}
