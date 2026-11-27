package dev.valkdz.glassify.media;

import dev.valkdz.glassify.spotify.SpotifyMetadata;
import dev.valkdz.glassify.yandex.YandexMetadata;
import dev.valkdz.glassify.yandex.YandexCdp;
import dev.valkdz.glassify.yandex.YnisonRemote;
import dev.valkdz.glassify.showcase.Showcase;
import java.util.List;
import dev.valkdz.glassify.Workers;
import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.config.GlassifyConfig;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.util.Objects;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Glue between the GUI and the system media bridge (Windows, Linux or macOS). Commands update the shown state right away
 * (optimistically) and the bridge confirms them a moment later.
 */
public final class MediaService {
    private static final long STATUS_DURATION_MS = 6000;
    private static final long OPTIMISTIC_MS = 1500;
    /**
     * How long the last track stays after the media session disappears. Some players (Yandex Music) drop their
     * session for a second or so while switching tracks; without this the player and island would blink out.
     */
    private static final long SESSION_GRACE_MS = 3000;
    private static final int MAX_RESTARTS = 3;

    private static MediaService instance;

    public enum Connection { IDLE, STARTING, READY, FAILED, UNSUPPORTED }

    public record Status(Component text, long createdAt) {
    }

    public record Thumbnail(String key, byte[] data) {
    }

    private final MediaBridge bridge;

    private volatile Connection connection;
    private volatile String failure;
    private volatile MediaState state;
    private volatile MediaState optimistic;
    private volatile long optimisticUntil;
    private record PendingPlayback(String key, boolean playing, long until) { }
    private final AtomicReference<PendingPlayback> optimisticPlayback = new AtomicReference<>();
    private ScheduledFuture<?> playbackTask;
    private volatile Thumbnail thumbnail;
    private volatile Status status;
    private volatile float peak;
    private volatile float[] spectrum;
    private volatile boolean guiOpen;
    private volatile boolean hudActive;
    /** When the session disappeared while a track was shown, or 0. */
    private volatile long sessionLostAt;
    private int restarts;
    private ScheduledFuture<?> volumeTask;

    private MediaService(GlassifyConfig config) {
        int interval = Math.max(100, config.pollIntervalMs);
        // Windows media (SMTC) on Windows, MPRIS over D-Bus on Linux, AppleScript on macOS.
        bridge = switch (Util.getPlatform()) {
            case WINDOWS -> new WindowsMediaBridge(config.sourceApp, interval, new BridgeListener());
            case LINUX -> new LinuxMediaBridge(config.sourceApp, interval, new BridgeListener());
            case OSX -> new MacMediaBridge(config.sourceApp, interval, new BridgeListener());
            default -> new UnsupportedBridge();
        };
        connection = bridge instanceof UnsupportedBridge ? Connection.UNSUPPORTED : Connection.IDLE;
    }

    public static synchronized void init() {
        if (instance == null) {
            instance = new MediaService(GlassifyConfig.get());
        }
    }

    public static MediaService get() {
        init();
        return instance;
    }

    // ---- State for the GUI ----

    public Connection connection() {
        return connection;
    }

    public String failure() {
        return failure;
    }

    /** @return the shown state, or null when the app has no media session (invented names in showcase mode). */
    public MediaState state() {
        return Showcase.state(YandexCdp.get().apply(YnisonRemote.get().apply(SpotifyMetadata.enrich(YandexMetadata.enrich(rawState())))));
    }

    /** The real state, for the commands that build on it. */
    private MediaState rawState() {
        MediaState pending = optimistic;
        long now = System.currentTimeMillis();
        MediaState current = pending != null && now < optimisticUntil ? pending : state;
        PendingPlayback playback = optimisticPlayback.get();
        if (playback != null) {
            if (now >= playback.until()) {
                optimisticPlayback.compareAndSet(playback, null);
            } else if (current != null && Objects.equals(current.key(), playback.key())) {
                current = current.withPlaying(playback.playing());
            }
        }
        return current;
    }

    private Thumbnail showcaseCover;

    public Thumbnail thumbnail() {
        if (state != null && Showcase.enabled()) {
            // One instance: the cover cache compares thumbnails by identity.
            if (showcaseCover == null) {
                showcaseCover = new Thumbnail("showcase", Showcase.whitePng());
            }
            return showcaseCover;
        }
        MediaState current = state;
        if (current == null) {
            return null;
        }
        Thumbnail sharp = YandexMetadata.cover(current);
        return sharp != null ? sharp : thumbnail;
    }

    /** Output level of the player, 0..1, for the visualizer. */
    public float peak() {
        return peak;
    }

    /** Frequency bands of what the player outputs, or null when only {@link #peak()} is available. */
    public float[] spectrum() {
        return spectrum;
    }

    public Status status() {
        Status current = status;
        return current != null && System.currentTimeMillis() - current.createdAt() < STATUS_DURATION_MS ? current : null;
    }

    // ---- Lifecycle ----

    /** Called when the GUI opens. The bridge thread is started once and then kept alive. */
    public void startWatching() {
        guiOpen = true;
        updateWatching();
    }

    /** Stops the Windows media thread (and its spectrum capture) when the game closes. */
    public void shutdown() {
        bridge.stop();
    }

    public void stopWatching() {
        guiOpen = false;
        updateWatching();
    }

    /** The HUD island needs live data while it is enabled and a world is shown. */
    public void setHudActive(boolean active) {
        if (hudActive != active) {
            hudActive = active;
            updateWatching();
        }
    }

    private synchronized void updateWatching() {
        if (connection == Connection.UNSUPPORTED) {
            return;
        }
        boolean watching = guiOpen || hudActive;
        bridge.setWatching(watching);
        // Next, shuffle and repeat of the Yandex Music app only work through Ynison.
        YnisonRemote.get().setWanted(watching);
        // Or through the app's own debug port, when it runs with one.
        YandexCdp.get().setWanted(watching);
        if (watching && !bridge.isRunning() && connection != Connection.FAILED && connection != Connection.STARTING) {
            restarts = 0;
            connection = Connection.STARTING;
            bridge.start();
        }
    }

    /** App ids of the apps that currently have a media session. */
    public List<String> availableApps() {
        return bridge.apps();
    }

    /** Follow another app (Spotify, Yandex Music, any player): restarts the bridge on the new source. */
    public synchronized void changeSource(String sourceApp) {
        if (playbackTask != null) {
            playbackTask.cancel(false);
            playbackTask = null;
        }
        bridge.setSourceApp(sourceApp);
        state = null;
        optimistic = null;
        optimisticPlayback.set(null);
        thumbnail = null;
        if (bridge.isRunning()) {
            bridge.stop();
            restarts = 0;
            connection = Connection.STARTING;
            bridge.start();
        }
    }

    // ---- Commands ----

    public synchronized void togglePlay() {
        MediaState current = rawState();
        if (current == null) {
            bridge.togglePlayPause();
            return;
        }
        boolean target = !current.playing();
        optimisticPlayback.set(new PendingPlayback(current.key(), target,
                System.currentTimeMillis() + OPTIMISTIC_MS));
        if (playbackTask != null) {
            playbackTask.cancel(false);
        }
        // Collapse rapid clicks into the final desired state instead of queueing a long series of commands.
        playbackTask = Workers.SCHEDULER.schedule(() -> bridge.setPlaying(target), 120, TimeUnit.MILLISECONDS);
    }

    public void next() {
        if (YandexCdp.get().controls(rawState())) {
            YandexCdp.get().next();
        } else if (ynison()) {
            YnisonRemote.get().next();
        } else {
            bridge.next();
        }
    }

    public void previous() {
        if (YandexCdp.get().controls(rawState())) {
            YandexCdp.get().previous();
        } else if (ynison()) {
            YnisonRemote.get().previous();
        } else {
            bridge.previous();
        }
    }

    /** Whether the playing track is controlled through Ynison (Yandex Music) instead of the system media session. */
    private boolean ynison() {
        return YnisonRemote.get().controls(rawState());
    }

    public void toggleShuffle() {
        MediaState current = rawState();
        if (current == null) {
            return;
        }
        if (YandexCdp.get().controls(current)) {
            YandexCdp.get().toggleShuffle();
            return;
        }
        if (ynison()) {
            YnisonRemote.get().setShuffle(!Boolean.TRUE.equals(state().shuffle()));
            return;
        }
        boolean shuffle = !Boolean.TRUE.equals(current.shuffle());
        applyOptimistic(current.withShuffle(shuffle));
        bridge.setShuffle(shuffle);
    }

    public void cycleRepeat() {
        MediaState current = rawState();
        if (current == null) {
            return;
        }
        if (YandexCdp.get().controls(current)) {
            YandexCdp.get().cycleRepeat();
            return;
        }
        if (ynison()) {
            YnisonRemote.get().setRepeat(state().repeat().next());
            return;
        }
        MediaState.RepeatMode next = current.repeat().next(bridge.supportsTrackRepeat());
        applyOptimistic(current.withRepeat(next));
        bridge.setRepeat(next);
    }

    public void seek(long positionMs) {
        MediaState current = rawState();
        if (current != null) {
            applyOptimistic(current.withPosition(positionMs));
        }
        bridge.seek(positionMs);
    }

    /** Debounced, so dragging the slider doesn't flood the bridge. */
    public synchronized void setVolume(int percent) {
        int clamped = Math.clamp(percent, 0, 100);
        MediaState current = rawState();
        if (current != null) {
            applyOptimistic(current.withVolume(clamped));
        }
        if (volumeTask != null) {
            volumeTask.cancel(false);
        }
        volumeTask = Workers.SCHEDULER.schedule(() -> bridge.setVolume(clamped), 60, TimeUnit.MILLISECONDS);
    }

    private void applyOptimistic(MediaState predicted) {
        optimistic = predicted;
        optimisticUntil = System.currentTimeMillis() + OPTIMISTIC_MS;
    }

    /** The bridge caught up once it reports what we predicted. */
    private static boolean confirms(MediaState actual, MediaState predicted) {
        return actual.playing() == predicted.playing()
                && Objects.equals(actual.shuffle(), predicted.shuffle())
                && actual.repeat() == predicted.repeat()
                && (!predicted.hasVolume() || Math.abs(actual.volume() - predicted.volume()) <= 1)
                && Math.abs(actual.currentProgress() - predicted.currentProgress()) < 2000;
    }

    private void setStatus(Component text) {
        status = new Status(text, System.currentTimeMillis());
    }

    private final class BridgeListener implements MediaBridge.Listener {
        @Override
        public void onReady() {
            connection = Connection.READY;
            failure = null;
        }

        @Override
        public void onState(MediaState parsed) {
            sessionLostAt = 0;
            PendingPlayback playback = optimisticPlayback.get();
            if (playback != null && (!Objects.equals(playback.key(), parsed.key()) || playback.playing() == parsed.playing())) {
                optimisticPlayback.compareAndSet(playback, null);
            }
            MediaState pending = optimistic;
            if (pending != null && (!Objects.equals(pending.key(), parsed.key()) || confirms(parsed, pending))) {
                optimistic = null;
            }
            state = parsed;
        }

        @Override
        public void onNoSession() {
            MediaState last = state;
            if (last == null || sessionLostAt != 0) {
                return;
            }
            // Keep showing the last track (frozen where it was) in case the player comes straight back.
            long lostAt = System.currentTimeMillis();
            sessionLostAt = lostAt;
            state = last.withPlaying(false);
            optimistic = null;
            optimisticPlayback.set(null);
            Workers.SCHEDULER.schedule(() -> {
                if (sessionLostAt == lostAt) {
                    state = null;
                    sessionLostAt = 0;
                }
            }, SESSION_GRACE_MS, TimeUnit.MILLISECONDS);
        }

        @Override
        public void onThumbnail(String key, byte[] data) {
            thumbnail = new Thumbnail(key, data);
        }

        @Override
        public void onPeak(float value) {
            peak = value;
        }

        @Override
        public void onSpectrum(float[] bands) {
            spectrum = bands;
        }

        @Override
        public void onError(String message) {
            Glassify.LOGGER.debug("Windows media: {}", message);
            setStatus(Component.translatable("glassify.status.error", message));
        }

        @Override
        public void onStopped(String message) {
            state = null;
            if (restarts++ < MAX_RESTARTS) {
                Glassify.LOGGER.warn("Windows media connection failed ({}), retrying", message);
                connection = Connection.STARTING;
                Workers.SCHEDULER.schedule(bridge::start, 2, TimeUnit.SECONDS);
            } else {
                connection = Connection.FAILED;
                failure = message;
            }
        }
    }
}
