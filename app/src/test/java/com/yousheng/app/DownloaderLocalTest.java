package com.yousheng.app;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DownloaderLocalTest {
    @Test public void localSourceIsNeverDownloaded() {
        Track t = new Track();
        t.source = "local";
        assertTrue(Downloader.isLocalSource(t));
    }

    @Test public void contentUriTrackIsTreatedAsLocal() throws Exception {
        Track t = new Track();
        t.source = "netease";
        t.extra = new JSONObject().put("uri", "content://media/external/audio/media/1");
        assertTrue(Downloader.isLocalSource(t));
    }

    @Test public void onlineSourceIsDownloadable() {
        Track t = new Track();
        t.source = "netease";
        t.extra = new JSONObject();
        assertFalse(Downloader.isLocalSource(t));
    }
}
