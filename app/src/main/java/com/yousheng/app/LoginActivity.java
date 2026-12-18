package com.yousheng.app;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 在 App 内登录原平台网页（WebView），登录完成后抓取 Cookie 交给 SyncCenter 保存并同步。
 * source: netease / qq / kugou / kuwo / bilibili / fivesing
 */
public class LoginActivity extends Activity {

    public static final String EXTRA_SOURCE = "source";

    /** 清除应用内所有 WebView 登录态与缓存；退出账号时一起调用，避免下次登录自动带出旧账号。 */
    public static void clearWebSession() {
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.removeAllCookies(null);
            cm.flush();
        } catch (Exception ignored) {}
        try {
            android.webkit.WebStorage.getInstance().deleteAllData();
        } catch (Exception ignored) {}
    }

    private static final String[][] CFG = {
            {"netease", "https://music.163.com/login", "https://music.163.com", "网易云音乐"},
            {"qq", "https://y.qq.com/", "https://y.qq.com", "QQ音乐"},
            {"kugou", "https://www.kugou.com/", "https://www.kugou.com", "酷狗音乐"},
            {"kuwo", "https://www.kuwo.cn/", "https://www.kuwo.cn", "酷我音乐"},
            {"bilibili", "https://passport.bilibili.com/login", "https://api.bilibili.com", "哔哩哔哩"},
            {"fivesing", "http://www.5sing.kugou.com/", "http://www.5sing.kugou.com", "5sing"},
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String source = getIntent().getStringExtra(EXTRA_SOURCE);
        String[] cfg = null;
        if (source != null) {
            for (String[] c : CFG) {
                if (c[0].equals(source)) { cfg = c; break; }
            }
        }
        if (cfg == null) { finish(); return; }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.color(this, R.color.bg));

        TextView title = new TextView(this);
        title.setText(cfg[3] + " · 登录后点「完成登录」");
        title.setTextColor(Ui.color(this, R.color.text));
        title.setTextSize(15);
        title.setPadding(28, 50, 28, 18);
        root.addView(title);

        Button done = new Button(this);
        done.setText("完成登录");
        done.setTextColor(0xFFFFFFFF);
        done.setBackgroundColor(Ui.color(this, R.color.accent));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(28, 0, 28, 16);
        root.addView(done, lp);

        WebView wv = new WebView(this);
        WebSettings ws = wv.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setUserAgentString("Mozilla/5.0 (Linux; Android 10; Pixel 3) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36");

        final CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(wv, true);
        wv.setWebViewClient(new WebViewClient());
        root.addView(wv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        wv.loadUrl(cfg[1]);

        final String src = cfg[0], host = cfg[2];
        done.setOnClickListener(v -> {
            String cookie = cm.getCookie(host);
            if (cookie == null || cookie.trim().isEmpty()) {
                Toast.makeText(this, "还没有拿到登录 Cookie，请先在页面里完成登录", Toast.LENGTH_LONG).show();
                return;
            }
            SyncCenter.saveCookie(src, cookie);
            Toast.makeText(this, "已保存登录状态，正在同步账号数据…", Toast.LENGTH_SHORT).show();
            wv.stopLoading();
            setResult(RESULT_OK);
            finish();
        });
    }
}
