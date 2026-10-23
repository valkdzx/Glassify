package dev.valkdz.glassify.lyrics;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LyricsTest {
    private static final String LRC = """
            [00:12.50] First line
            [00:05.00] Intro
            [01:02.25] Chorus
            not a lyric line
            [01:10.00]
            """;

    @Test
    void parsesAndSortsLines() {
        List<Lyrics.Line> lines = Lyrics.parseLrc(LRC);
        assertEquals(4, lines.size());
        assertEquals(new Lyrics.Line(5_000, "Intro"), lines.get(0));
        assertEquals(new Lyrics.Line(12_500, "First line"), lines.get(1));
        assertEquals(new Lyrics.Line(62_250, "Chorus"), lines.get(2));
        assertEquals("", lines.get(3).text(), "empty lines mark instrumental breaks");
    }

    @Test
    void findsTheCurrentLine() {
        List<Lyrics.Line> lines = Lyrics.parseLrc(LRC);
        assertEquals(-1, Lyrics.indexAt(lines, 1_000));
        assertEquals(0, Lyrics.indexAt(lines, 5_000));
        assertEquals(1, Lyrics.indexAt(lines, 30_000));
        assertEquals(3, Lyrics.indexAt(lines, 600_000));
    }
}
