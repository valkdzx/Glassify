package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.library.LibraryProvider;
import dev.valkdz.glassify.media.MediaState;
import dev.valkdz.glassify.spotify.SpotifyLibrary;
import dev.valkdz.glassify.yandex.YandexCdp;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * The next few tracks for the player's "Up next" list: from Spotify's queue, or from the Yandex Music app over its
 * debug port. Fetched when the track changes and every few seconds while the player is open.
 */
public final class UpNext {
    public static final int SHOWN = 3;
    private static final long REFRESH_MS = 10_000;

    private volatile List<LibraryProvider.Track> tracks = List.of();
    private String key;
    private long fetchedAt;
    private boolean loading;

    /** The upcoming tracks (at most {@link #SHOWN}), refreshing them when due. Call every frame. */
    public List<LibraryProvider.Track> tracks(MediaState state) {
        String current = state != null ? state.key() : null;
        long now = System.currentTimeMillis();
        boolean changed = !Objects.equals(current, key);
        if (changed) {
            key = current;
        }
        if (!loading && (changed || now - fetchedAt > REFRESH_MS)) {
            CompletableFuture<List<LibraryProvider.Track>> source = source(state);
            if (source == null) {
                tracks = List.of();
                fetchedAt = now;
            } else {
                loading = true;
                fetchedAt = now;
                source.whenComplete((list, error) -> {
                    if (error == null && list != null) {
                        tracks = list.subList(0, Math.min(SHOWN, list.size()));
                    }
                    loading = false;
                });
            }
        }
        return state == null ? List.of() : tracks;
    }

    private static CompletableFuture<List<LibraryProvider.Track>> source(MediaState state) {
        if (state == null || !GlassifyConfig.get().upNext) {
            return null;
        }
        if (YandexCdp.get().controls(state)) {
            return YandexCdp.get().queue(SHOWN);
        }
        if ("spotify".equals(GlassifyConfig.get().sourceApp) && SpotifyLibrary.get().isLoggedIn()) {
            return SpotifyLibrary.get().queue();
        }
        return null;
    }
}
