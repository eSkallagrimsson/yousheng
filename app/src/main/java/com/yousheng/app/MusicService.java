package com.yousheng.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.audiofx.Equalizer;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;

import androidx.core.app.NotificationCompat;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 后台播放服务：Media3 ExoPlayer + MediaStyle 通知 + MediaSession */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class MusicService extends Service {

    public interface Listener {
        void onTrackChanged(Track t);
        void onStateChanged();
        /** 当前歌曲播放失败（已给出可读原因），默认空实现避免影响只关心曲目变化的页面 */
        default void onPlaybackError(Track t, String message) {}
    }

    private static final String CHANNEL = "musiclake_playback";
    private static final int NOTIF_ID = 1001;
    public static final String ACTION_TOGGLE = "com.yousheng.app.TOGGLE";
    public static final String ACTION_NEXT = "com.yousheng.app.NEXT";
    public static final String ACTION_PREV = "com.yousheng.app.PREV";
    public static final String ACTION_STOP = "com.yousheng.app.STOP";
    public static final String ACTION_RETRY = "com.yousheng.app.RETRY";

    public static MusicService instance;
    public boolean shuffle = false;
    public int repeat = 0;   // 0=顺序 1=列表循环 2=单曲循环

    private int playSeq = 0;      // 切歌序号：丢弃过期的异步解析结果
    private float speed = 1f;     // 播放倍速
    private String retryAttemptKey = "";   // 出错后已经自动重试过的歌曲
    private String lastError = "";
    private String lastErrorKey = "";
    private boolean fmMode = false;        // 私人 FM：播完自动补队列
    private boolean fmRefilling = false;
    private boolean resolving = false;     // 正在解析播放地址
    private boolean buffering = false;     // 已拿到地址，正在缓冲音频
    private int fmSeq = 0;
    private boolean ducked = false;        // 临时降低音量（音频焦点 CAN_DUCK）
    private String streamQuality = "";
    private int streamBitrate = 0;
    private long sleepEndAt = 0;  // 睡眠定时结束时间（0=未设置）
    private int pendingSeek = 0;  // 恢复播放时的进度
    private String pendingSeekKey = "";
    private boolean resumeOnFocusGain = false;
    private AudioManager audioManager;
    private Object focusRequest = null;
    private boolean noisyRegistered = false;

    private MediaSessionCompat session;
    private Bitmap coverBmp;
    private String coverFor = "";
    private Equalizer equalizer;

    private final IBinder binder = new LocalBinder();
    private ExoPlayer player;
    private final List<Track> queue = new ArrayList<>();
    private int index = -1;
    private boolean prepared = false;
    private boolean wantPlay = false;
    private final java.util.List<Listener> listeners =
            new java.util.concurrent.CopyOnWriteArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());

    public class LocalBinder extends Binder {
        public MusicService getService() { return MusicService.this; }
    }

    @Override public IBinder onBind(Intent intent) { return binder; }

    // ------------------------------------------------------------ 定时任务
    private final Runnable saveRunnable = new Runnable() {
        @Override public void run() {
            savePlaybackState();
            handler.postDelayed(this, 15000);
        }
    };

    private final Runnable sleepFadeRunnable = new Runnable() {
        @Override public void run() {
            if (player == null || sleepEndAt <= 0) return;
            long left = sleepEndAt - System.currentTimeMillis();
            if (left <= 0) return;
            float v = Math.max(0.05f, Math.min(1f, left / 8000f));
            try { player.setVolume(v); } catch (Exception ignored) {}
            handler.postDelayed(this, 500);
        }
    };

    private final Runnable sleepRunnable = new Runnable() {
        @Override public void run() {
            sleepEndAt = 0;
            getSharedPreferences("yousheng", MODE_PRIVATE).edit().putLong("sleep_end", 0).apply();
            if (player != null) {
                if (player.isPlaying()) {
                    try { player.pause(); } catch (Exception ignored) {}
                }
                try { player.setVolume(1f); } catch (Exception ignored) {}
            }
            wantPlay = false;
            notifyState();
            safeStartForeground();
        }
    };

    private final AudioManager.OnAudioFocusChangeListener focusListener =
            new AudioManager.OnAudioFocusChangeListener() {
        @Override public void onAudioFocusChange(int change) {
            if (change == AudioManager.AUDIOFOCUS_LOSS) {
                resumeOnFocusGain = false;
                ducked = false;
                if (player != null) {
                    try { player.setVolume(1f); } catch (Exception ignored) {}
                    if (player.isPlaying()) {
                        try { player.pause(); } catch (Exception ignored) {}
                        wantPlay = false;
                        notifyState();
                    }
                }
            } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                // 导航播报等短提示：降低音量继续播放，不直接暂停
                if (player != null) {
                    try { player.setVolume(0.25f); ducked = true; } catch (Exception ignored) {}
                }
            } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                resumeOnFocusGain = wantPlay && player != null && player.isPlaying();
                if (resumeOnFocusGain) {
                    try { player.pause(); } catch (Exception ignored) {}
                    notifyState();
                }
            } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
                if (ducked && player != null) {
                    ducked = false;
                    try { player.setVolume(1f); } catch (Exception ignored) {}
                }
                if (resumeOnFocusGain && player != null && prepared) {
                    resumeOnFocusGain = false;
                    try { player.play(); wantPlay = true; } catch (Exception ignored) {}
                    notifyState();
                }
            }
        }
    };

    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                if (player != null && player.isPlaying()) {
                    try { player.pause(); } catch (Exception ignored) {}
                    wantPlay = false;
                    notifyState();
                    safeStartForeground();
                }
            }
        }
    };

    private boolean requestAudioFocus() {
        if (audioManager == null) audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (audioManager == null) return true;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                if (focusRequest == null) {
                    focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                            .setAudioAttributes(new android.media.AudioAttributes.Builder()
                                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                                    .build())
                            .setAcceptsDelayedFocusGain(false)
                            .setOnAudioFocusChangeListener(focusListener)
                            .build();
                }
                return audioManager.requestAudioFocus((AudioFocusRequest) focusRequest) ==
                        AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            } else {
                @SuppressWarnings("deprecation")
                int r = audioManager.requestAudioFocus(focusListener,
                        AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
                return r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            }
        } catch (Exception e) {
            return true;
        }
    }

    private void releaseAudioFocus() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                if (focusRequest != null) audioManager.abandonAudioFocusRequest((AudioFocusRequest) focusRequest);
            } else {
                @SuppressWarnings("deprecation")
                int r = audioManager.abandonAudioFocus(focusListener);
            }
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------ 生命周期
    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        Relays.init(this);
        shuffle = getSharedPreferences("yousheng", MODE_PRIVATE).getBoolean("shuffle", false);
        repeat = getSharedPreferences("yousheng", MODE_PRIVATE).getInt("repeat", 0);
        createChannel();
        session = new MediaSessionCompat(this, "yousheng");
        session.setCallback(new MediaSessionCompat.Callback() {
            @Override public void onPlay() { if (player != null && !player.isPlaying()) toggle(); }
            @Override public void onPause() { if (player != null && player.isPlaying()) toggle(); }
            @Override public void onSkipToNext() { next(); }
            @Override public void onSkipToPrevious() { prev(); }
            @Override public void onSeekTo(long pos) { seekTo((int) pos); }
            @Override public void onStop() {
                if (player != null) { try { player.pause(); } catch (Exception ignored) {} }
                wantPlay = false;
                stopForeground(true);
                notifyState();
            }
        });
        session.setActive(true);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        speed = getSharedPreferences("yousheng", MODE_PRIVATE).getFloat("speed", 1f);
        restorePlaybackState();
        long savedSleep = getSharedPreferences("yousheng", MODE_PRIVATE).getLong("sleep_end", 0);
        if (savedSleep > System.currentTimeMillis()) {
            sleepEndAt = savedSleep;
            long left = savedSleep - System.currentTimeMillis();
            handler.postDelayed(sleepRunnable, left);
            handler.postDelayed(sleepFadeRunnable, Math.max(0, left - 8000L));
        }
        handler.postDelayed(saveRunnable, 15000);
        try {
            IntentFilter nf = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisyReceiver, nf, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(noisyReceiver, nf);
            noisyRegistered = true;
        } catch (Exception ignored) {}

        AudioAttributes attr = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build();
        player = new ExoPlayer.Builder(this).setAudioAttributes(attr, false).build();
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int st) {
                if (st == Player.STATE_READY) {
                    prepared = true;
                    resolving = false;
                    buffering = false;
                    retryAttemptKey = "";
                    lastError = "";
                    lastErrorKey = "";
                    if (equalizer == null) {
                        try {
                            equalizer = new Equalizer(0, player.getAudioSessionId());
                            int savedEq = getSharedPreferences("yousheng", MODE_PRIVATE)
                                    .getInt("eq_preset", -1);
                            if (savedEq >= 0) {
                                try { equalizer.usePreset((short) savedEq); } catch (Exception ignored) {}
                            }
                        } catch (Exception ignored) {}
                    }
                    if (pendingSeek > 0 && current() != null && pendingSeekKey.equals(current().key())) {
                        try { player.seekTo(pendingSeek); } catch (Exception ignored) {}
                    }
                    pendingSeek = 0;
                    notifyState();
                    try { safeStartForeground(); } catch (Exception ignored) {}
                    listenerChanged();
                } else if (st == Player.STATE_ENDED) {
                    buffering = false;
                    onTrackEnded();
                } else if (st == Player.STATE_BUFFERING) {
                    buffering = true;
                    notifyState();
                }
            }
            @Override public void onIsPlayingChanged(boolean isPlaying) {
                notifyState();
                try { safeStartForeground(); } catch (Exception ignored) {}
            }
            @Override public void onPlayerError(PlaybackException error) {
                prepared = false;
                wantPlay = false;
                final Track t = current();
                final String key = t == null ? "" : t.key();
                final String msg = friendlyError(error);
                if (!key.isEmpty() && !key.equals(retryAttemptKey)) {
                    // 播放地址过期或网络闪断：同一首歌先自动重新解析一次
                    retryAttemptKey = key;
                    notifyState();
                    handler.postDelayed(() -> {
                        if (instance != null && current() != null && key.equals(current().key())) {
                            playCurrent();
                        }
                    }, 400);
                    return;
                }
                failCurrent(key, msg);
            }
        });
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_TOGGLE.equals(action)) {
            toggle();
        } else if (ACTION_NEXT.equals(action)) {
            next();
        } else if (ACTION_PREV.equals(action)) {
            prev();
        } else if (ACTION_RETRY.equals(action)) {
            retryCurrent();
        } else if (ACTION_STOP.equals(action)) {
            if (player != null) player.pause();
            wantPlay = false;
            stopForeground(true);
            notifyState();
            return START_NOT_STICKY;
        }
        safeStartForeground();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        savePlaybackState();
        handler.removeCallbacks(saveRunnable);
        handler.removeCallbacks(sleepRunnable);
        handler.removeCallbacks(sleepFadeRunnable);
        if (noisyRegistered) {
            try { unregisterReceiver(noisyReceiver); } catch (Exception ignored) {}
            noisyRegistered = false;
        }
        releaseAudioFocus();
        if (session != null) { try { session.release(); } catch (Exception ignored) {} session = null; }
        if (equalizer != null) { try { equalizer.release(); } catch (Exception ignored) {} equalizer = null; }
        if (player != null) { try { player.release(); } catch (Exception ignored) {} player = null; }
        instance = null;
        super.onDestroy();
    }

    // ------------------------------------------------------------ 状态 / 队列
    public List<Track> getQueue() { return queue; }
    public int getIndex() { return index; }
    public boolean isPlaying() { return player != null && player.isPlaying(); }
    public int getPosition() { return player == null ? 0 : (int) player.getCurrentPosition(); }
    public int getDuration() {
        if (player == null) return 0;
        long d = player.getDuration();
        return (d == C.TIME_UNSET || d < 0) ? 0 : (int) d;
    }
    public Track current() { return index >= 0 && index < queue.size() ? queue.get(index) : null; }
    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        if (l != null) listeners.remove(l);
    }

    private void listenerChanged() {
        if (listeners.isEmpty()) return;
        final Track t = current();
        for (Listener l : listeners) {
            try { l.onTrackChanged(t); } catch (Exception ignored) {}
        }
    }

    private void notifyState() {
        if (listeners.isEmpty()) return;
        for (Listener l : listeners) {
            try { l.onStateChanged(); } catch (Exception ignored) {}
        }
    }

    public void setQueue(List<Track> tracks, int startIndex) {
        fmMode = false;
        fmRefilling = false;
        fmSeq++;
        queue.clear();
        queue.addAll(tracks);
        index = Math.max(0, Math.min(startIndex, queue.size() - 1));
        playCurrent();
    }

    /** 开始私人 FM：队列播完后会按当前歌曲的歌手自动续上推荐曲目。 */
    public void startFm(List<Track> tracks, int startIndex) {
        if (tracks == null || tracks.isEmpty()) return;
        fmMode = true;
        fmRefilling = false;
        fmSeq++;
        queue.clear();
        queue.addAll(tracks);
        index = Math.max(0, Math.min(startIndex, queue.size() - 1));
        playCurrent();
    }

    public boolean isFmMode() { return fmMode; }

    public void playAt(int i) {
        if (i < 0 || i >= queue.size()) return;
        index = i;
        playCurrent();
    }

    private void playCurrent() {
        Track t = current();
        if (t == null || player == null) return;
        if (!t.key().equals(pendingSeekKey)) pendingSeek = 0;
        prepared = false;
        wantPlay = true;
        lastError = "";
        lastErrorKey = "";
        streamQuality = "";
        streamBitrate = 0;
        resolving = true;
        buffering = false;
        final int seq = ++playSeq;
        notifyState();
        handler.postDelayed(() -> notifyState(), 300);
        try {
            player.stop();
            player.clearMediaItems();
            new Thread(() -> {
                Sources.Stream s = Sources.resolve(t);
                handler.post(() -> {
                    if (seq != playSeq || player == null) return;
                    resolving = false;
                    if (s == null) {
                        streamQuality = "";
                        streamBitrate = 0;
                        failCurrent(t.key(), "所有音源都未能解析播放地址");
                        return;
                    }
                    try {
                        streamQuality = s.quality == null ? "" : s.quality;
                        streamBitrate = s.bitrate;
                        buffering = true;
                        notifyState();
                        Map<String, String> h = s.headers;
                        DefaultHttpDataSource.Factory df = new DefaultHttpDataSource.Factory()
                                .setDefaultRequestProperties(h == null ? new HashMap<String, String>() : h);
                        ProgressiveMediaSource.Factory mf = new ProgressiveMediaSource.Factory(df);
                        player.setMediaSource(mf.createMediaSource(MediaItem.fromUri(Uri.parse(s.url))));
                        player.setPlaybackParameters(new PlaybackParameters(speed));
                        requestAudioFocus();
                        player.setPlayWhenReady(true);
                        player.prepare();
                    } catch (Exception e) {
                        resolving = false;
                        buffering = false;
                        failCurrent(t.key(), "音频地址加载失败");
                    }
                });
            }).start();
            new Thread(() -> Store.touchHistory(t)).start();
            listenerChanged();
            schedulePrefetchNext(t);
            if (fmMode && queue.size() - index <= 4) maybeRefillFm(t);
        } catch (Exception e) {
            notifyState();
        }
    }

    /** 当前歌曲播放 5 秒后，后台预解析下一首，把结果放进 Sources 的短时缓存，减少切歌空窗。 */
    private void schedulePrefetchNext(final Track cur) {
        if (cur == null || shuffle || queue.isEmpty()) return;
        boolean wifiOnly = getSharedPreferences("yousheng", MODE_PRIVATE)
                .getBoolean("prefetch_wifi_only", true);
        if (wifiOnly) {
            try {
                android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                        getSystemService(Context.CONNECTIVITY_SERVICE);
                android.net.Network n = cm == null ? null : cm.getActiveNetwork();
                android.net.NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
                if (caps == null || !caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) return;
            } catch (Exception e) {
                return;
            }
        }
        int ni = index + 1;
        if (ni >= queue.size()) {
            if (repeat == 1 || repeat == 2 || fmMode) ni = 0;
            else return;
        }
        if (ni == index) return;
        final Track next = queue.get(ni);
        if (next == null || "local".equals(next.source)) return;
        final String curKey = cur.key();
        handler.postDelayed(() -> {
            if (current() != null && curKey.equals(current().key())) {
                new Thread(() -> {
                    try { Sources.resolve(next); } catch (Exception ignored) {}
                }).start();
            }
        }, 5000);
    }

    /** 私人 FM 快到队尾时在后台找下一批同歌手推荐，结果回来追加到队列末尾。 */
    private void maybeRefillFm(Track seed) {
        if (!fmMode || fmRefilling || seed == null || queue.size() - index > 4) return;
        fmRefilling = true;
        final int token = fmSeq;
        final java.util.Set<String> keys = new java.util.HashSet<>();
        final java.util.Set<String> merges = new java.util.HashSet<>();
        for (Track x : queue) {
            if (x == null) continue;
            keys.add(x.key());
            merges.add(Sources.mergeKey(x));
        }
        new Thread(() -> {
            List<Track> more = Recommend.fmNextBatch(seed, keys, merges, 12);
            handler.post(() -> {
                if (token != fmSeq || !fmMode) return;
                fmRefilling = false;
                if (more != null && !more.isEmpty()) {
                    queue.addAll(more);
                    notifyState();
                }
            });
        }).start();
    }

    private void onTrackEnded() {
        if (fmMode && repeat != 2) {
            next();
            return;
        }
        if (repeat == 2) {
            try { player.seekTo(0); player.play(); } catch (Exception ignored) {}
            return;
        }
        if (!shuffle && repeat == 0 && index >= queue.size() - 1) {
            wantPlay = false;
            notifyState();
            return;
        }
        next();
    }

    public void toggle() {
        if (player == null || current() == null) return;
        if (player.isPlaying()) {
            wantPlay = false;
            player.pause();
            savePlaybackState();
        } else if (player.getPlaybackState() == Player.STATE_IDLE) {
            playCurrent();
            return;
        } else {
            requestAudioFocus();
            wantPlay = true;
            if (player.getPlaybackState() == Player.STATE_ENDED) {
                try { player.seekTo(0); } catch (Exception ignored) {}
            }
            player.play();
        }
        notifyState();
        safeStartForeground();
    }

    public void next() {
        if (queue.isEmpty()) return;
        if (shuffle && queue.size() > 1) {
            int old = index;
            do { index = (int) (Math.random() * queue.size()); } while (index == old);
        } else {
            index = index + 1;
            if (index >= queue.size()) {
                if (repeat == 1 || repeat == 2 || fmMode) index = 0;
                else { index = queue.size() - 1; wantPlay = false; notifyState(); return; }
            }
        }
        playCurrent();
    }

    public void prev() {
        if (queue.isEmpty()) return;
        index = (index - 1 + queue.size()) % queue.size();
        playCurrent();
    }

    public void seekTo(int ms) { if (player != null) player.seekTo(ms); }

    // ------------------------------------------------------------ 失败提示 / 重试
    private void failCurrent(String key, String message) {
        prepared = false;
        resolving = false;
        buffering = false;
        wantPlay = false;
        lastError = (message == null || message.isEmpty()) ? "播放出错" : message;
        lastErrorKey = key == null ? "" : key;
        Track t = current();
        try {
            Diagnostics.log(this, "play",
                    (t == null ? "未知曲目" : (t.source + ":" + t.title)) + " - " + lastError);
        } catch (Exception ignored) {}
        for (Listener l : listeners) {
            try { l.onPlaybackError(t, lastError); } catch (Exception ignored) {}
        }
        notifyState();
        if (instance != null) {
            try { safeStartForeground(); } catch (Exception ignored) {}
        }
    }

    /** 用户主动重试当前歌曲：重置错误状态并重新解析音源。 */
    public void retryCurrent() {
        lastError = "";
        lastErrorKey = "";
        retryAttemptKey = "";
        if (player != null && current() != null) {
            playCurrent();
            try { safeStartForeground(); } catch (Exception ignored) {}
        }
    }

    public String getLastError() { return lastError == null ? "" : lastError; }
    public String getLastErrorKey() { return lastErrorKey == null ? "" : lastErrorKey; }

    private static String friendlyError(PlaybackException e) {
        String name = e == null ? "" : e.getErrorCodeName();
        if (name == null) name = "";
        if (name.contains("TIMEOUT")) return "连接超时，请检查网络后重试";
        if (name.contains("NETWORK_CONNECTION")) return "网络连接失败，请检查网络";
        if (name.contains("BAD_HTTP_STATUS") || name.contains("FILE_NOT_FOUND"))
            return "音源地址已失效或被拒绝访问";
        if (name.contains("CLEARTEXT")) return "当前网络策略限制了该音源";
        if (name.contains("UNSUPPORTED") || name.contains("DECODING"))
            return "音频格式不受支持";
        if (name.contains("PARSING")) return "音频数据解析失败";
        if (name.contains("IO_")) return "音频读取失败，请重试或换源";
        return "播放出错，音源可能已失效";
    }

    // ------------------------------------------------------------ 队列操作
    public void playNext(Track t) {
        if (t == null) return;
        if (queue.isEmpty()) {
            queue.add(t);
            index = 0;
            playCurrent();
            return;
        }
        int at = Math.min(Math.max(index + 1, 0), queue.size());
        queue.add(at, t);
        notifyState();
    }

    public void addToQueue(Track t) {
        if (t == null) return;
        queue.add(t);
        if (index < 0) {
            index = 0;
            playCurrent();
        } else {
            notifyState();
        }
    }

    public void removeFromQueue(int i) {
        if (i < 0 || i >= queue.size()) return;
        queue.remove(i);
        if (queue.isEmpty()) {
            index = -1;
            prepared = false;
            wantPlay = false;
            try { if (player != null) { player.stop(); player.clearMediaItems(); } } catch (Exception ignored) {}
            notifyState();
            return;
        }
        if (i < index) {
            index--;
            notifyState();
        } else if (i == index) {
            if (index >= queue.size()) index = queue.size() - 1;
            playCurrent();
        } else {
            notifyState();
        }
    }

    public void moveQueueItem(int from, int to) {
        if (from == to || from < 0 || to < 0 || from >= queue.size() || to >= queue.size()) return;
        Track t = queue.remove(from);
        queue.add(to, t);
        if (index == from) index = to;
        else if (from < index && to >= index) index--;
        else if (from > index && to <= index) index++;
        notifyState();
    }

    public void clearQueue() {
        fmMode = false;
        fmRefilling = false;
        fmSeq++;
        queue.clear();
        index = -1;
        prepared = false;
        wantPlay = false;
        try { if (player != null) { player.stop(); player.clearMediaItems(); } } catch (Exception ignored) {}
        notifyState();
    }

    // ------------------------------------------------------------ 倍速 / 定时 / 音效
    public void setShuffle(boolean v) {
        shuffle = v;
        getSharedPreferences("yousheng", MODE_PRIVATE).edit().putBoolean("shuffle", v).apply();
    }

    public void setRepeat(int v) {
        repeat = v % 3;
        getSharedPreferences("yousheng", MODE_PRIVATE).edit().putInt("repeat", repeat).apply();
    }

    public float getSpeed() { return speed; }

    public void setSpeed(float s) {
        if (s <= 0) s = 1f;
        speed = s;
        getSharedPreferences("yousheng", MODE_PRIVATE).edit().putFloat("speed", s).apply();
        if (player != null) {
            try { player.setPlaybackParameters(new PlaybackParameters(speed)); } catch (Exception ignored) {}
        }
    }

    public void setSleepTimer(int minutes) {
        handler.removeCallbacks(sleepRunnable);
        handler.removeCallbacks(sleepFadeRunnable);
        if (player != null) {
            try { player.setVolume(1f); } catch (Exception ignored) {}
        }
        if (minutes <= 0) {
            sleepEndAt = 0;
            getSharedPreferences("yousheng", MODE_PRIVATE).edit().putLong("sleep_end", 0).apply();
            notifyState();
            return;
        }
        long total = minutes * 60000L;
        sleepEndAt = System.currentTimeMillis() + total;
        getSharedPreferences("yousheng", MODE_PRIVATE).edit().putLong("sleep_end", sleepEndAt).apply();
        handler.postDelayed(sleepRunnable, total);
        handler.postDelayed(sleepFadeRunnable, Math.max(0, total - 8000L));
        notifyState();
    }

    public void cancelSleepTimer() {
        handler.removeCallbacks(sleepRunnable);
        handler.removeCallbacks(sleepFadeRunnable);
        sleepEndAt = 0;
        getSharedPreferences("yousheng", MODE_PRIVATE).edit().putLong("sleep_end", 0).apply();
        if (player != null) {
            try { player.setVolume(1f); } catch (Exception ignored) {}
        }
        notifyState();
    }

    public long getSleepEndAt() { return sleepEndAt; }

    public String[] getEqPresets() {
        if (equalizer == null) return new String[]{"均衡器不可用"};
        try {
            short n = equalizer.getNumberOfPresets();
            String[] out = new String[n];
            for (short i = 0; i < n; i++) out[i] = equalizer.getPresetName(i);
            return out;
        } catch (Exception e) {
            return new String[]{"均衡器不可用"};
        }
    }

    public void setEqPreset(int i) {
        if (equalizer == null) return;
        try {
            equalizer.usePreset((short) i);
            getSharedPreferences("yousheng", MODE_PRIVATE).edit().putInt("eq_preset", i).apply();
        } catch (Exception ignored) {}
    }

    /** 实际音频流是否低于用户在设置中的音质偏好。 */
    /** 当前播放的等待/缓冲状态，供播放页和迷你播放器显示。 */
    public String getPlaybackStatusLabel() {
        if (current() == null) return "";
        if (resolving) return "正在解析音源…";
        if (buffering) return "正在缓冲…";
        return "";
    }

    /** 退出私人 FM，但保持当前歌曲继续播放。 */
    public void exitFm() {
        fmMode = false;
        fmRefilling = false;
        fmSeq++;
        notifyState();
        listenerChanged();
    }

    public boolean isStreamBelowPreferredQuality() {
        int pref = Sources.getQualityPref();
        if (pref <= 0) return false;
        String q = streamQuality == null ? "" : streamQuality;
        if (pref == 2) return !q.contains("无损");
        return q.contains("标准") || (streamBitrate > 0 && streamBitrate < 192);
    }

    /** 当前音频流的音质/码率摘要，供播放页显示。 */
    public String getStreamLabel() {
        String q = streamQuality == null ? "" : streamQuality;
        if (q.isEmpty() && streamBitrate <= 0) return "";
        return q + (streamBitrate > 0 ? (q.isEmpty() ? "" : " · ") + streamBitrate + "kbps" : "");
    }

    // ------------------------------------------------------------ 播放状态持久化
    private void savePlaybackState() {
        try {
            org.json.JSONArray arr = new org.json.JSONArray();
            for (Track t : queue) arr.put(t.toJson());
            getSharedPreferences("yousheng", MODE_PRIVATE).edit()
                    .putString("pb_queue", arr.toString())
                    .putInt("pb_index", index)
                    .putInt("pb_pos", getPosition())
                    .putString("pb_key", current() == null ? "" : current().key())
                    .apply();
        } catch (Exception ignored) {}
    }

    private void restorePlaybackState() {
        try {
            SharedPreferences sp = getSharedPreferences("yousheng", MODE_PRIVATE);
            String qj = sp.getString("pb_queue", "");
            if (qj != null && !qj.isEmpty()) {
                org.json.JSONArray arr = new org.json.JSONArray(qj);
                for (int i = 0; i < arr.length(); i++) {
                    org.json.JSONObject o = arr.optJSONObject(i);
                    if (o != null) queue.add(Track.fromJson(o));
                }
                if (!queue.isEmpty()) {
                    index = Math.max(0, Math.min(sp.getInt("pb_index", 0), queue.size() - 1));
                    pendingSeek = sp.getInt("pb_pos", 0);
                    pendingSeekKey = sp.getString("pb_key", "");
                }
            }
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------ 通知
    private void safeStartForeground() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, buildNotification(),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIF_ID, buildNotification());
            }
        } catch (Exception e) {
            Diagnostics.log(this, "player", "前台播放通知启动失败：" + e.getClass().getSimpleName());
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "播放",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        Track t = current();
        String title = t == null ? "由声" : t.title;
        Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;

        PendingIntent prevPi = PendingIntent.getService(this, 1,
                new Intent(this, MusicService.class).setAction(ACTION_PREV), flags);
        PendingIntent togglePi = PendingIntent.getService(this, 2,
                new Intent(this, MusicService.class).setAction(ACTION_TOGGLE), flags);
        PendingIntent nextPi = PendingIntent.getService(this, 3,
                new Intent(this, MusicService.class).setAction(ACTION_NEXT), flags);
        PendingIntent retryPi = PendingIntent.getService(this, 4,
                new Intent(this, MusicService.class).setAction(ACTION_RETRY), flags);
        int playIcon = isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play;
        boolean failed = t != null && !lastError.isEmpty() && lastErrorKey.equals(t.key());

        ensureCover(t);
        if (session != null) {
            session.setMetadata(new MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, t == null ? "" : t.artist)
                    .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, coverBmp)
                    .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, getDuration())
                    .build());
            session.setPlaybackState(new PlaybackStateCompat.Builder()
                    .setActions(PlaybackStateCompat.ACTION_PLAY
                            | PlaybackStateCompat.ACTION_PAUSE
                            | PlaybackStateCompat.ACTION_PLAY_PAUSE
                            | PlaybackStateCompat.ACTION_SKIP_TO_NEXT
                            | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                            | PlaybackStateCompat.ACTION_SEEK_TO)
                    .setState(isPlaying() ? PlaybackStateCompat.STATE_PLAYING : PlaybackStateCompat.STATE_PAUSED,
                            getPosition(), speed, System.currentTimeMillis())
                    .build());
        }
        String contentText = failed ? "播放失败：" + lastError
                : (t == null ? "由声" : (t.artist == null ? "" : t.artist));
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL)
                .setContentTitle(title)
                .setContentText(contentText)
                .setSmallIcon(R.drawable.ic_note)
                .setContentIntent(pi)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .addAction(R.drawable.ic_prev, "上一首", prevPi)
                .addAction(playIcon, "播放/暂停", togglePi)
                .addAction(R.drawable.ic_next, "下一首", nextPi);
        if (failed) b.addAction(R.drawable.ic_play, "重试", retryPi);
        if (coverBmp != null) b.setLargeIcon(coverBmp);
        if (session != null) {
            b.setStyle(new androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(session.getSessionToken())
                    .setShowActionsInCompactView(0, 1, 2));
        }
        return b.build();
    }

    private void ensureCover(Track t) {
        if (t == null) { coverBmp = null; coverFor = ""; return; }
        final String key = t.key();
        if (key.equals(coverFor)) return;
        coverFor = key;
        coverBmp = null;
        new Thread(() -> {
            Bitmap b = null;
            try {
                String url = t.cover;
                if (url == null || url.isEmpty()) url = Sources.coverFor(t);
                if (url != null && !url.isEmpty()) {
                    okhttp3.Request.Builder rb = Http.req(url);
                    if (t.source != null) {
                        if ("bilibili".equals(t.source)) rb.header("Referer", "https://www.bilibili.com/");
                        else if ("netease".equals(t.source)) rb.header("Referer", "https://music.163.com/");
                        else if ("qq".equals(t.source)) rb.header("Referer", "https://y.qq.com/");
                        else if ("kugou".equals(t.source)) rb.header("Referer", "https://www.kugou.com/");
                        else if ("kuwo".equals(t.source)) rb.header("Referer", "https://www.kuwo.cn/");
                    }
                    okhttp3.Response r = Http.CLIENT.newCall(rb.build()).execute();
                    if (r.isSuccessful() && r.body() != null) b = BitmapFactory.decodeStream(r.body().byteStream());
                    if (b != null) t.cover = url;
                }
            } catch (Exception ignored) {}
            final Bitmap fb = b;
            handler.post(() -> {
                if (key.equals(coverFor)) {
                    coverBmp = fb;
                    if (instance != null) {
                        try { instance.safeStartForeground(); } catch (Exception ignored) {}
                    }
                }
            });
        }).start();
    }
}
