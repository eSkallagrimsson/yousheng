package com.yousheng.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.graphics.Typeface;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class PlayerActivity extends AppCompatActivity implements MusicService.Listener {

    private TextView title, artist, source, pos, dur, lyric;
    private ScrollView lyricScroll;
    private ImageView cover;
    private SeekBar seek;
    private ImageView play, shuffle, repeat;
    private MusicService service;
    private boolean bound = false;
    private boolean dragging = false;
    private String lyricFor = "";
    private LyricSheet lyricSheet;
    private QueueSheet queueSheet;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView pSpeed, pTimer, pQuality;
    private String renderedTrackKey = "";
    private TextView pSources;
    private List<Track> altTracks = new ArrayList<>();
    private String altFor = "";
    private View playerFull, miniBar;
    private ImageView miniCover, miniPlay, pFav;
    private TextView miniTitle, miniArtist;
    private long manualLyricUntil = 0;
    private boolean collapsed = false;
    private boolean resumed = false;
    private String pendingPlaybackError = "";
    private int accent = Ui.DEFAULT_ACCENT;
    private String coverAccentFor = "";
    private int coverAccent = 0;
    private android.animation.ObjectAnimator spin;
    private boolean spinning = false;
    private int lrcOffset = 0;
    private boolean showTrans = false;
    private final java.util.Map<Integer, String> lrcTrans = new java.util.HashMap<>();
    private android.content.SharedPreferences prefs;

    // 歌词（LRC 解析后）
    private final List<Integer> lrcTime = new ArrayList<>();
    private final List<String> lrcText = new ArrayList<>();
    private int lrcIndex = -1;

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            service = ((MusicService.LocalBinder) b).getService();
            service.addListener(PlayerActivity.this);
            bound = true;
            render();
            String err = service.getLastError();
            Track cur = service.current();
            if (err != null && !err.isEmpty() && cur != null
                    && service.getLastErrorKey().equals(cur.key())) {
                queueOrShowPlaybackError("《" + cur.title + "》" + err);
            }
        }
        @Override public void onServiceDisconnected(ComponentName n) { bound = false; service = null; }
    };

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_player);
        title = findViewById(R.id.pTitle);
        artist = findViewById(R.id.pArtist);
        source = findViewById(R.id.pSource);
        pos = findViewById(R.id.pPos);
        dur = findViewById(R.id.pDur);
        lyric = findViewById(R.id.pLyric);
        lyricScroll = findViewById(R.id.pLyricScroll);
        cover = findViewById(R.id.pCover);
        seek = findViewById(R.id.pSeek);
        play = findViewById(R.id.pPlay);
        shuffle = findViewById(R.id.pShuffle);
        repeat = findViewById(R.id.pRepeat);
        pSpeed = findViewById(R.id.pSpeed);
        pTimer = findViewById(R.id.pTimer);
        pQuality = findViewById(R.id.pQuality);

        pSources = findViewById(R.id.pSources);
        pSources.setOnClickListener(v -> showAltSources());
        playerFull = findViewById(R.id.playerFull);
        miniBar = findViewById(R.id.miniBar);
        miniCover = findViewById(R.id.miniCover);
        miniPlay = findViewById(R.id.miniPlay);
        miniTitle = findViewById(R.id.miniTitle);
        miniArtist = findViewById(R.id.miniArtist);
        miniBar.setOnClickListener(v -> setCollapsed(false));
        miniPlay.setOnClickListener(v -> { if (service != null) service.toggle(); });
        findViewById(R.id.miniNext).setOnClickListener(v -> { if (service != null) service.next(); });
        final android.view.View.OnTouchListener swipeUp = new android.view.View.OnTouchListener() {
            float sy = 0, sx = 0;
            @Override public boolean onTouch(android.view.View v, android.view.MotionEvent e) {
                int a = e.getActionMasked();
                if (a == android.view.MotionEvent.ACTION_DOWN) {
                    sy = e.getY(); sx = e.getX();
                } else if (a == android.view.MotionEvent.ACTION_UP) {
                    float dy = sy - e.getY();
                    if (dy > 60 && Math.abs(e.getX() - sx) < dy * 2) setCollapsed(true);
                    else v.performClick();
                }
                return true;
            }
        };
        android.view.View swipeArea = findViewById(R.id.pSwipeArea);
        if (swipeArea != null) swipeArea.setOnTouchListener(swipeUp);
        cover.setOnTouchListener(swipeUp);
        title.setOnTouchListener(swipeUp);
        artist.setOnTouchListener(swipeUp);
        source.setOnTouchListener(swipeUp);
        prefs = getSharedPreferences("yousheng", MODE_PRIVATE);
        lrcOffset = prefs.getInt("lrc_offset", 0);
        showTrans = prefs.getBoolean("lyric_translation", false);

        findViewById(R.id.pMore).setOnClickListener(v -> showMoreDialog());
        pFav = findViewById(R.id.pFav);
        if (pFav != null) pFav.setOnClickListener(v -> {
            Track now = service != null ? service.current() : null;
            if (now == null) return;
            boolean on = Store.toggleFavorite(now);
            Toast.makeText(this, on ? "已收藏" : "已取消收藏", Toast.LENGTH_SHORT).show();
            if (!on) UndoBar.show(this, "已取消收藏", () -> { Store.toggleFavorite(now); render(); });
            bounce(pFav);
            try { pFav.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
            render();
        });
        View dl = findViewById(R.id.pDownload);
        if (dl != null) dl.setOnClickListener(v -> downloadTrack(service != null ? service.current() : null));
        View sh = findViewById(R.id.pShare);
        if (sh != null) sh.setOnClickListener(v -> shareLyricCard());
        title.setOnLongClickListener(v -> { shareLyricCard(); return true; });
        lyric.setOnLongClickListener(v -> { shareLyricCard(); return true; });
        source.setOnLongClickListener(v -> { showEqualizer(); return true; });
        if (lyricScroll != null) lyricScroll.setOnScrollChangeListener((v, sx, sy, oldX, oldY) ->
                manualLyricUntil = System.currentTimeMillis() + 4000);
        lyric.setOnTouchListener(new View.OnTouchListener() {
            float dx, dy;
            long downAt;
            @Override public boolean onTouch(View v, android.view.MotionEvent e) {
                int a = e.getActionMasked();
                if (a == android.view.MotionEvent.ACTION_DOWN) {
                    dx = e.getX(); dy = e.getY(); downAt = System.currentTimeMillis();
                } else if (a == android.view.MotionEvent.ACTION_UP) {
                    if (Math.abs(e.getX() - dx) < 18 && Math.abs(e.getY() - dy) < 18
                            && System.currentTimeMillis() - downAt < 450 && service != null
                            && lyric.getLayout() != null && !lrcTime.isEmpty()) {
                        int line = lyric.getLayout().getLineForVertical((int) e.getY());
                        if (line >= 0 && line < lrcTime.size()) {
                            manualLyricUntil = 0;
                            v.performClick();
                            service.seekTo(lrcTime.get(line));
                            Toast.makeText(PlayerActivity.this, "已跳转到选中的歌词", Toast.LENGTH_SHORT).show();
                            return true;
                        }
                    }
                }
                return false;
            }
        });

        spin = android.animation.ObjectAnimator.ofFloat(cover, "rotation", 0f, 360f);
        spin.setDuration(12000);
        spin.setInterpolator(new android.view.animation.LinearInterpolator());
        spin.setRepeatCount(android.animation.ValueAnimator.INFINITE);

        findViewById(R.id.pBack).setOnClickListener(v -> finish());
        shuffle.setOnClickListener(v -> {
            if (service == null) return;
            service.setShuffle(!service.shuffle);
            syncModes();
        });
        repeat.setOnClickListener(v -> {
            if (service == null) return;
            service.setRepeat((service.repeat + 1) % 3);
            syncModes();
        });
        findViewById(R.id.pPrev).setOnClickListener(v -> { if (service != null) service.prev(); });
        play.setOnClickListener(v -> { if (service != null) service.toggle(); });
        findViewById(R.id.pNext).setOnClickListener(v -> { if (service != null) service.next(); });

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {}
            @Override public void onStartTrackingTouch(SeekBar s) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                if (service != null) service.seekTo(s.getProgress());
            }
        });

        bindService(new Intent(this, MusicService.class), conn, Context.BIND_AUTO_CREATE);
        handler.post(tick);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (service != null) {
                int p = service.getPosition();
                int d = service.getDuration();
                pos.setText(fmt(p / 1000));
                dur.setText(fmt(d / 1000));
                if (!dragging && d > 0) {
                    seek.setMax(d);
                    seek.setProgress(p);
                }
                play.setImageResource(service.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
                if (miniPlay != null) miniPlay.setImageResource(service.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
                boolean playing = service.isPlaying();
                if (spin != null) {
                    if (playing && !spinning) { spin.start(); spinning = true; }
                    else if (!playing && spinning) { spin.pause(); spinning = false; }
                }
                highlightLyric(p);
                updateSpeedLabel();
                updateTimerLabel();
            }
            handler.postDelayed(this, 400);
        }
    };

    private void bounce(View v) {
        if (v == null) return;
        v.animate().scaleX(1.22f).scaleY(1.22f).setDuration(90).withEndAction(() ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()).start();
    }

    private void updateMini(Track t) {
        if (t == null) return;
        if (miniTitle != null) miniTitle.setText(t.title);
        if (miniArtist != null) {
            String st = service != null ? service.getPlaybackStatusLabel() : "";
            miniArtist.setText(t.artist + (service != null && service.isFmMode() ? " · FM 模式" : "")
                    + (st.isEmpty() ? "" : " · " + st));
        }
        if (miniCover != null) CoverLoader.load(miniCover, t);
    }

    private void setCollapsed(boolean c) {
        if (collapsed == c) return;
        collapsed = c;
        if (c) {
            if (playerFull != null) {
                playerFull.animate().alpha(0f).setDuration(120).withEndAction(() -> {
                    if (playerFull != null) { playerFull.setVisibility(View.GONE); playerFull.setAlpha(1f); }
                }).start();
            }
            if (miniBar != null) {
                miniBar.setAlpha(0f);
                miniBar.setVisibility(View.VISIBLE);
                miniBar.animate().alpha(1f).setDuration(180).start();
            }
            if (service != null && service.current() != null) updateMini(service.current());
        } else {
            if (playerFull != null) {
                playerFull.setAlpha(0f);
                playerFull.setVisibility(View.VISIBLE);
                playerFull.animate().alpha(1f).setDuration(180).start();
            }
            if (miniBar != null) {
                miniBar.animate().alpha(0f).setDuration(120).withEndAction(() -> {
                    if (miniBar != null) { miniBar.setVisibility(View.GONE); miniBar.setAlpha(1f); }
                }).start();
            }
        }
    }

    @Override public void onBackPressed() {
        if (collapsed) { setCollapsed(false); return; }
        super.onBackPressed();
    }

    private void syncModes() {
        if (service == null) return;
        tint(shuffle, service.shuffle);
        repeat.setImageResource(service.repeat == 2
                ? R.drawable.ic_repeat_one : R.drawable.ic_repeat);
        tint(repeat, service.repeat != 0);
    }

    private void tint(ImageView v, boolean on) {
        v.setColorFilter(on ? accent : Ui.DIM);
    }

    private void render() {
        if (service == null) return;
        Track t = service.current();
        syncModes();
        if (t == null) return;
        title.setText(t.title);
        artist.setText(t.artist);
        if (lyricSheet != null && lyricSheet.isShowing()) lyricSheet.setTrackTitle(t.title);
        if (!t.key().equals(renderedTrackKey)) {
            renderedTrackKey = t.key();
            cover.setAlpha(0.25f);
            cover.setScaleX(0.94f);
            cover.setScaleY(0.94f);
            cover.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).start();
            title.setAlpha(0.45f);
            title.animate().alpha(1f).setDuration(200).start();
        }
        String streamLabel = service.getStreamLabel();
        boolean belowPref = service.isStreamBelowPreferredQuality();
        String waitState = service.getPlaybackStatusLabel();
        source.setText(Ui.sourceName(t.source) + (streamLabel.isEmpty() ? "" : " · " + streamLabel)
                + (belowPref ? " · 低于偏好" : "")
                + (service.isFmMode() ? " · FM 模式" : "")
                + (waitState.isEmpty() ? "" : " · " + waitState));
        if (pQuality != null) {
            int pref = Sources.getQualityPref();
            String q = (service.getStreamLabel() == null || service.getStreamLabel().isEmpty())
                    ? (pref == 0 ? "标准" : (pref == 2 ? "无损" : "高品"))
                    : (streamLabel.length() > 12 ? streamLabel.substring(0, 12) : streamLabel);
            pQuality.setText("音质：" + q);
        }
        pSources.setVisibility(View.GONE);
        if (!t.key().equals(altFor)) { altFor = t.key(); altTracks.clear(); loadAltSources(t); }
        final String cv = t.cover;
        CoverLoader.load(cover, t);
        // 平台配色：当前歌曲音源的主题色
        updateMini(t);
        final String colorKey = t.key();
        if (!colorKey.equals(coverAccentFor)) {
            coverAccentFor = colorKey;
            coverAccent = 0;
            if (t.cover != null && !t.cover.isEmpty()) {
                CoverLoader.dominantColor(t.cover, color -> runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || service == null
                            || service.current() == null || !colorKey.equals(service.current().key())) return;
                    float[] hsl = new float[3];
                    androidx.core.graphics.ColorUtils.colorToHSL(color, hsl);
                    hsl[1] = Math.max(0.45f, Math.min(0.78f, hsl[1]));
                    hsl[2] = Math.max(0.42f, Math.min(0.62f, hsl[2]));
                    coverAccent = androidx.core.graphics.ColorUtils.HSLToColor(hsl);
                    render();
                }));
            }
        }
        accent = (colorKey.equals(coverAccentFor) && coverAccent != 0)
                ? coverAccent : Ui.playerAccent(this, t.source);
        if (pQuality != null) pQuality.setTextColor(accent);
        android.view.View glow = findViewById(R.id.pGlow);
        if (glow != null && glow.getBackground() != null) {
            glow.getBackground().mutate().setColorFilter(new android.graphics.PorterDuffColorFilter(
                    accent, android.graphics.PorterDuff.Mode.SRC_ATOP));
        }
        try {
            if (cv == null || cv.isEmpty()) cover.getBackground().mutate().setTint(accent);
            else cover.getBackground().mutate().setTint(Ui.color(this, R.color.bg_card));
        } catch (Exception ignored) {}
        Ui.rememberSource(this, t.source);
        source.setTextColor(accent);
        if (pFav != null) pFav.setColorFilter(Store.isFavorite(t.key()) ? accent : Ui.color(this, R.color.text_dim));
        seek.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
        seek.setThumbTintList(android.content.res.ColorStateList.valueOf(accent));
        try { play.getBackground().mutate().setTint(accent); } catch (Exception ignored) {}
        syncModes();
        if (!t.key().equals(lyricFor)) {
            lyricFor = t.key();
            lrcTime.clear();
            lrcText.clear();
            lrcTrans.clear();
            lrcIndex = -1;
            lyric.setText("歌词加载中…");
            final boolean wantTrans = showTrans;
            new Thread(() -> {
                String text = Sources.lyric(t);
                String trans = wantTrans ? Sources.lyricTranslation(t) : "";
                runOnUiThread(() -> {
                    parseLrc(text);
                    parseTranslatedLrc(trans);
                    if (lrcText.isEmpty()) lyric.setText("（没有歌词）");
                    else renderLyric();
                });
            }).start();
        }
    }

    // ------------------------------------------------------------ 歌词
    private void parseLrc(String text) {
        lrcTime.clear();
        lrcText.clear();
        for (LrcParser.Line l : LrcParser.parse(text)) {
            lrcTime.add(l.timeMs);
            lrcText.add(l.text);
        }
    }

    private void parseTranslatedLrc(String text) {
        lrcTrans.clear();
        if (text == null || text.trim().isEmpty()) return;
        for (LrcParser.Line l : LrcParser.parse(text)) {
            if (l.text != null && !l.text.trim().isEmpty()) lrcTrans.put(l.timeMs, l.text.trim());
        }
    }

    private void openQueueSheet() {
        if (queueSheet != null) queueSheet.dismiss();
        queueSheet = QueueSheet.show(this);
    }

    private void openLyricsSheet() {
        if (lrcText.isEmpty()) {
            Toast.makeText(this, "当前歌曲还没有歌词", Toast.LENGTH_SHORT).show();
            return;
        }
        if (lyricSheet != null) lyricSheet.dismiss();
        Track cur = service == null ? null : service.current();
        lyricSheet = new LyricSheet(this, cur == null ? "" : cur.title);
        lyricSheet.update(lyric.getText(), lrcIndex);
        lyricSheet.show();
    }

    private void renderLyric() {
        boolean night = Ui.isNight(this);
        int highlight = night ? lighten(accent, 0.55f) : darken(accent, 0.25f);
        int highlightBg = (accent & 0x00FFFFFF) | (night ? 0x1F000000 : 0x22000000);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (int i = 0; i < lrcText.size(); i++) {
            String s = lrcText.get(i);
            int start = sb.length();
            sb.append(s);
            int end = sb.length();
            String tr = (showTrans && i < lrcTime.size()) ? lrcTrans.get(lrcTime.get(i)) : null;
            if (tr != null && !tr.isEmpty()) {
                sb.append("  ");
                int ts = sb.length();
                sb.append(tr);
                sb.setSpan(new RelativeSizeSpan(0.82f), ts, sb.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new ForegroundColorSpan(Ui.color(this, R.color.text_dim)),
                        ts, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            sb.append("\n");
            if (i == lrcIndex) {
                sb.setSpan(new ForegroundColorSpan(highlight),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new android.text.style.BackgroundColorSpan(highlightBg),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new StyleSpan(Typeface.BOLD), start, end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new RelativeSizeSpan(1.16f), start, end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        lyric.setText(sb);
        if (lyricSheet != null && lyricSheet.isShowing()) {
            lyricSheet.update(sb, lrcIndex);
        }
        if (lrcIndex >= 0) {
            int line = Math.max(0, lrcIndex);
            lyric.post(() -> {
                if (System.currentTimeMillis() < manualLyricUntil) return;
                int y = lyric.getLayout() == null ? 0
                        : lyric.getLayout().getLineTop(Math.min(line, lyric.getLineCount() - 1));
                lyricScroll.smoothScrollTo(0, Math.max(0, y - lyricScroll.getHeight() / 3));
            });
        }
    }

    /** 把主题色向白色混合，保证在深色歌词背景上足够醒目。 */
    private static int darken(int color, float amount) {
        int r = (int) (Color.red(color) * (1 - amount));
        int g = (int) (Color.green(color) * (1 - amount));
        int b = (int) (Color.blue(color) * (1 - amount));
        return Color.rgb(Math.min(255, r), Math.min(255, g), Math.min(255, b));
    }

    private static int lighten(int color, float amount) {
        int r = Color.red(color), g = Color.green(color), b = Color.blue(color);
        r = (int) (r + (255 - r) * amount);
        g = (int) (g + (255 - g) * amount);
        b = (int) (b + (255 - b) * amount);
        return Color.rgb(Math.min(255, r), Math.min(255, g), Math.min(255, b));
    }

    private void highlightLyric(int posMs) {
        if (lrcText.isEmpty()) return;
        int pos = posMs + lrcOffset;
        int idx = -1;
        for (int i = 0; i < lrcTime.size(); i++) {
            if (lrcTime.get(i) <= pos) idx = i;
            else break;
        }
        if (idx != lrcIndex) {
            lrcIndex = idx;
            renderLyric();
        }
    }

    // ------------------------------------------------------------ 倍速 / 定时 / 歌词偏移
    private void cycleSpeed() {
        float[] speeds = {0.75f, 1f, 1.25f, 1.5f, 2f};
        float cur = service != null ? service.getSpeed() : prefs.getFloat("speed", 1f);
        int next = 0;
        for (int i = 0; i < speeds.length; i++) {
            if (Math.abs(speeds[i] - cur) < 0.01f) { next = (i + 1) % speeds.length; break; }
        }
        float s = speeds[next];
        if (service != null) service.setSpeed(s);
        else prefs.edit().putFloat("speed", s).apply();
        if (pSpeed != null) pSpeed.setText(fmtSpeed(s));
        Toast.makeText(this, "倍速 " + fmtSpeed(s), Toast.LENGTH_SHORT).show();
    }

    private void loadAltSources(final Track t) {
        new Thread(() -> {
            final List<Track> list = Sources.multiSource(t);
            runOnUiThread(() -> {
                if (service == null || service.current() == null || !t.key().equals(service.current().key())) return;
                if (list.size() < 2) return;
                altTracks = list;
                pSources.setVisibility(View.VISIBLE);
                pSources.setText("这首在 " + list.size() + " 个源都有 · 点击切换");
            });
        }).start();
    }

    private void showAltSources() {
        if (altTracks.isEmpty()) return;
        List<String> labels = new ArrayList<>();
        Track cur = service != null ? service.current() : null;
        for (Track c : altTracks) {
            labels.add(Ui.sourceName(c.source) + (cur != null && c.source.equals(cur.source) ? "（当前）" : ""));
        }
        OptionSheet.show(this, "一歌多源 · 选择播放音源", labels, -1, which -> {
            Track c = altTracks.get(which);
            if (service != null && c != null) {
                List<Track> one = new ArrayList<>();
                one.add(c);
                service.setQueue(one, 0);
                Toast.makeText(this, "已切换到 " + Ui.sourceName(c.source), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showMoreDialog() {
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        d.setContentView(R.layout.sheet_player_more);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setLayout(android.view.WindowManager.LayoutParams.MATCH_PARENT,
                    android.view.WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(android.view.Gravity.BOTTOM);
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.5f);
            w.setWindowAnimations(R.style.SheetAnim);
        }
        TextView tr = d.findViewById(R.id.rowLrcTrans);
        if (tr != null) tr.setText(showTrans ? "关闭歌词翻译" : "显示歌词翻译 / 罗马音");
        View fmRow = d.findViewById(R.id.rowExitFm);
        if (fmRow != null) fmRow.setVisibility(service != null && service.isFmMode() ? View.VISIBLE : View.GONE);
        final View.OnClickListener click = v -> {
            int id = v.getId();
            if (id == R.id.moreSheetClose) { d.dismiss(); return; }
            if (id == R.id.rowQueue) {
                d.dismiss();
                openQueueSheet();
            } else if (id == R.id.rowLyricsSheet) {
                d.dismiss();
                openLyricsSheet();
            } else if (id == R.id.rowSpeed) {
                cycleSpeed();
            } else if (id == R.id.rowTimer) {
                showTimerDialog();
            } else if (id == R.id.rowRetry) {
                if (service != null) {
                    service.retryCurrent();
                    Toast.makeText(this, "正在重新解析音源…", Toast.LENGTH_SHORT).show();
                }
            } else if (id == R.id.rowSource) {
                pickAltSource();
            } else if (id == R.id.rowEq) {
                showEqualizer();
            } else if (id == R.id.rowLrcPrev) {
                adjustLrc(-500);
            } else if (id == R.id.rowLrcNext) {
                adjustLrc(500);
            } else if (id == R.id.rowLrcTrans) {
                showTrans = !showTrans;
                prefs.edit().putBoolean("lyric_translation", showTrans).apply();
                lyricFor = "";
                lrcTrans.clear();
                Toast.makeText(this, showTrans ? "正在加载翻译 / 罗马音歌词…" : "已关闭歌词翻译 / 罗马音",
                        Toast.LENGTH_SHORT).show();
                render();
            } else if (id == R.id.rowShare) {
                shareLyricCard();
            } else if (id == R.id.rowExitFm && service != null) {
                service.exitFm();
                Toast.makeText(this, "已退出私人FM，当前歌曲继续播放", Toast.LENGTH_SHORT).show();
                render();
            }
            d.dismiss();
        };
        int[] ids = {R.id.rowQueue, R.id.rowSpeed, R.id.rowTimer, R.id.rowRetry, R.id.rowSource,
                R.id.rowEq, R.id.rowLyricsSheet, R.id.rowLrcPrev, R.id.rowLrcNext, R.id.rowLrcTrans,
                R.id.rowShare, R.id.rowExitFm, R.id.moreSheetClose};
        for (int id : ids) {
            View row = d.findViewById(id);
            if (row != null) row.setOnClickListener(click);
        }
        d.show();
    }

    private void downloadTrack(final Track t) {
        if (t == null) return;
        Downloader.enqueue(this, t);
        Toast.makeText(this, "已加入后台下载队列，可在「我的 → 下载管理」查看进度", Toast.LENGTH_LONG).show();
    }

    /** 手动找同名同歌手的其他音源；已加载过就直接弹选择面板。 */
    private void pickAltSource() {
        final Track cur = service == null ? null : service.current();
        if (cur == null) return;
        if (!altTracks.isEmpty() && cur.key().equals(altFor)) {
            showAltSources();
            return;
        }
        final String key = cur.key();
        Toast.makeText(this, "正在查找其他音源…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final List<Track> list = Sources.multiSource(cur);
            runOnUiThread(() -> {
                if (service == null || service.current() == null
                        || !key.equals(service.current().key())) return;
                altTracks = list;
                altFor = key;
                if (list.size() < 2) {
                    pSources.setVisibility(View.GONE);
                    Toast.makeText(this, "没有找到其他可用音源", Toast.LENGTH_SHORT).show();
                    return;
                }
                pSources.setVisibility(View.VISIBLE);
                pSources.setText("这首在 " + list.size() + " 个源都有 · 点击切换");
                showAltSources();
            });
        }).start();
    }

    private void updateSpeedLabel() {
        float s = service != null ? service.getSpeed() : prefs.getFloat("speed", 1f);
        String t = fmtSpeed(s);
        if (pSpeed != null && !t.equals(pSpeed.getText().toString())) pSpeed.setText(t);
        if (pSpeed != null) pSpeed.setTextColor(Math.abs(s - 1f) < 0.001f
                ? Ui.color(this, R.color.text_dim) : accent);
    }

    private static String fmtSpeed(float s) {
        String t = String.format(Locale.US, "%.2f", s);
        t = t.replaceAll("0+$", "").replaceAll("\\.$", "");
        return t + "x";
    }

    private void showTimerDialog() {
        final String[] items = {"关闭定时", "15 分钟", "30 分钟", "45 分钟", "60 分钟"};
        OptionSheet.show(this, "睡眠定时", java.util.Arrays.asList(items), -1, which -> {
            int minutes = which == 0 ? 0 : which * 15;
            if (service != null) {
                service.setSleepTimer(minutes);
                Toast.makeText(this, minutes == 0 ? "已关闭定时" : ("已设置 " + minutes + " 分钟后暂停"),
                        Toast.LENGTH_SHORT).show();
            }
            updateTimerLabel();
        });
    }

    private void updateTimerLabel() {
        long end = service != null ? service.getSleepEndAt() : 0;
        String t;
        if (end <= 0) {
            t = "未定时";
        } else {
            long left = Math.max(0, end - System.currentTimeMillis());
            int minutes = (int) Math.ceil(left / 60000.0);
            t = "定时 " + Math.max(1, minutes) + "分";
        }
        if (pTimer != null && !t.equals(pTimer.getText().toString())) pTimer.setText(t);
        if (pTimer != null) pTimer.setTextColor(end > 0 ? accent : Ui.color(this, R.color.text_dim));
    }

    private void adjustLrc(int delta) {
        lrcOffset = Math.max(-10000, Math.min(10000, lrcOffset + delta));
        prefs.edit().putInt("lrc_offset", lrcOffset).apply();
        Toast.makeText(this, "歌词偏移 " + (lrcOffset >= 0 ? "+" : "") +
                String.format(Locale.US, "%.1f", lrcOffset / 1000.0) + "s", Toast.LENGTH_SHORT).show();
        lrcIndex = -1;
        if (service != null) highlightLyric(service.getPosition());
    }

    private static String fmt(int s) {
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60);
    }

    // ------------------------------------------------------------ 歌词卡片分享
    private void shareLyricCard() {
        if (service == null) return;
        final Track t = service.current();
        if (t == null) return;
        final String line;
        if (lrcIndex >= 0 && lrcIndex < lrcText.size()) line = lrcText.get(lrcIndex);
        else line = lrcText.isEmpty() ? "" : lrcText.get(0);
        OptionSheet.show(this, "歌词卡片模板",
                java.util.Arrays.asList("深色卡片", "浅色卡片"), -1,
                which -> buildShareCard(t, line, which == 1));
    }

    private void buildShareCard(final Track t, final String line, final boolean light) {
        new Thread(() -> {
            try {
                android.graphics.Bitmap coverBmp = null;
                String coverUrl = t.cover;
                if (coverUrl == null || coverUrl.isEmpty()) coverUrl = Sources.coverFor(t);
                if (coverUrl != null && !coverUrl.isEmpty()) {
                    try {
                        okhttp3.Response r = Http.CLIENT.newCall(Http.req(coverUrl).build()).execute();
                        if (r.isSuccessful() && r.body() != null) {
                            coverBmp = android.graphics.BitmapFactory.decodeStream(r.body().byteStream());
                        }
                    } catch (Exception ignored) {}
                }
                int w = 720, h = 1160;
                android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(w, h,
                        android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Canvas c = new android.graphics.Canvas(bmp);
                android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                int bg = light ? 0xFFF7F7F8 : 0xFF14202B;
                int brand = light ? 0xFF0B7C8A : 0xFF2FD3C6;
                int titleColor = light ? 0xFF1A1A1C : 0xFFFFFFFF;
                int artistColor = light ? 0xFF6E6E76 : 0xFFB0B6C6;
                int lyricColor = light ? 0xFFB25E00 : 0xFFFFD166;
                int footColor = light ? 0xFF8A8A8E : 0xFF8A8FA3;
                p.setColor(bg); c.drawRect(0, 0, w, h, p);
                p.setColor(brand); p.setTextSize(26); p.setFakeBoldText(true);
                c.drawText("由声 · 歌词分享", 60, 60, p);
                if (coverBmp != null) {
                    int size = 300, cx = (w - size) / 2, cy = 90;
                    android.graphics.RectF dst = new android.graphics.RectF(cx, cy, cx + size, cy + size);
                    android.graphics.Path path = new android.graphics.Path();
                    path.addOval(dst, android.graphics.Path.Direction.CW);
                    c.save(); c.clipPath(path);
                    c.drawBitmap(coverBmp, null, dst, null);
                    c.restore();
                    p.setColor(titleColor); p.setTextSize(42); p.setFakeBoldText(true);
                    c.drawText(clip(t.title, 16), 60, 470, p);
                    p.setColor(artistColor); p.setTextSize(28); p.setFakeBoldText(false);
                    c.drawText(clip(t.artist, 24), 60, 520, p);
                    p.setColor(lyricColor); p.setTextSize(50); p.setFakeBoldText(true);
                    c.drawText(clip(line, 13), 60, 700, p);
                } else {
                    p.setColor(titleColor); p.setTextSize(42); p.setFakeBoldText(true);
                    c.drawText(clip(t.title, 16), 60, 240, p);
                    p.setColor(artistColor); p.setTextSize(28); p.setFakeBoldText(false);
                    c.drawText(clip(t.artist, 24), 60, 300, p);
                    p.setColor(lyricColor); p.setTextSize(56); p.setFakeBoldText(true);
                    c.drawText(clip(line, 13), 60, 520, p);
                }
                p.setColor(footColor); p.setTextSize(22); p.setFakeBoldText(false);
                c.drawText("多源音乐播放器 · 由声", 60, h - 60, p);
                java.io.File dir = new java.io.File(getCacheDir(), "share");
                if (!dir.exists()) dir.mkdirs();
                final java.io.File f = new java.io.File(dir, "lyric_" + System.currentTimeMillis() + ".png");
                java.io.FileOutputStream out = new java.io.FileOutputStream(f);
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
                out.close();
                runOnUiThread(() -> showSharePreview(f));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "生成分享图失败", Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void showSharePreview(final java.io.File f) {
        try {
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath());
            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
            iv.setImageBitmap(bmp);
            LinearLayout ll = new LinearLayout(this);
            ll.setPadding(24, 16, 24, 0);
            ll.addView(iv, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    Math.round(420 * getResources().getDisplayMetrics().density)));
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("歌词卡片预览")
                    .setView(ll)
                    .setPositiveButton("分享", (d, w) -> {
                        try {
                            android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
                                    this, getPackageName() + ".fileprovider", f);
                            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND);
                            i.setType("image/png");
                            i.putExtra(android.content.Intent.EXTRA_STREAM, uri);
                            i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            startActivity(android.content.Intent.createChooser(i, "分享歌词卡片"));
                        } catch (Exception e) {
                            Toast.makeText(this, "分享失败", Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNeutralButton("保存到相册", (d, w) -> saveShareImage(f))
                    .setNegativeButton("取消", null)
                    .show();
        } catch (Exception e) {
            Toast.makeText(this, "预览生成失败", Toast.LENGTH_SHORT).show();
        }
    }

    private void saveShareImage(java.io.File f) {
        try {
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath());
            if (bmp == null) { Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show(); return; }
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, f.getName());
                cv.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png");
                cv.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                        android.os.Environment.DIRECTORY_PICTURES + "/由声");
                android.net.Uri uri = getContentResolver().insert(
                        android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new java.io.IOException("无法创建图片");
                java.io.OutputStream os = getContentResolver().openOutputStream(uri);
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, os);
                if (os != null) os.close();
                Toast.makeText(this, "已保存到相册 Pictures/由声", Toast.LENGTH_SHORT).show();
            } else {
                java.io.File dir = new java.io.File(android.os.Environment.getExternalStoragePublicDirectory(
                        android.os.Environment.DIRECTORY_PICTURES), "由声");
                if (!dir.exists()) dir.mkdirs();
                java.io.File out = new java.io.File(dir, f.getName());
                java.io.FileOutputStream fos = new java.io.FileOutputStream(out);
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos);
                fos.close();
                android.media.MediaScannerConnection.scanFile(this,
                        new String[]{out.getAbsolutePath()}, new String[]{"image/png"}, null);
                Toast.makeText(this, "已保存到 " + out.getAbsolutePath(), Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "保存失败，请检查存储权限", Toast.LENGTH_SHORT).show();
        }
    }

    private static String clip(String s, int n) {
        if (s == null) return "";
        return s.length() > n ? s.substring(0, n) + "…" : s;
    }

    // ------------------------------------------------------------ 均衡器
    private void showEqualizer() {
        if (service == null) return;
        final String[] presets = service.getEqPresets();
        OptionSheet.show(this, "音效（均衡器）", java.util.Arrays.asList(presets), -1, which -> {
            service.setEqPreset(which);
            Toast.makeText(this, "音效：" + presets[which], Toast.LENGTH_SHORT).show();
        });
    }

    private void queueOrShowPlaybackError(String text) {
        if (text == null || text.isEmpty()) return;
        if (resumed) showPlaybackErrorDialog(text);
        else pendingPlaybackError = text;
    }

    private void showPlaybackErrorDialog(String message) {
        if (isFinishing() || isDestroyed()) return;
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("播放失败")
                .setMessage(message)
                .setPositiveButton("换源", (d, w) -> pickAltSource())
                .setNeutralButton("重试", (d, w) -> {
                    if (service != null) service.retryCurrent();
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    @Override public void onPlaybackError(final Track t, final String message) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            String name = (t == null || t.title == null || t.title.isEmpty()) ? "" : "《" + t.title + "》";
            queueOrShowPlaybackError(name + (message == null ? "播放失败" : message));
        });
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (service != null) service.addListener(this);
        if (bound && service != null) render();
        if (pendingPlaybackError != null && !pendingPlaybackError.isEmpty()) {
            String msg = pendingPlaybackError;
            pendingPlaybackError = "";
            showPlaybackErrorDialog(msg);
        }
    }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override public void onTrackChanged(Track t) { runOnUiThread(this::render); }
    @Override public void onStateChanged() { runOnUiThread(this::render); }

    @Override protected void onDestroy() {
        if (lyricSheet != null) {
            lyricSheet.dismiss();
            lyricSheet = null;
        }
        if (queueSheet != null) {
            queueSheet.dismiss();
            queueSheet = null;
        }
        if (service != null) service.removeListener(this);
        handler.removeCallbacks(tick);
        if (bound) { unbindService(conn); bound = false; }
        super.onDestroy();
    }
}
