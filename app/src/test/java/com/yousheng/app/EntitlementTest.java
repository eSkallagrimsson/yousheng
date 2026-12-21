package com.yousheng.app;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class EntitlementTest {
    private static Track track(String source) {
        Track t = new Track();
        t.source = source;
        t.extra = new JSONObject();
        return t;
    }

    @Test public void neteaseVipFee() throws Exception {
        Track t = track("netease");
        Entitlement.apply(t, new JSONObject("{\"fee\":1}"));
        assertEquals("会员标记", Entitlement.label(t));
    }

    @Test public void neteasePaidFee() throws Exception {
        Track t = track("netease");
        Entitlement.apply(t, new JSONObject("{\"fee\":4}"));
        assertEquals("付费标记", Entitlement.label(t));
    }

    @Test public void trialLabelWinsOverVip() throws Exception {
        Track t = track("netease");
        Entitlement.apply(t, new JSONObject("{\"fee\":1,\"is_trial\":true}"));
        assertEquals("仅试听", Entitlement.label(t));
    }

    @Test public void regionLabelWinsOverTrial() throws Exception {
        Track t = track("kuwo");
        Entitlement.apply(t, new JSONObject("{\"regionLimited\":1,\"is_trial\":true}"));
        assertEquals("地区受限", Entitlement.label(t));
    }

    @Test public void noDownloadFlag() throws Exception {
        Track t = track("qq");
        Entitlement.apply(t, new JSONObject("{\"canDownload\":\"0\"}"));
        assertEquals("不可下载", Entitlement.label(t));
    }

    @Test public void qqPayPlayMarksPaid() throws Exception {
        Track t = track("qq");
        Entitlement.apply(t, new JSONObject("{\"pay\":{\"pay_play\":1}}"));
        assertEquals("付费标记", Entitlement.label(t));
    }

    @Test public void downloadableTrackHasNoRestrictionLabel() throws Exception {
        Track t = track("kuwo");
        Entitlement.apply(t, new JSONObject("{\"canDownload\":\"1\",\"vip\":false}"));
        assertEquals("", Entitlement.label(t));
    }

    @Test public void localTrackIsLabeledLocal() {
        assertEquals("本地", Entitlement.label(track("local")));
    }
}
