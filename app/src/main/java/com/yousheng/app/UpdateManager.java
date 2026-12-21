package com.yousheng.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * 在线更新：读取 version.json → 比较 versionCode → 下载 APK → FileProvider 安装。
 *
 * version.json 格式（可放在任意静态服务器 / GitHub Pages / 对象存储）：
 * {
 *   "versionCode": 2,
 *   "versionName": "1.1.0",
 *   "apkUrl": "yousheng.apk",        // 支持相对文件名或绝对 URL，必须为 HTTPS
 *   "sha256": "安装包 SHA-256 十六进制值", // 必填
 *   "changelog": "新增…\n修复…"
 * }
 *
 * 更新源地址保存在 SharedPreferences("yousheng") 的 update_url 里，
 * 我的 → 检查更新：点击检查，长按修改更新源地址。
 * 安全策略：更新地址与安装包地址只允许 HTTPS；下载完成后校验 SHA-256、
 * 包名、versionCode 与签名证书（必须与当前安装的由声一致）才会拉起安装器。
 */
public class UpdateManager {

    private static final String PREF = "yousheng";
    private static final String KEY_URL = "update_url";
    private static final String KEY_PENDING_APK = "pending_update_apk";

    private static String url(Context c) {
        String saved = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_URL, "");
        if (saved != null && !saved.trim().isEmpty() && isHttps(saved.trim())) return saved.trim();
        return BuildConfig.UPDATE_MANIFEST_URL == null ? "" : BuildConfig.UPDATE_MANIFEST_URL.trim();
    }

    private static boolean isTrial(Activity act) {
        return act != null && act.getPackageName() != null
                && act.getPackageName().endsWith(".trial");
    }

    /** 启动后静默检查：12 小时内最多一次，只在新版本到来时弹窗。 */
    public static void autoCheck(Activity act) {
        if (act == null || isTrial(act)) return;
        SharedPreferences sp = act.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long last = sp.getLong("last_update_check", 0);
        long lastAttempt = sp.getLong("last_update_attempt", 0);
        if (now - last < 12L * 3600L * 1000L || now - lastAttempt < 10L * 60L * 1000L) return;
        if (url(act).isEmpty()) return;
        sp.edit().putLong("last_update_attempt", now).apply();
        checkInternal(act, true);
    }

    /** 用户授权未知来源安装后回到应用，自动继续安装待安装包。 */
    public static void maybeInstallPending(Activity act) {
        if (act == null || isTrial(act)) return;
        SharedPreferences sp = act.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        String path = sp.getString(KEY_PENDING_APK, "");
        if (path == null || path.isEmpty()) return;
        File f = new File(path);
        if (!f.exists()) {
            sp.edit().remove(KEY_PENDING_APK).apply();
            return;
        }
        if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()) return;
        sp.edit().remove(KEY_PENDING_APK).apply();
        install(act, f);
    }

    private static void setUrl(Context c, String u) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_URL, u).apply();
    }

    /** 弹窗修改更新源地址，保存后可选立即检查 */
    public static void promptUrl(Activity act, boolean thenCheck) {
        EditText e = new EditText(act);
        e.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        e.setHint("https://example.com/yousheng/version.json");
        e.setText(url(act));
        new AlertDialog.Builder(act)
                .setTitle("更新源地址")
                .setMessage("填写 version.json 的完整 HTTPS 地址；apkUrl 可写相对文件名；清单需包含 sha256")
                .setView(e)
                .setPositiveButton("保存", (d, w) -> {
                    String u = e.getText().toString().trim();
                    if (!u.isEmpty() && !isHttps(u)) {
                        Toast.makeText(act, "更新地址必须使用 HTTPS", Toast.LENGTH_LONG).show();
                        return;
                    }
                    setUrl(act, u);
                    Toast.makeText(act, "已保存", Toast.LENGTH_SHORT).show();
                    if (thenCheck) check(act);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static int versionCode(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionCode;
        } catch (Exception e) { return 0; }
    }

    private static String versionName(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName == null ? "?" : pi.versionName;
        } catch (Exception e) { return "?"; }
    }

    /** 检查更新（后台线程请求，主线程弹窗） */
    public static void check(Activity act) {
        if (isTrial(act)) {
            Toast.makeText(act, "独立测试版不接收正式版更新", Toast.LENGTH_SHORT).show();
            return;
        }
        checkInternal(act, false);
    }

    private static void checkInternal(final Activity act, final boolean silent) {
        final String u = url(act);
        if (u.isEmpty()) {
            if (silent) return;
            promptUrl(act, true);
            return;
        }
        if (!isHttps(u)) {
            if (!silent) {
                Toast.makeText(act, "更新地址必须使用 HTTPS，请重新设置", Toast.LENGTH_LONG).show();
                promptUrl(act, false);
            }
            return;
        }
        if (!silent) Toast.makeText(act, "正在检查更新…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            JSONObject info = null;
            String err = null;
            Map<String, String> headers = new HashMap<>();
            headers.put("Cache-Control", "no-cache");
            java.util.List<String> manifestUrls = new ArrayList<>();
            manifestUrls.add(u);
            if (u.contains("github.com/eSkallagrimsson/yousheng/")) {
                manifestUrls.add("https://gh-proxy.com/" + u);
                manifestUrls.add("https://cdn.jsdelivr.net/gh/eSkallagrimsson/yousheng@main/version.json");
            }
            for (String manifestUrl : manifestUrls) {
                try {
                    info = new JSONObject(Http.getText(manifestUrl, headers, Http.CLIENT));
                    if (info != null) break;
                } catch (Exception ex) {
                    err = ex.getClass().getSimpleName() + " " + ex.getMessage();
                }
            }
            final JSONObject fInfo = info;
            final String fErr = err;
            act.runOnUiThread(() -> {
                if (fInfo == null) {
                    Diagnostics.log(act, "update", "检查更新失败：" + fErr);
                    if (!silent) Toast.makeText(act, "检查失败：" + fErr, Toast.LENGTH_LONG).show();
                    return;
                }
                act.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                        .putLong("last_update_check", System.currentTimeMillis()).apply();
                int remote = fInfo.optInt("versionCode", 0);
                int cur = versionCode(act);
                if (remote <= cur) {
                    if (!silent) Toast.makeText(act, "已是最新版本 v" + versionName(act), Toast.LENGTH_SHORT).show();
                    return;
                }
                final SharedPreferences sp = act.getSharedPreferences(PREF, Context.MODE_PRIVATE);
                if (silent && remote <= sp.getInt("update_skip_version", 0)) return;
                final String name = fInfo.optString("versionName", String.valueOf(remote));
                final String log = fInfo.optString("changelog", "");
                final String sha = fInfo.optString("sha256", "").trim().toLowerCase(Locale.ROOT);
                if (!sha.matches("[0-9a-f]{64}")) {
                    if (!silent) Toast.makeText(act, "更新清单缺少有效的 SHA-256 校验值，已取消更新", Toast.LENGTH_LONG).show();
                    return;
                }
                String apk = fInfo.optString("apkUrl", "").trim();
                if (apk.isEmpty()) {
                    if (!silent) Toast.makeText(act, "更新清单缺少安装包地址", Toast.LENGTH_LONG).show();
                    return;
                }
                if (!apk.startsWith("http")) {
                    try { apk = new URL(new URL(u), apk).toString(); } catch (Exception ignored) {}
                }
                if (!isHttps(apk)) {
                    if (!silent) Toast.makeText(act, "安装包地址必须使用 HTTPS", Toast.LENGTH_LONG).show();
                    return;
                }
                String apkMirror = fInfo.optString("apkUrlMirror", "").trim();
                if (!apkMirror.isEmpty()) {
                    if (!apkMirror.startsWith("http")) {
                        try { apkMirror = new URL(new URL(u), apkMirror).toString(); } catch (Exception ignored) {}
                    }
                    if (!isHttps(apkMirror)) apkMirror = "";
                }
                final String fApk = apk;
                final String fApkMirror = apkMirror;
                new AlertDialog.Builder(act)
                        .setTitle("发现新版本 v" + name)
                        .setMessage((log.isEmpty() ? "有新版本可用" : log)
                                + "\n\n当前版本 v" + versionName(act)
                                + "\n下载后会校验 SHA-256 与签名证书")
                        .setPositiveButton("立即更新", (d, w) -> download(act, fApk, fApkMirror, name, sha, remote))
                        .setNeutralButton("跳过此版本", (d, w) -> {
                            sp.edit().putInt("update_skip_version", remote).apply();
                            Toast.makeText(act, "已跳过该版本，可在设置中手动检查更新", Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton("稍后", null)
                        .show();
            });
        }).start();
    }

    /** 下载 APK（支持缓存复用、断点续传、镜像回退与自动重试），完成后校验并拉起安装。 */
    private static void download(final Activity act, final String apkUrl, final String apkMirror,
                                 final String versionName, final String expectedSha, final int expectedVersion) {
        final Handler ui = new Handler(Looper.getMainLooper());
        final LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 36, 48, 20);
        final TextView label = new TextView(act);
        label.setText("正在准备更新 v" + versionName + " …");
        final ProgressBar bar = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        box.addView(label);
        box.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final AlertDialog dlg = new AlertDialog.Builder(act)
                .setTitle("更新")
                .setView(box)
                .setCancelable(false)
                .setNegativeButton("取消", (d, w) -> d.cancel())
                .create();
        dlg.show();

        new Thread(() -> {
            File dir = act.getExternalFilesDir("update");
            if (dir == null) dir = act.getFilesDir();
            if (!dir.exists()) dir.mkdirs();
            final File apk = new File(dir, "yousheng.apk");
            String err = null;
            boolean ok = false;
            try {
                if (apk.exists() && apk.length() > 100000
                        && expectedSha.equalsIgnoreCase(sha256(apk))
                        && verifyApk(act, apk, expectedVersion)) {
                    final File cached = apk;
                    ui.post(() -> {
                        if (dlg.isShowing()) dlg.dismiss();
                        install(act, cached);
                    });
                    return;
                }
                java.util.List<String> sources = new ArrayList<>();
                sources.add(apkUrl);
                if (apkMirror != null && !apkMirror.isEmpty() && !sources.contains(apkMirror)) sources.add(apkMirror);
                if (apkUrl.contains("github.com/")) {
                    String proxied = "https://gh-proxy.com/" + apkUrl;
                    if (!sources.contains(proxied)) sources.add(proxied);
                }
                boolean downloaded = false;
                for (String src : sources) {
                    if (downloaded) break;
                    for (int attempt = 0; attempt < 2 && !downloaded; attempt++) {
                        final long existing = apk.exists() ? apk.length() : 0;
                        try {
                            Request.Builder rb = Http.req(src);
                            if (existing > 0) rb.header("Range", "bytes=" + existing + "-");
                            try (Response r = Http.CLIENT.newCall(rb.build()).execute()) {
                                int code = r.code();
                                if (code == 416 && existing > 0) {
                                    downloaded = apk.length() > 100000;
                                    break;
                                }
                                if (!r.isSuccessful()) throw new java.io.IOException("HTTP " + code);
                                ResponseBody body = r.body();
                                if (body == null) throw new java.io.IOException("空响应");
                                long remaining = body.contentLength();
                                boolean resumed = code == 206 && existing > 0;
                                long base = resumed ? existing : 0;
                                long total = remaining > 0 ? base + remaining : 0;
                                if (total <= 0) ui.post(() -> bar.setIndeterminate(true));
                                try (InputStream in = body.byteStream();
                                     FileOutputStream out = new FileOutputStream(apk, resumed)) {
                                    byte[] buf = new byte[65536];
                                    long done = base, lastPost = 0;
                                    int n;
                                    while ((n = in.read(buf)) > 0) {
                                        out.write(buf, 0, n);
                                        done += n;
                                        if (total > 0 && (done - lastPost > total / 50 || done >= total)) {
                                            lastPost = done;
                                            final int pct = (int) Math.min(100, done * 100 / total);
                                            ui.post(() -> {
                                                if (bar.isIndeterminate()) bar.setIndeterminate(false);
                                                bar.setProgress(pct);
                                                label.setText("正在下载 v" + versionName + " … " + pct + "%");
                                            });
                                        }
                                    }
                                }
                                if (total > 0 && apk.length() < total) {
                                    throw new java.io.IOException("下载中断，将自动续传");
                                }
                                downloaded = apk.length() > 100000;
                                if (!downloaded) throw new java.io.IOException("文件不完整");
                            }
                        } catch (Exception ex) {
                            err = ex.getClass().getSimpleName() + " " + ex.getMessage();
                            try { Thread.sleep(400L * (attempt + 1)); } catch (InterruptedException ignored) {}
                        }
                    }
                }
                if (downloaded) {
                    String actualSha = sha256(apk);
                    if (!expectedSha.equalsIgnoreCase(actualSha)) {
                        err = "安装包校验失败（SHA-256 不一致）";
                        try { apk.delete(); } catch (Exception ignored) {}
                    } else if (!verifyApk(act, apk, expectedVersion)) {
                        err = "安装包校验失败（签名、包名或版本号不一致）";
                        try { apk.delete(); } catch (Exception ignored) {}
                    } else {
                        ok = true;
                    }
                } else if (err == null) {
                    err = "下载失败";
                }
            } catch (Exception ex) {
                err = ex.getClass().getSimpleName() + " " + ex.getMessage();
            }
            final String fErr = err;
            final boolean fOk = ok;
            ui.post(() -> {
                if (dlg.isShowing()) dlg.dismiss();
                if (!fOk) {
                    Diagnostics.log(act, "update", "更新失败：" + fErr);
                    Toast.makeText(act, "更新失败：" + fErr, Toast.LENGTH_LONG).show();
                    return;
                }
                Diagnostics.log(act, "update", "更新包下载并校验成功，准备安装");
                install(act, apk);
            });
        }).start();
    }

    private static boolean isHttps(String u) {
        try {
            return u != null && "https".equalsIgnoreCase(Uri.parse(u).getScheme());
        } catch (Exception e) {
            return false;
        }
    }

    private static String sha256(File file) {
        try (FileInputStream in = new FileInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format(Locale.US, "%02x", x));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** 安装包必须同包名、同 versionCode，并且签名证书与当前安装的由声一致。 */
    private static boolean verifyApk(Context ctx, File apk, int expectedVersion) {
        try {
            PackageManager pm = ctx.getPackageManager();
            int flags = Build.VERSION.SDK_INT >= 28
                    ? PackageManager.GET_SIGNING_CERTIFICATES
                    : PackageManager.GET_SIGNATURES;
            PackageInfo current = pm.getPackageInfo(ctx.getPackageName(), flags);
            PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
            if (archive == null) return false;
            if (!ctx.getPackageName().equals(archive.packageName)) return false;
            if (expectedVersion > 0 && archive.versionCode != expectedVersion) return false;
            String a = signerSet(current);
            String b = signerSet(archive);
            if (a.isEmpty()) {
                try {
                    a = signerSet(pm.getPackageInfo(ctx.getPackageName(), PackageManager.GET_SIGNATURES));
                } catch (Exception ignored) {}
            }
            if (b.isEmpty()) {
                try {
                    b = signerSet(pm.getPackageArchiveInfo(apk.getAbsolutePath(), PackageManager.GET_SIGNATURES));
                } catch (Exception ignored) {}
            }
            return !a.isEmpty() && a.equals(b);
        } catch (Exception e) {
            return false;
        }
    }

    private static String signerSet(PackageInfo pi) {
        if (pi == null) return "";
        try {
            Signature[] sigs = null;
            if (Build.VERSION.SDK_INT >= 28) {
                SigningInfo si = pi.signingInfo;
                if (si != null) {
                    try { sigs = si.getApkContentsSigners(); } catch (Exception ignored) {}
                }
            }
            if (sigs == null || sigs.length == 0) sigs = pi.signatures;
            if (sigs == null || sigs.length == 0) return "";
            List<String> list = new ArrayList<>();
            for (Signature s : sigs) {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                byte[] d = md.digest(s.toByteArray());
                StringBuilder sb = new StringBuilder();
                for (byte x : d) sb.append(String.format(Locale.US, "%02x", x));
                list.add(sb.toString());
            }
            Collections.sort(list);
            return android.text.TextUtils.join(",", list);
        } catch (Exception e) {
            return "";
        }
    }

    /** 拉起系统安装器 */
    public static void install(Activity act, File apk) {
        if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()) {
            act.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                    .putString(KEY_PENDING_APK, apk.getAbsolutePath()).apply();
            Toast.makeText(act, "请允许「由声」安装未知应用，授权后返回会自动继续安装", Toast.LENGTH_LONG).show();
            Uri pkg = Uri.parse("package:" + act.getPackageName());
            try {
                act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkg));
            } catch (Exception first) {
                try {
                    act.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg));
                } catch (Exception ignored) {
                    Diagnostics.log(act, "update", "系统未找到安装未知应用设置页：" + first.getClass().getSimpleName());
                    Toast.makeText(act, "请在系统设置中手动开启「安装未知应用」后重试", Toast.LENGTH_LONG).show();
                }
            }
            return;
        }
        try {
            act.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                    .remove(KEY_PENDING_APK).apply();
            Uri uri = FileProvider.getUriForFile(act, act.getPackageName() + ".fileprovider", apk);
            String mime = "application/vnd.android.package-archive";
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, mime);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            i.setClipData(android.content.ClipData.newUri(act.getContentResolver(), "apk", uri));
            try {
                act.startActivity(i);
            } catch (Exception first) {
                // 个别 OEM 安装器只注册 ACTION_INSTALL_PACKAGE，作为兼容回退。
                Intent alt = new Intent(Intent.ACTION_INSTALL_PACKAGE);
                alt.setDataAndType(uri, mime);
                alt.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                alt.setClipData(android.content.ClipData.newUri(act.getContentResolver(), "apk", uri));
                act.startActivity(alt);
            }
        } catch (Exception e) {
            Diagnostics.log(act, "update", "拉起安装器失败：" + e.getClass().getSimpleName());
            Toast.makeText(act, "安装失败：" + e.getClass().getSimpleName(), Toast.LENGTH_LONG).show();
        }
    }
}
