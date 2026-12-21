package com.yousheng.app;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SearchFiltersTest {
    private static Track track(String title, int duration, String source) {
        Track t = new Track();
        t.title = title;
        t.artist = "artist";
        t.duration = duration;
        t.source = source;
        return t;
    }

    @Test public void filtersBySource() {
        List<Track> input = Arrays.asList(track("A", 100, "netease"), track("B", 100, "qq"));
        List<Track> out = SearchFilters.apply(input, "qq", 0, 0, s -> s);
        assertEquals(1, out.size());
        assertEquals("B", out.get(0).title);
    }

    @Test public void appliesDurationBuckets() {
        List<Track> input = Arrays.asList(track("short", 179, "qq"), track("mid1", 180, "qq"),
                track("mid2", 360, "qq"), track("long", 361, "qq"));
        assertEquals(1, SearchFilters.apply(input, "", 1, 0, s -> s).size());
        assertEquals(2, SearchFilters.apply(input, "", 2, 0, s -> s).size());
        List<Track> longList = SearchFilters.apply(input, "", 3, 0, s -> s);
        assertEquals(1, longList.size());
        assertEquals("long", longList.get(0).title);
    }

    @Test public void sortsByTitleAndDuration() {
        List<Track> input = new ArrayList<>(Arrays.asList(
                track("beta", 300, "qq"), track("Alpha", 100, "qq"), track("gamma", 200, "qq")));
        List<Track> byTitle = SearchFilters.apply(input, "", 0, 1, s -> s);
        assertEquals("Alpha", byTitle.get(0).title);
        List<Track> asc = SearchFilters.apply(input, "", 0, 2, s -> s);
        assertEquals(100, asc.get(0).duration);
        List<Track> desc = SearchFilters.apply(input, "", 0, 3, s -> s);
        assertEquals(300, desc.get(0).duration);
        assertEquals(Arrays.asList("beta", "Alpha", "gamma"),
                Arrays.asList(input.get(0).title, input.get(1).title, input.get(2).title));
    }

    @Test public void sortsBySourceUsingLabels() {
        List<Track> input = Arrays.asList(track("B", 100, "qq"), track("A", 100, "netease"));
        List<Track> out = SearchFilters.apply(input, "", 0, 4,
                s -> "netease".equals(s) ? "A" : "B");
        assertEquals("netease", out.get(0).source);
    }

    @Test public void handlesNullInputAndNoFilters() {
        assertTrue(SearchFilters.apply(null, "", 0, 0, s -> s).isEmpty());
        List<Track> input = Arrays.asList(track("A", 0, "x"), track("B", 500, "x"));
        assertEquals(2, SearchFilters.apply(input, "", 0, 0, s -> s).size());
    }

    @Test public void skipsNullEntriesAndToleratesNullSourceLabels() {
        List<Track> input = Arrays.asList(track("A", 100, "netease"), null,
                track("B", 200, "qq"));
        List<Track> out = SearchFilters.apply(input, "", 0, 4, null);
        assertEquals(2, out.size());
    }
}
