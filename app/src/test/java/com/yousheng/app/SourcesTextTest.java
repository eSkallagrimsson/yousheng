package com.yousheng.app;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class SourcesTextTest {
    @Test public void normalizesEnglishPunctuationAndVersionSuffix() {
        assertEquals("helloworld", Sources.normalizeName("Hello, World! (Live)"));
    }

    @Test public void removesChineseVersionSuffix() {
        assertEquals("歌曲", Sources.normalizeName("歌曲（伴奏）[KTV]"));
    }

    @Test public void handlesNullAndEmpty() {
        assertEquals("", Sources.normalizeName(null));
        assertEquals("", Sources.normalizeName(""));
    }

    @Test public void mergeKeyIgnoresCasePunctuationAndParentheses() {
        Track a = new Track();
        a.title = "Hello (Live)";
        a.artist = "Adele";
        Track b = new Track();
        b.title = "hello!";
        b.artist = "ADELE";
        assertEquals(Sources.mergeKey(a), Sources.mergeKey(b));
    }

    @Test public void mergeKeySeparatesDifferentArtists() {
        Track a = new Track();
        a.title = "Hello";
        a.artist = "Adele";
        Track b = new Track();
        b.title = "Hello";
        b.artist = "Someone Else";
        assertNotEquals(Sources.mergeKey(a), Sources.mergeKey(b));
    }
}
