package dev.valkdz.glassify.yandex;

import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.Workers;
import dev.valkdz.glassify.library.LibraryProvider;
import dev.valkdz.glassify.library.Http;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.media.MediaState;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Yandex Music's Windows media session only has the title and the main artist. When logged in to Yandex, the track
 * is looked up once and the album and all artists are filled in from the API.
 */
public final class YandexMetadata {
    private static final int CACHE_SIZE = 64;
    /** Found tracks per "title|artist"; an absent key means not looked up yet, a null track that nothing matched. */
    private static final Map<String, LibraryProvider.Track> FOUND = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, LibraryProvider.Track> eldest) {
            return size() > CACHE_SIZE;
        }
    });
    private static final Set<String> PENDING = Collections.synchronizedSet(new HashSet<>());
    /**
     * Sharp covers per "title|artist". Yandex hands Windows a small thumbnail that looks blurry in the player,
     * so the cover is downloaded from Yandex in the size the player needs.
     */
    private static final Map<String, MediaService.Thumbnail> COVERS = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, MediaService.Thumbnail> eldest) {
            return size() > 8;
        }
    });
    private static final String COVER_SIZE = "600x600";
    /** Lookups that failed (network, server): tried again after RETRY_MS instead of remembering "no match". */
    private static final Map<String, Long> RETRY_AT = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long RETRY_MS = 30_000;

    private YandexMetadata() {
    }

    /** The sharp Yandex cover of this track once downloaded, or null (then the system thumbnail is used). */
    public static MediaService.Thumbnail cover(MediaState state) {
        return state == null || state.title() == null ? null : COVERS.get(key(state));
    }

    /**
     * The length is part of the key: right after a track change the session can report the new title with the
     * previous track's length, and the search (which matches on length) would then remember "no match".
     */
    private static String key(MediaState state) {
        return state.title() + "|" + state.artist() + "|" + Math.round(state.durationMs() / 1000.0);
    }

    /** The state with the album and artists from Yandex once known; until then (or without a match) as it was. */
    public static MediaState enrich(MediaState state) {
        if (state == null || state.title() == null || state.album() != null || !YandexMusic.get().isLoggedIn()) {
            return state;
        }
        String key = key(state);
        Long retry = RETRY_AT.get(key);
        if (retry != null && System.currentTimeMillis() < retry) {
            return state;
        }
        if (FOUND.containsKey(key)) {
            LibraryProvider.Track track = FOUND.get(key);
            if (track == null) {
                return state;
            }
            String album = track.album() != null ? track.album().title() : null;
            String artist = track.artists() != null && !track.artists().isBlank() ? track.artists() : state.artist();
            return new MediaState(state.key(), state.title(), artist, album, state.playing(), state.shuffle(), state.repeat(),
                    state.durationMs(), state.positionMs(), state.updatedAt(), state.canToggle(), state.canNext(),
                    state.canPrevious(), state.canShuffle(), state.canRepeat(), state.canSeek(), state.volume());
        }
        if (PENDING.add(key)) {
            String title = state.title();
            String artist = state.artist();
            long duration = state.durationMs();
            Workers.IO.execute(() -> {
                LibraryProvider.Track track;
                try {
                    track = YandexMusic.get().findTrack(title, artist, duration);
                } catch (Exception e) {
                    // A failed request isn't "no match": look again later.
                    Glassify.LOGGER.debug("Yandex lookup failed for {}", key, e);
                    RETRY_AT.put(key, System.currentTimeMillis() + RETRY_MS);
                    PENDING.remove(key);
                    return;
                }
                if (track != null && track.coverUrl() != null) {
                    try {
                        byte[] data = Http.download(track.coverUrl().replace("200x200", COVER_SIZE));
                        COVERS.put(key, new MediaService.Thumbnail("yandex:" + key, data));
                    } catch (Exception e) {
                        Glassify.LOGGER.debug("Yandex cover download failed for {}", key, e);
                    }
                }
                FOUND.put(key, track);
                PENDING.remove(key);
            });
        }
        return state;
    }
}
