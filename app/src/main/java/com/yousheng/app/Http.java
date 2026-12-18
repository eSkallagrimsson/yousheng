package com.yousheng.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** 全局 HTTP 客户端（OkHttp） */
public final class Http {

    public static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    public static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build();

    /** 快速超时客户端：给解析中转、完整性探测这类"挂了就换下一个"的请求用 */
    public static final OkHttpClient SHORT = CLIENT.newBuilder()
            .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build();

    /**
     * 每个线程可以临时指定一个客户端，用于“整批搜索请求一起取消”和短超时的封面解析。
     * 没有指定时仍使用全局 CLIENT。
     */
    private static final ThreadLocal<OkHttpClient> THREAD_CLIENT = new ThreadLocal<>();

    public static void setThreadClient(OkHttpClient client) {
        if (client == null) THREAD_CLIENT.remove();
        else THREAD_CLIENT.set(client);
    }

    public static void clearThreadClient() {
        THREAD_CLIENT.remove();
    }

    private static OkHttpClient activeClient() {
        OkHttpClient c = THREAD_CLIENT.get();
        return c == null ? CLIENT : c;
    }

    /** 独立 dispatcher / 连接池的短超时客户端：取消它不会影响封面和下载等其他请求。 */
    public static OkHttpClient newIsolatedShortClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .writeTimeout(5, TimeUnit.SECONDS)
                .callTimeout(6, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build();
    }

    private Http() {}

    public static Request.Builder req(String url) {
        return new Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Accept", "*/*")
                .header("Accept-Language", "zh-CN,zh;q=0.9");
    }

    public static String getText(String url, Map<String, String> headers) throws IOException {
        return getText(url, headers, activeClient());
    }

    public static String getText(String url, Map<String, String> headers, OkHttpClient client)
            throws IOException {
        Request.Builder b = req(url);
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getValue() != null) b.header(e.getKey(), e.getValue());
            }
        }
        try (Response r = client.newCall(b.build()).execute()) {
            if (!r.isSuccessful()) throw new IOException("HTTP " + r.code());
            ResponseBody body = r.body();
            return body == null ? "" : body.string();
        }
    }

    public static String getText(String url) throws IOException {
        return getText(url, null);
    }

    public static JSONObject getJson(String url, Map<String, String> headers) throws IOException {
        try {
            return new JSONObject(getText(url, headers));
        } catch (org.json.JSONException e) {
            throw new IOException("bad json", e);
        }
    }

    public static JSONObject getJson(String url) throws IOException {
        return getJson(url, null);
    }

    /** 发 1 字节 Range 请求拿总长度，失败返回 -1 */
    public static long contentLength(String url, Map<String, String> headers) {
        try {
            Request.Builder b = req(url);
            if (headers != null) {
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    if (e.getValue() != null) b.header(e.getKey(), e.getValue());
                }
            }
            b.header("Range", "bytes=0-0");
            try (Response r = activeClient().newCall(b.build()).execute()) {
                String cr = r.header("Content-Range");
                if (cr != null && cr.contains("/")) {
                    try { return Long.parseLong(cr.substring(cr.lastIndexOf('/') + 1)); }
                    catch (NumberFormatException ignored) {}
                }
                String cl = r.header("Content-Length");
                if (cl != null) {
                    try { return Long.parseLong(cl); } catch (NumberFormatException ignored) {}
                }
            }
        } catch (Exception ignored) {}
        return -1;
    }

    public static String postJson(String url, JSONObject body, Map<String, String> headers)
            throws IOException {
        return postJson(url, body, headers, activeClient());
    }

    public static String postJson(String url, JSONObject body, Map<String, String> headers,
                                  OkHttpClient client) throws IOException {
        Request.Builder b = req(url).post(okhttp3.RequestBody.create(
                body.toString(), okhttp3.MediaType.get("application/json; charset=utf-8")));
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getValue() != null) b.header(e.getKey(), e.getValue());
            }
        }
        try (Response r = client.newCall(b.build()).execute()) {
            if (!r.isSuccessful()) throw new IOException("HTTP " + r.code());
            ResponseBody rb = r.body();
            return rb == null ? "" : rb.string();
        }
    }

    public static JSONArray optArray(JSONObject o, String name) {
        JSONArray a = o == null ? null : o.optJSONArray(name);
        return a == null ? new JSONArray() : a;
    }
}
