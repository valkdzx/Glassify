package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.library.LibraryProvider;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.media.MediaState;
import dev.valkdz.glassify.yandex.YandexCdp;
import dev.valkdz.glassify.spotify.SpotifyLibrary;
import dev.valkdz.glassify.spotify.SpotifyMetadata;
import net.minecraft.client.Minecraft;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * The heart that saves the playing track to Spotify's liked songs, shared by the player and the library so both
 * show the same state. Needs the Spotify library login and Spotify as the player source.
 */
public final class LikeController {
    public static final LikeController INSTANCE = new LikeController();

    /**
     * Right after a track change Spotify's "currently playing" can still report the previous track for a moment,
     * so a lookup that doesn't match the playing title is tried again a few times before giving up on this track.
     */
    private static final long LOOKUP_RETRY_MS = 1500;
    private static final int LOOKUP_ATTEMPTS = 4;

    // All fields are only touched on the render thread (async results come back through Minecraft.execute).
    private LibraryProvider.Track track;
    private boolean liked;
    private String key;
    private int attempts;
    private long nextLookupAt;
    private boolean looking;

    private LikeController() {
    }

    public static boolean available() {
        return SpotifyLibrary.get().isLoggedIn() && SpotifyMetadata.spotifySource() || yandex();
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
        if (!button.visible) {
            return;
        }
        String current = state != null ? state.key() : null;
        if (!Objects.equals(current, key)) {
            key = current;
            track = null;
            liked = false;
            attempts = 0;
            nextLookupAt = 0;
        }
        long now = System.currentTimeMillis();
        if (current == null || track != null || looking || attempts >= LOOKUP_ATTEMPTS || now < nextLookupAt) {
            return;
        }
        attempts++;
        looking = true;
        // Windows media gives no Spotify id: ask Spotify what it is playing, then whether that is liked.
        SpotifyLibrary spotify = SpotifyLibrary.get();
        spotify.currentTrack().thenCompose(playing -> !sameTrack(playing, state)
                ? CompletableFuture.completedFuture((Map.Entry<LibraryProvider.Track, Boolean>) null)
                : spotify.isLiked(playing).thenApply(isLiked -> Map.entry(playing, Boolean.TRUE.equals(isLiked))))
                .whenComplete((found, failure) -> Minecraft.getInstance().execute(() -> {
                    looking = false;
                    // The track changed while Spotify answered: that answer is about the previous one.
                    if (!Objects.equals(current, key)) {
                        return;
                    }
                    if (failure == null && found != null) {
                        track = found.getKey();
                        liked = found.getValue();
                    } else {
                        nextLookupAt = System.currentTimeMillis() + LOOKUP_RETRY_MS;
                    }
                }));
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
                    boolean target = !Boolean.TRUE.equals(isLiked);
                    Minecraft.getInstance().execute(() -> {
                        // Only the heart of that same track follows (the player may show another one by now).
                        if (track != null && Objects.equals(track.id(), playing.id())) {
                            liked = target;
                        }
                    });
                    return spotify.setLiked(playing, target);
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
                // Revert only if the heart still shows that track, not the next one.
                Minecraft.getInstance().execute(() -> {
                    if (track == current) {
                        liked = !target;
                    }
                });
            }
        });
    }
}
