package dev.valkdz.glassify.media;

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

/**
 * Glue between the GUI and the system media bridge (Windows, Linux or macOS). Commands update the shown state right away
 * (optimistically) and the bridge confirms them a moment later.
 */
public final class MediaService {
    private static final long STATUS_DURATION_MS = 6000;
    private static final long OPTIMISTIC_MS = 1500;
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
    private volatile Thumbnail thumbnail;
    private volatile Status status;
    private volatile float peak;
    private volatile float[] spectrum;
    private volatile boolean guiOpen;
    private volatile boolean hudActive;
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
        return Showcase.state(rawState());
    }

    /** The real state, for the commands that build on it. */
    private MediaState rawState() {
        MediaState pending = optimistic;
        if (pending != null && System.currentTimeMillis() < optimisticUntil) {
            return pending;
        }
        return state;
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
        return state != null ? thumbnail : null;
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
        bridge.setSourceApp(sourceApp);
        state = null;
        optimistic = null;
        thumbnail = null;
        if (bridge.isRunning()) {
            bridge.stop();
            restarts = 0;
            connection = Connection.STARTING;
            bridge.start();
        }
    }

    // ---- Commands ----

    public void togglePlay() {
        MediaState current = rawState();
        if (current != null) {
            applyOptimistic(current.withPlaying(!current.playing()));
        }
        bridge.togglePlayPause();
    }

    public void next() {
        bridge.next();
    }

    public void previous() {
        bridge.previous();
    }

    public void toggleShuffle() {
        MediaState current = rawState();
        if (current == null) {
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
            MediaState pending = optimistic;
            if (pending != null && (!Objects.equals(pending.key(), parsed.key()) || confirms(parsed, pending))) {
                optimistic = null;
            }
            state = parsed;
        }

        @Override
        public void onNoSession() {
            state = null;
            optimistic = null;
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
