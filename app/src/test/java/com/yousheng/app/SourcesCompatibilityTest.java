package com.yousheng.app;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SourcesCompatibilityTest {
    private static Track track(String title, String artist, int duration) {
        Track t = new Track();
        t.title = title;
        t.artist = artist;
        t.duration = duration;
        return t;
    }

    @Test public void acceptsSameTitleArtistAndDuration() {
        assertTrue(Sources.compatibleTrack(track("Hello", "Adele", 295),
                track("Hello", "Adele", 295)));
    }

    @Test public void rejectsDifferentTitle() {
        assertFalse(Sources.compatibleTrack(track("Hello", "Adele", 295),
                track("Rolling in the Deep", "Adele", 295)));
    }

    @Test public void rejectsDifferentKnownArtist() {
        assertFalse(Sources.compatibleTrack(track("Hello", "Adele", 295),
                track("Hello", "Someone Else", 295)));
    }

    @Test public void allowsUnknownArtistWhenCandidateHasArtist() {
        assertTrue(Sources.compatibleTrack(track("Hello", "未知", 295),
                track("Hello", "Adele", 295)));
    }

    @Test public void rejectsDurationFarOutsideTolerance() {
        assertFalse(Sources.compatibleTrack(track("Hello", "Adele", 60),
                track("Hello", "Adele", 300)));
    }

    @Test public void acceptsDurationWithinTolerance() {
        assertTrue(Sources.compatibleTrack(track("Hello", "Adele", 300),
                track("Hello", "Adele", 420)));
    }

    @Test public void acceptsVersionSuffixInTitle() {
        assertTrue(Sources.compatibleTrack(track("Hello (Live)", "Adele", 300),
                track("Hello", "Adele", 300)));
    }

    @Test public void acceptsUnknownDurations() {
        assertTrue(Sources.compatibleTrack(track("Hello", "Adele", 0),
                track("Hello", "Adele", 0)));
    }
}
