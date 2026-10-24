package dev.valkdz.glassify.showcase;

import dev.valkdz.glassify.library.LibraryProvider;
import dev.valkdz.glassify.lyrics.Lyrics;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShowcaseTest {
    @Test
    void namesAreStableAndInvented() {
        assertEquals(Showcase.title("Дом Периньон"), Showcase.title("Дом Периньон"));
        assertNotEquals("Дом Периньон", Showcase.title("Дом Периньон"));
        assertFalse(Showcase.artists("Пошлая Молли").contains("Молли"));
    }

    @Test
    void eachArtistIsReplacedOnItsOwn() {
        String both = Showcase.artists("VILLIAN, madk1d");
        assertEquals(Showcase.artist("VILLIAN") + ", " + Showcase.artist("madk1d"), both);
    }

    @Test
    void tracksKeepTheirIdsAndGetWhiteCovers() {
        LibraryProvider.Track real = new LibraryProvider.Track("id1", "spotify:track:id1", "летник", "тёмный принц, madk1d",
                118_000, "https://i.scdn.co/image/x", List.of(new LibraryProvider.Artist("a1", "madk1d")), null);
        LibraryProvider.Track fake = Showcase.track(real);
        assertEquals("spotify:track:id1", fake.uri());
        assertEquals("a1", fake.artistList().getFirst().ref());
        assertEquals(Showcase.WHITE, fake.coverUrl());
        assertEquals(Showcase.title("летник"), fake.title());
    }

    @Test
    void madeUpLyricsCoverTheTrack() {
        List<Lyrics.Line> lines = Showcase.lyrics("x", 120_000);
        assertTrue(lines.size() > 20);
        assertTrue(lines.getLast().timeMs() < 120_000);
        assertEquals(lines, Showcase.lyrics("x", 120_000));
    }
}
