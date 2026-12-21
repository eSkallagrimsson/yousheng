package com.yousheng.app;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;

public class LrcParserTest {
    @Test public void parsesMinuteSecondAndFraction() {
        List<LrcParser.Line> lines = LrcParser.parse("[00:01.23]Hello\n[01:02.5]World\n[00:03.005]End");
        assertEquals(3, lines.size());
        assertEquals(1230, lines.get(0).timeMs);
        assertEquals("Hello", lines.get(0).text);
        assertEquals(3005, lines.get(1).timeMs);
        assertEquals("End", lines.get(1).text);
        assertEquals(62500, lines.get(2).timeMs);
        assertEquals("World", lines.get(2).text);
    }

    @Test public void expandsMultipleTagsAndSorts() {
        List<LrcParser.Line> lines = LrcParser.parse("[00:20]Later\n[00:05][00:10]Repeat");
        assertEquals(3, lines.size());
        assertEquals(5000, lines.get(0).timeMs);
        assertEquals("Repeat", lines.get(0).text);
        assertEquals(10000, lines.get(1).timeMs);
        assertEquals("Repeat", lines.get(1).text);
        assertEquals(20000, lines.get(2).timeMs);
        assertEquals("Later", lines.get(2).text);
    }

    @Test public void ignoresMetadataAndBlankLines() {
        List<LrcParser.Line> lines = LrcParser.parse("[ar:Artist]\n[ti:Title]\n\n");
        assertEquals(0, lines.size());
    }

    @Test public void handlesNullAndEmptyInput() {
        assertEquals(0, LrcParser.parse(null).size());
        assertEquals(0, LrcParser.parse("").size());
    }
}
