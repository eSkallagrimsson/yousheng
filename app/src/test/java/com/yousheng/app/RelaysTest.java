package com.yousheng.app;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class RelaysTest {
    @Test public void detectsAudioExtensionsAndIgnoresQuery() {
        assertEquals("flac", Relays.extOf("https://cdn.example/a.FLAC?token=1"));
        assertEquals("m4a", Relays.extOf("https://cdn.example/a.m4a#t"));
        assertEquals("ogg", Relays.extOf("https://cdn.example/a.ogg"));
        assertEquals("wav", Relays.extOf("https://cdn.example/a.wav?x=1"));
    }

    @Test public void defaultsToMp3ForUnknownExtension() {
        assertEquals("mp3", Relays.extOf("https://cdn.example/stream"));
        assertEquals("mp3", Relays.extOf("https://cdn.example/a.aac"));
        assertEquals("mp3", Relays.extOf("https://cdn.example/a.mp3"));
        assertEquals("mp3", Relays.extOf(null));
    }

    @Test public void mapsMimeTypes() {
        assertEquals("audio/flac", Relays.mimeOf("flac"));
        assertEquals("audio/mp4", Relays.mimeOf("m4a"));
        assertEquals("audio/ogg", Relays.mimeOf("ogg"));
        assertEquals("audio/wav", Relays.mimeOf("wav"));
        assertEquals("audio/mpeg", Relays.mimeOf("mp3"));
        assertEquals("audio/mpeg", Relays.mimeOf("unknown"));
        assertEquals("audio/flac", Relays.mimeOf("FLAC"));
        assertEquals("audio/mpeg", Relays.mimeOf(null));
    }
}
