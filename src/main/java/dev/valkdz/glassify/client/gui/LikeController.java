package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.library.LibraryProvider;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.media.MediaState;
import dev.valkdz.glassify.yandex.YandexCdp;
import dev.valkdz.glassify.spotify.SpotifyLibrary;

import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * The heart that saves the playing track to Spotify's liked songs, shared by the player and the library so both
 * show the same state. Needs the Spotify library login and Spotify as the player source.
 */
public final class LikeController {
    public static final LikeController INSTANCE = new LikeController();

    private volatile LibraryProvider.Track track;
    private volatile boolean liked;
    private String key;

    private LikeController() {
    }

    public static boolean available() {
        return SpotifyLibrary.get().isLoggedIn() && spotifySource() || yandex();
    }

    /**
     * The source can be "spotify", "any" or an app id like "spotify.exe"; another app (Yandex Music, a browser)
     * never plays a Spotify track, so the heart would like whatever Spotify happens to have loaded.
     */
    private static boolean spotifySource() {
        String source = GlassifyConfig.get().sourceApp;
        return source == null || source.isEmpty() || source.toLowerCase(Locale.ROOT).contains("spotify");
    }

    /** With "any" source the playing session may be another app: only trust Spotify's track when the titles agree. */
    private static boolean sameTrack(LibraryProvider.Track track, MediaState state) {
        return track != null && state != null && track.title() != null && state.title() != null
                && track.title().strip().equalsIgnoreCase(state.title().strip());
    }

    /** The Yandex Music app over its debug port: its own like button is used. */
    private static boolean yandex() {
        return YandexCdp.get().controls(MediaService.get().state()) && YandexCdp.get().liked() != null;
    }

    /** Call every tick: follows track changes and updates the button. */
    public void update(IconButton button, MediaState state) {
        button.visible = available();
        if (yandex()) {
            boolean on = Boolean.TRUE.equals(YandexCdp.get().liked());
            button.active = true;
            button.setIcon(on ? Icon.HEART : Icon.HEART_OUTLINE);
            button.setHighlighted(on);
            return;
        }
        button.active = track != null;
        button.setIcon(liked ? Icon.HEART : Icon.HEART_OUTLINE);
        button.setHighlighted(liked);
        String current = state != null ? state.key() : null;
        if (!button.visible || Objects.equals(current, key)) {
            return;
        }
        key = current;
        track = null;
        liked = false;
        if (current == null) {
            return;
        }
        // Windows media gives no Spotify id: ask Spotify what it is playing, then whether that is liked.
        SpotifyLibrary spotify = SpotifyLibrary.get();
        spotify.currentTrack().thenCompose(playing -> {
            if (!sameTrack(playing, state)) {
                return CompletableFuture.completedFuture(false);
            }
            track = playing;
            return spotify.isLiked(playing);
        }).whenComplete((isLiked, failure) -> {
            if (failure == null && isLiked != null) {
                liked = isLiked;
            }
        });
    }

    /**
     * The like key: works without the player open, so for Spotify the playing track is looked up first.
     * Yandex Music (over its debug port) presses its own like button.
     */
    public void toggleFromKey() {
        if (yandex()) {
            YandexCdp.get().toggleLike();
            return;
        }
        if (!available()) {
            return;
        }
        SpotifyLibrary spotify = SpotifyLibrary.get();
        MediaState state = MediaService.get().state();
        spotify.currentTrack().thenCompose(playing -> !sameTrack(playing, state) ? CompletableFuture.completedFuture(null)
                : spotify.isLiked(playing).thenCompose(isLiked -> {
                    track = playing;
                    liked = !isLiked;
                    return spotify.setLiked(playing, !isLiked);
                })).whenComplete((ignored, failure) -> {
                    if (failure != null) {
                        Glassify.LOGGER.warn("Could not change the like from the key", failure);
                    }
                });
    }

    /** Likes or unlikes right away and reverts if Spotify refuses. */
    public void toggle() {
        if (yandex()) {
            YandexCdp.get().toggleLike();
            return;
        }
        LibraryProvider.Track current = track;
        if (current == null) {
            return;
        }
        boolean target = !liked;
        liked = target;
        SpotifyLibrary.get().setLiked(current, target).whenComplete((ignored, failure) -> {
            if (failure != null) {
                Glassify.LOGGER.warn("Could not change the like on {}", current.uri(), failure);
                liked = !target;
            }
        });
    }
}
