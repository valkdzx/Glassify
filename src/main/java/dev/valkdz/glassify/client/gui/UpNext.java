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
    /** Enough for the player card's Up next column; the compact panel shows as many as fit. */
    public static final int SHOWN = 7;
    private static final long REFRESH_MS = 10_000;
    /**
     * Right after a track change the players are briefly out of step (the session reports the new track before the
     * app's page does), so the queue is asked again every second for a few seconds, keeping the old list meanwhile.
     */
    private static final long SETTLE_MS = 4000;
    private static final long SETTLE_REFRESH_MS = 1000;
    private long changedAt;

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
            changedAt = now;
        }
        boolean settling = now - changedAt < SETTLE_MS;
        long interval = settling ? SETTLE_REFRESH_MS : REFRESH_MS;
        if (!loading && (changed || now - fetchedAt > interval)) {
            CompletableFuture<List<LibraryProvider.Track>> source = source(state);
            if (source == null) {
                if (!settling) {
                    tracks = List.of();
                }
                fetchedAt = now;
            } else {
                loading = true;
                fetchedAt = now;
                source.whenComplete((list, error) -> {
                    // An empty answer while settling is most likely the switch itself: keep the old list until it's over.
                    if (error == null && list != null && (!list.isEmpty() || System.currentTimeMillis() - changedAt >= SETTLE_MS)) {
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
