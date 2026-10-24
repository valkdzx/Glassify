package dev.valkdz.glassify.showcase;

import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.library.LibraryProvider;
import dev.valkdz.glassify.lyrics.Lyrics;
import dev.valkdz.glassify.media.MediaState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Showcase mode (/glassify showcase on) for recording the mod without showing one's own music: every title,
 * artist, album and playlist is replaced by an invented one, covers are plain white and lyrics are made up.
 * Names are derived from the real ones, so the same track always gets the same fake name (matching between
 * screens keeps working) while the real data underneath still plays.
 */
public final class Showcase {
    private static final String[] ADJECTIVES = {
            "Неоновый", "Тихий", "Последний", "Северный", "Хрустальный", "Ночной", "Летний", "Пустой", "Бархатный",
            "Золотой", "Midnight", "Electric", "Silver", "Velvet", "Paper", "Golden", "Hollow", "Crystal", "Lucid", "Faded"};
    private static final String[] NOUNS = {
            "рассвет", "город", "сигнал", "берег", "шторм", "свет", "дым", "экспресс", "сон", "пульс",
            "Drive", "Garden", "Signal", "Horizon", "Echo", "Motel", "Avenue", "Satellite", "Mirage", "Rain"};
    private static final String[] FIRST = {
            "Luna", "Nova", "Mira", "Kai", "Ezra", "Ivy", "Theo", "Aria", "Remy", "Juno", "Lev", "Vera", "Mark", "Nika"};
    private static final String[] LAST = {
            "Vale", "Ross", "Hart", "Bloom", "Stone", "Wren", "Frost", "Lane", "Moreau", "Sky", "North", "Reed"};
    private static final String[] BANDS = {
            "Бумажные Самолёты", "Северный Ветер", "Glass Animals Club", "Neon Coast", "Тёплые Сети", "Ocean Static",
            "Ночной Трамвай", "The Paper Kites Club", "Кислород", "Velvet Rooms"};
    private static final String[] PLAYLISTS = {
            "Для дороги", "Ночной вайб", "Chill mix", "Фокус", "Летнее", "Workout", "Lo-fi вечер", "Старое доброе"};
    private static final String[] LYRICS = {
            "Мы уходим в ночь под неоновым светом", "Город спит, а мы ещё не дома", "Всё, что было, стало тишиной",
            "Я ловлю твой сигнал сквозь шум", "Обещай, что это не конец", "Мы танцуем до самого рассвета",
            "Fading lights on an empty road", "Hold on to the echo of tonight", "Every word is a little brighter",
            "We were young and the sky was gold", "Не отпускай, пока играет музыка", "Сердце бьётся в такт басам"};
    private static final long LYRIC_STEP_MS = 4000;

    private static final Map<String, List<Lyrics.Line>> FAKE_LYRICS = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<Lyrics.Line>> eldest) {
                    return size() > 16;
                }
            });

    private Showcase() {
    }

    public static boolean enabled() {
        return GlassifyConfig.get().showcase;
    }

    private static Random random(String seed, int salt) {
        return new Random(((long) (seed == null ? 0 : seed.hashCode()) << 8) ^ salt * 0x9E3779B97F4A7C15L);
    }

    private static String pick(Random random, String[] words) {
        return words[random.nextInt(words.length)];
    }

    public static String title(String real) {
        if (real == null) {
            return null;
        }
        Random random = random(real, 1);
        return pick(random, ADJECTIVES) + " " + pick(random, NOUNS).toLowerCase();
    }

    public static String album(String real) {
        if (real == null) {
            return null;
        }
        Random random = random(real, 2);
        return random.nextBoolean() ? pick(random, NOUNS) : pick(random, ADJECTIVES) + " " + pick(random, NOUNS);
    }

    public static String artist(String real) {
        if (real == null) {
            return null;
        }
        Random random = random(real.trim(), 3);
        return random.nextInt(3) == 0 ? pick(random, BANDS) : pick(random, FIRST) + " " + pick(random, LAST);
    }

    /** "A, B" -> two fake artists, each stable on its own. */
    public static String artists(String real) {
        if (real == null) {
            return null;
        }
        List<String> names = new ArrayList<>();
        for (String name : real.split(",")) {
            if (!name.isBlank()) {
                names.add(artist(name));
            }
        }
        return String.join(", ", names);
    }

    public static String playlist(String real) {
        return real == null ? null : pick(random(real, 4), PLAYLISTS);
    }

    public static MediaState state(MediaState real) {
        if (real == null || !enabled()) {
            return real;
        }
        return new MediaState(real.key(), title(real.title()), artists(real.artist()), album(real.album()), real.playing(),
                real.shuffle(), real.repeat(), real.durationMs(), real.positionMs(), real.updatedAt(), real.canToggle(),
                real.canNext(), real.canPrevious(), real.canShuffle(), real.canRepeat(), real.canSeek(), real.volume());
    }

    /** Made-up synced lyrics, a line every few seconds over the whole track. */
    public static List<Lyrics.Line> lyrics(String title, long durationMs) {
        String key = title + "|" + durationMs;
        return FAKE_LYRICS.computeIfAbsent(key, k -> {
            Random random = random(k, 5);
            List<Lyrics.Line> lines = new ArrayList<>();
            long length = durationMs > 0 ? durationMs : 180_000;
            for (long time = 6000; time < length - 3000 && lines.size() < 80; time += LYRIC_STEP_MS) {
                lines.add(new Lyrics.Line(time, pick(random, LYRICS)));
            }
            return List.copyOf(lines);
        });
    }

    // ---- library data

    /** Placeholder cover URL: any non-null URL draws as a white cover in showcase mode. */
    public static final String WHITE = "showcase:white";
    private static byte[] whitePng;

    /** A small white PNG: the cover of everything in showcase mode. */
    public static synchronized byte[] whitePng() {
        if (whitePng == null) {
            java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < 8; y++) {
                for (int x = 0; x < 8; x++) {
                    image.setRGB(x, y, 0xFFFFFF);
                }
            }
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            try {
                javax.imageio.ImageIO.write(image, "png", out);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            whitePng = out.toByteArray();
        }
        return whitePng;
    }

    public static LibraryProvider.Track track(LibraryProvider.Track real) {
        List<LibraryProvider.Artist> artists = real.artistList().stream()
                .map(artist -> new LibraryProvider.Artist(artist.ref(), artist(artist.name()))).toList();
        return new LibraryProvider.Track(real.id(), real.uri(), title(real.title()), artists(real.artists()), real.durationMs(),
                WHITE, artists, real.album() == null ? null : album(real.album()));
    }

    public static LibraryProvider.Album album(LibraryProvider.Album real) {
        return new LibraryProvider.Album(real.ref(), real.uri(), album(real.title()), artists(real.artists()), WHITE);
    }

    public static LibraryProvider.Playlist playlist(LibraryProvider.Playlist real) {
        return new LibraryProvider.Playlist(real.ref(), real.uri(), playlist(real.title()), real.trackCount(), WHITE);
    }

    public static LibraryProvider.Artist artist(LibraryProvider.Artist real) {
        return new LibraryProvider.Artist(real.ref(), artist(real.name()));
    }

    public static LibraryProvider.ArtistPage artistPage(LibraryProvider.ArtistPage real) {
        return new LibraryProvider.ArtistPage(artist(real.artist()), WHITE,
                real.topTracks().stream().map(Showcase::track).toList(), real.albums().stream().map(Showcase::album).toList());
    }
}
