package dev.valkdz.glassify.media.windows;

import dev.valkdz.glassify.media.AppNames;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AudioSessionMatchTest {
    private static final String YANDEX = "C:\\Users\\User\\AppData\\Local\\Programs\\YandexMusic\\Яндекс Музыка.exe";

    @Test
    void matchesExeNames() {
        assertTrue(AppVolume.matches("Spotify", "C:\\Users\\User\\AppData\\Roaming\\Spotify\\Spotify.exe"));
        assertFalse(AppVolume.matches("Spotify", YANDEX));
    }

    @Test
    void matchesAppIdsAgainstThePath() {
        assertTrue(AppVolume.matches(SmtcClient.processName("ru.yandex.desktop.music"), YANDEX));
        assertFalse(AppVolume.matches("ru.yandex.desktop.music", "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe"));
        assertFalse(AppVolume.matches("ru.yandex.desktop.music", ""));
    }

    @Test
    void displayNames() {
        assertEquals("Chrome", AppNames.displayName("chrome.exe"));
        assertEquals("ZuneMusic", AppNames.displayName("Microsoft.ZuneMusic_8wekyb3d8bbwe!Microsoft.ZuneMusic"));
        assertEquals("Spotify", AppNames.displayName("Spotify.exe"));
    }
}
