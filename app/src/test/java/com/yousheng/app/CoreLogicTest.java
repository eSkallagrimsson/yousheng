package com.yousheng.app;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 纯逻辑单元测试：JVM 上直接跑，不依赖手机。 */
public class CoreLogicTest {

    @Test public void lrcParsesMultiTagsFractionsAndSorts() {
        List<LrcParser.Line> lines = LrcParser.parse(
                "[00:10.00][01:00.5]副歌\n"
                        + "[ar:Some Artist]\n"
                        + "[00:05.25]第一句\n"
                        + "[00:05.250]\n");
        assertEquals(3, lines.size());
        assertEquals(5250, lines.get(0).timeMs);
        assertEquals("第一句", lines.get(0).text);
        assertEquals(10000, lines.get(1).timeMs);
        assertEquals("副歌", lines.get(1).text);
        assertEquals(60500, lines.get(2).timeMs);
        assertEquals("副歌", lines.get(2).text);
    }

    @Test public void lrcHandlesNullAndEmpty() {
        assertEquals(0, LrcParser.parse(null).size());
        assertEquals(0, LrcParser.parse("\n[00:01.00]\n").size());
    }

    @Test public void normalizationKeepsAllLanguagesAndDropsVersionSuffix() {
        assertEquals("игла", Sources.normalizeName("Игла (Live)"));
        assertEquals("пикник", Sources.normalizeName("Пикник"));
        assertEquals("夜曲", Sources.normalizeName("夜曲（伴奏）"));
        assertEquals(Sources.normalizeName("Hello"), Sources.normalizeName("Hello (Live)"));
        assertEquals("hello|adele", Sources.normalizeName("Hello!") + "|" + Sources.normalizeName("Adele"));
    }

    @Test public void dayKeyIsYearMonthDay() {
        assertTrue(Recommend.dayKey().matches("\\d{4}-\\d{2}-\\d{2}"));
    }

    @Test public void downloadRetriesOnlyTransientNetworkErrors() {
        assertTrue(Downloader.isTransient(new java.io.IOException("timeout")));
        assertEquals(false, Downloader.isTransient(new IllegalStateException("bad data")));
    }
}
