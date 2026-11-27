package dev.valkdz.glassify.spotify;

import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.media.MediaState;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Spotify's Windows media session only has the main artist. When logged in to the Spotify library, the playing track
 * is asked from the API once per track and all its artists are shown.
 */
public final class SpotifyMetadata {
    private static final int CACHE_SIZE = 64;
    /** Right after a track change "currently playing" can still be the previous track: asked again a few times. */
    private static final long RETRY_MS = 1500;
    private static final int ATTEMPTS = 4;
    /** A failed request (network, server) is tried again after this instead of counting as an attempt. */
    private static final long FAILURE_RETRY_MS = 30_000;

    /** All artists per "title|artist|length"; an absent key means not found yet. */
    private static final Map<String, String> FOUND = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > CACHE_SIZE;
        }
    });
    private static final Set<String> PENDING = ConcurrentHashMap.newKeySet();
    private static final Map<String, Integer> TRIED = new ConcurrentHashMap<>();
    private static final Map<String, Long> RETRY_AT = new ConcurrentHashMap<>();

    private SpotifyMetadata() {
    }

    /**
     * The source can be "spotify", "any" or an app id like "spotify.exe"; another app (Yandex Music, a browser)
     * never plays a Spotify track.
     */
    public static boolean spotifySource() {
        String source = GlassifyConfig.get().sourceApp;
        return source == null || source.isEmpty() || source.toLowerCase(Locale.ROOT).contains("spotify");
    }

    private static String key(MediaState state) {
        return state.title() + "|" + state.artist() + "|" + Math.round(state.durationMs() / 1000.0);
    }

    /** The state with all of the track's artists once Spotify told them; until then as it was. */
    public static MediaState enrich(MediaState state) {
        if (state == null || state.title() == null || state.artist() == null || !spotifySource()
                || !SpotifyLibrary.get().isLoggedIn()) {
            return state;
        }
        String key = key(state);
        String artists = FOUND.get(key);
        if (artists != null) {
            return artists.equals(state.artist()) ? state : withArtist(state, artists);
        }
        long now = System.currentTimeMillis();
        Long retry = RETRY_AT.get(key);
        if ((retry != null && now < retry) || TRIED.getOrDefault(key, 0) >= ATTEMPTS || !PENDING.add(key)) {
            return state;
        }
        if (TRIED.size() > CACHE_SIZE) {
            TRIED.clear();
            RETRY_AT.clear();
        }
        TRIED.merge(key, 1, Integer::sum);
        String title = state.title().strip();
        String mainArtist = state.artist().strip().toLowerCase(Locale.ROOT);
        SpotifyLibrary.get().currentTrack().whenComplete((track, failure) -> {
            try {
                if (failure != null) {
                    Glassify.LOGGER.debug("Spotify artists lookup failed for {}", key, failure);
                    TRIED.merge(key, -1, Integer::sum);
                    RETRY_AT.put(key, System.currentTimeMillis() + FAILURE_RETRY_MS);
                } else if (track != null && track.title() != null && track.artists() != null
                        && track.title().strip().equalsIgnoreCase(title)
                        && track.artists().toLowerCase(Locale.ROOT).contains(mainArtist)) {
                    FOUND.put(key, track.artists());
                    TRIED.remove(key);
                    RETRY_AT.remove(key);
                } else {
                    // Still the previous track (or another app's): ask again in a moment.
                    RETRY_AT.put(key, System.currentTimeMillis() + RETRY_MS);
                }
            } finally {
                PENDING.remove(key);
            }
        });
        return state;
    }

    private static MediaState withArtist(MediaState state, String artist) {
        return new MediaState(state.key(), state.title(), artist, state.album(), state.playing(), state.shuffle(),
                state.repeat(), state.durationMs(), state.positionMs(), state.updatedAt(), state.canToggle(),
                state.canNext(), state.canPrevious(), state.canShuffle(), state.canRepeat(), state.canSeek(),
                state.volume());
    }
}
