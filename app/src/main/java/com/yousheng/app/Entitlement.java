package com.yousheng.app;

import android.content.Context;
import android.widget.Toast;

import org.json.JSONObject;

/** 根据平台响应标记权益/受限/下载权限，仅做提示与下载前检查，不解锁任何受限内容。 */
public final class Entitlement {
    private Entitlement() {}

    public static void apply(Track t, JSONObject d) {
        if (t == null || t.extra == null || d == null) return;
        try {
            int fee = "netease".equals(t.source) ? d.optInt("fee", -1) : -1;
            JSONObject pay = d.optJSONObject("pay");
            if (yes(d, "regionLimited") || yes(d, "area_limit")) t.extra.put("ent_region", true);
            if (yes(d, "isPreview") || yes(d, "is_trial") || yes(d, "is_upower_preview")) {
                t.extra.put("ent_trial", true);
            }
            if (yes(d, "vip") || fee == 1 || fee == 8) t.extra.put("ent_vip", true);
            if (fee == 4 || yes(pay, "pay_play") || yes(d, "is_paid")) t.extra.put("ent_paid", true);
            if (d.has("canDownload")
                    && ("0".equals(d.optString("canDownload")) || "false".equals(d.optString("canDownload")))) {
                t.extra.put("ent_no_dl", true);
            }
        } catch (Exception ignored) {}
    }

    private static boolean yes(JSONObject d, String key) {
        return d != null && (d.optBoolean(key, false) || d.optInt(key, 0) == 1);
    }

    public static String label(Track t) {
        if (t == null || t.extra == null) return "";
        if ("local".equals(t.source)) return "本地";
        if (yes(t.extra, "ent_region")) return "地区受限";
        if (yes(t.extra, "ent_trial")) return "仅试听";
        if (yes(t.extra, "ent_no_dl")) return "不可下载";
        if (yes(t.extra, "ent_paid")) return "付费标记";
        if (yes(t.extra, "ent_vip")) return "会员标记";
        return "";
    }

    public static boolean allowDownload(Context c, Track t) {
        String label = label(t);
        if (c != null && ("地区受限".equals(label) || "仅试听".equals(label) || "不可下载".equals(label))) {
            Toast.makeText(c, label + "，请在官方平台核对授权，或导入已有音频", Toast.LENGTH_LONG).show();
            return false;
        }
        return true;
    }

    public static void annotate(android.widget.TextView v, Track t) {
        if (v == null || t == null) return;
        String s = label(t);
        if (!s.isEmpty()) {
            CharSequence old = v.getText();
            v.setText(s + "  ·  " + (old == null ? "" : old));
        }
    }
}
