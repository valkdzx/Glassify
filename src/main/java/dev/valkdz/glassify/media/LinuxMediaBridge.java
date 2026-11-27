package dev.valkdz.glassify.media;

import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.library.Http;
import dev.valkdz.glassify.media.linux.LinuxSpectrumCapture;
import dev.valkdz.glassify.media.linux.MprisPlayer;
import org.freedesktop.dbus.DBusPath;
import org.freedesktop.dbus.connections.impl.DBusConnection;
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder;
import org.freedesktop.dbus.interfaces.DBus;
import org.freedesktop.dbus.interfaces.Properties;
import org.freedesktop.dbus.types.Variant;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Linux "now playing" through MPRIS over the D-Bus session bus: Spotify, browsers, VLC and most players publish
 * one org.mpris.MediaPlayer2.* service each. Like the Windows bridge it owns one thread that polls the followed
 * player and runs the queued commands. The equalizer's spectrum comes from {@link LinuxSpectrumCapture}.
 */
public final class LinuxMediaBridge implements MediaBridge {
    private static final String PREFIX = "org.mpris.MediaPlayer2.";
    private static final String PATH = "/org/mpris/MediaPlayer2";
    private static final String PLAYER = "org.mpris.MediaPlayer2.Player";
    private static final long COMMAND_SETTLE_MS = 150;
    private static final long METER_INTERVAL_MS = 33;
    private static final long SPECTRUM_RETRY_MS = 10_000;

    private interface Command {
        void run(DBusConnection connection, String player, Map<String, Variant<?>> properties) throws Exception;
    }

    private volatile String sourceApp;
    private volatile List<String> apps = List.of();
    private final int intervalMs;
    private final Listener listener;
    private final LinkedBlockingQueue<Command> commands = new LinkedBlockingQueue<>();
    private volatile Thread thread;
    private volatile boolean watching = true;

    /** The followed player and what it reported last (bridge thread only). */
    private String player;
    private Map<String, Variant<?>> properties = Map.of();
    private LinuxSpectrumCapture spectrum;
    private long spectrumRetryAt;

    public LinuxMediaBridge(String sourceApp, int intervalMs, Listener listener) {
        this.sourceApp = sourceApp;
        this.intervalMs = intervalMs;
        this.listener = listener;
    }

    @Override
    public void setSourceApp(String sourceApp) {
        this.sourceApp = sourceApp;
    }

    @Override
    public List<String> apps() {
        return apps;
    }

    @Override
    public synchronized boolean isRunning() {
        return thread != null && thread.isAlive();
    }

    @Override
    public synchronized void start() {
        if (isRunning()) {
            return;
        }
        commands.clear();
        Thread started = new Thread(this::run, "Glassify-MPRIS");
        started.setDaemon(true);
        thread = started;
        started.start();
    }

    @Override
    public synchronized void stop() {
        Thread running = thread;
        thread = null;
        if (running != null) {
            running.interrupt();
        }
    }

    @Override
    public void setWatching(boolean watching) {
        boolean changed = this.watching != watching;
        this.watching = watching;
        Thread running = thread;
        if (changed && watching && running != null) {
            running.interrupt();
        }
    }

    @Override
    public void togglePlayPause() {
        commands.add((connection, name, props) -> player(connection, name).PlayPause());
    }

    @Override
    public void setPlaying(boolean playing) {
        commands.add((connection, name, props) -> {
            if (playing) {
                player(connection, name).Play();
            } else {
                player(connection, name).Pause();
            }
        });
    }

    @Override
    public void next() {
        commands.add((connection, name, props) -> player(connection, name).Next());
    }

    @Override
    public void previous() {
        commands.add((connection, name, props) -> player(connection, name).Previous());
    }

    @Override
    public void setShuffle(boolean shuffle) {
        commands.add((connection, name, props) -> properties(connection, name).Set(PLAYER, "Shuffle", shuffle));
    }

    @Override
    public void setRepeat(MediaState.RepeatMode mode) {
        String loop = switch (mode) {
            case TRACK -> "Track";
            case LIST -> "Playlist";
            default -> "None";
        };
        commands.add((connection, name, props) -> properties(connection, name).Set(PLAYER, "LoopStatus", loop));
    }

    @Override
    public void seek(long positionMs) {
        commands.add((connection, name, props) -> {
            Map<String, Variant<?>> metadata = metadata(props);
            Object trackId = metadata.containsKey("mpris:trackid") ? metadata.get("mpris:trackid").getValue() : null;
            if (trackId instanceof DBusPath path) {
                player(connection, name).SetPosition(path, positionMs * 1000);
            } else {
                // No track id: a relative seek from the last known position.
                player(connection, name).Seek((positionMs - number(props, "Position") / 1000) * 1000);
            }
        });
    }

    @Override
    public void setVolume(int percent) {
        commands.add((connection, name, props) -> properties(connection, name).Set(PLAYER, "Volume", percent / 100.0));
    }

    private void run() {
        DBusConnection connection;
        try {
            connection = DBusConnectionBuilder.forSessionBus().build();
        } catch (Throwable e) {
            Glassify.LOGGER.error("Linux media (MPRIS / D-Bus) is unavailable", e);
            listener.onStopped(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            return;
        }
        listener.onReady();
        MediaState lastState = null;
        String thumbnailKey = null;
        boolean hadSession = true;
        long nextPoll = 0;
        long nextMeter = 0;
        try {
            while (thread == Thread.currentThread()) {
                long now = System.currentTimeMillis();
                boolean playing = watching && lastState != null && lastState.playing();
                if (playing && now >= nextMeter) {
                    nextMeter = now + METER_INTERVAL_MS;
                    updateSpectrum(now);
                    if (spectrum != null && spectrum.isWorking()) {
                        listener.onPeak(spectrum.level());
                        listener.onSpectrum(spectrum.bands());
                    } else {
                        // No capture (parec missing): a lively level so the equalizer still moves with playback.
                        listener.onPeak(0.55f + 0.25f * (float) Math.sin(now / 170.0) * (float) Math.sin(now / 410.0));
                        listener.onSpectrum(null);
                    }
                }
                if (!playing) {
                    listener.onPeak(0);
                    listener.onSpectrum(null);
                    stopSpectrum();
                }
                long until = playing ? Math.min(nextPoll, nextMeter) : nextPoll;
                long wait = watching ? Math.max(0, until - now) : Long.MAX_VALUE;
                Command command;
                try {
                    command = wait == 0 ? commands.poll() : commands.poll(Math.min(wait, 60_000), TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    nextPoll = 0;
                    lastState = null;
                    continue;
                }
                if (command != null) {
                    if (player != null) {
                        try {
                            command.run(connection, player, properties);
                        } catch (Exception e) {
                            Glassify.LOGGER.debug("MPRIS command failed", e);
                            listener.onError(e.getMessage());
                        }
                    }
                    nextPoll = System.currentTimeMillis() + COMMAND_SETTLE_MS;
                    continue;
                }
                if (!watching || System.currentTimeMillis() < nextPoll) {
                    continue;
                }
                nextPoll = System.currentTimeMillis() + intervalMs;
                try {
                    player = findPlayer(connection);
                    if (player == null) {
                        properties = Map.of();
                        if (hadSession) {
                            listener.onNoSession();
                        }
                        hadSession = false;
                        lastState = null;
                        thumbnailKey = null;
                        continue;
                    }
                    properties = properties(connection, player).GetAll(PLAYER);
                    MediaState state = state(properties);
                    String art = string(metadata(properties), "mpris:artUrl");
                    // Keyed by the art URL too: players (Spotify) can publish the new track before its artUrl,
                    // so the first poll of a track may still carry the previous cover.
                    String artKey = state.key() + "|" + art;
                    if (!Objects.equals(artKey, thumbnailKey) && art != null) {
                        thumbnailKey = artKey;
                        byte[] image = artwork(art);
                        if (image != null) {
                            listener.onThumbnail(state.key(), image);
                        }
                    }
                    if (!state.equals(lastState)) {
                        lastState = state;
                        listener.onState(state);
                    }
                    hadSession = true;
                } catch (Exception e) {
                    Glassify.LOGGER.debug("MPRIS poll failed", e);
                    listener.onError(e.getMessage());
                }
            }
        } finally {
            stopSpectrum();
            try {
                connection.close();
            } catch (Exception e) {
                Glassify.LOGGER.debug("Closing D-Bus failed", e);
            }
        }
    }

    /** Captures the followed player's audio for the equalizer; retries later when that isn't possible. */
    private void updateSpectrum(long now) {
        String app = player != null ? appName(player) : null;
        if (spectrum != null && (!spectrum.isWorking() || !spectrum.app().equals(app))) {
            boolean failed = !spectrum.isWorking();
            stopSpectrum();
            spectrumRetryAt = failed ? now + SPECTRUM_RETRY_MS : now;
        }
        if (spectrum == null && app != null && now >= spectrumRetryAt) {
            spectrum = new LinuxSpectrumCapture(app);
        }
    }

    private void stopSpectrum() {
        if (spectrum != null) {
            spectrum.stop();
            spectrum = null;
        }
    }

    /** The player to follow: the configured one, or else the one playing (or any) when following "any app". */
    private String findPlayer(DBusConnection connection) throws Exception {
        DBus bus = connection.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus.class, false);
        List<String> players = new ArrayList<>();
        for (String name : bus.ListNames()) {
            if (name.startsWith(PREFIX)) {
                players.add(name);
            }
        }
        List<String> names = new ArrayList<>();
        for (String name : players) {
            String app = appName(name);
            if (!names.contains(app)) {
                names.add(app);
            }
        }
        apps = List.copyOf(names);
        String source = sourceApp == null ? "" : sourceApp.toLowerCase(Locale.ROOT);
        if (!source.isEmpty()) {
            return players.stream().filter(name -> name.toLowerCase(Locale.ROOT).contains(source)).findFirst().orElse(null);
        }
        for (String name : players) {
            try {
                if ("Playing".equals(properties(connection, name).Get(PLAYER, "PlaybackStatus"))) {
                    return name;
                }
            } catch (Exception e) {
                Glassify.LOGGER.debug("Could not read {}", name, e);
            }
        }
        return players.isEmpty() ? null : players.getFirst();
    }

    /** "org.mpris.MediaPlayer2.firefox.instance_1_23" -> "firefox". */
    static String appName(String busName) {
        String app = busName.substring(PREFIX.length());
        int instance = app.indexOf(".instance");
        return instance > 0 ? app.substring(0, instance) : app;
    }

    static MediaState state(Map<String, Variant<?>> props) {
        Map<String, Variant<?>> metadata = metadata(props);
        String title = string(metadata, "xesam:title");
        String artist = metadata.containsKey("xesam:artist") && metadata.get("xesam:artist").getValue() instanceof List<?> list
                ? String.join(", ", list.stream().map(String::valueOf).toList()) : null;
        if (artist != null && artist.isEmpty()) {
            artist = null;
        }
        String album = string(metadata, "xesam:album");
        if (album != null && album.isEmpty()) {
            album = null;
        }
        boolean playing = "Playing".equals(string(props, "PlaybackStatus"));
        Boolean shuffle = props.containsKey("Shuffle") && props.get("Shuffle").getValue() instanceof Boolean value ? value : null;
        MediaState.RepeatMode repeat = switch (Objects.requireNonNullElse(string(props, "LoopStatus"), "")) {
            case "None" -> MediaState.RepeatMode.OFF;
            case "Track" -> MediaState.RepeatMode.TRACK;
            case "Playlist" -> MediaState.RepeatMode.LIST;
            default -> MediaState.RepeatMode.UNKNOWN;
        };
        long durationMs = number(metadata, "mpris:length") / 1000;
        long positionMs = number(props, "Position") / 1000;
        int volume = props.containsKey("Volume") && props.get("Volume").getValue() instanceof Number level
                ? (int) Math.round(Math.max(0, Math.min(1, level.doubleValue())) * 100) : -1;
        boolean control = !Boolean.FALSE.equals(bool(props, "CanControl"));
        return new MediaState(title + "|" + artist + "|" + album, title, artist, album, playing, shuffle, repeat,
                Math.max(0, durationMs), Math.max(0, positionMs), System.currentTimeMillis(),
                control && (Boolean.TRUE.equals(bool(props, "CanPause")) || Boolean.TRUE.equals(bool(props, "CanPlay"))),
                control && Boolean.TRUE.equals(bool(props, "CanGoNext")),
                control && Boolean.TRUE.equals(bool(props, "CanGoPrevious")),
                control && shuffle != null, control && repeat != MediaState.RepeatMode.UNKNOWN,
                control && Boolean.TRUE.equals(bool(props, "CanSeek")) && durationMs > 0, volume);
    }

    /** Cover bytes from the art URL: https (Spotify) or a file the player wrote (browsers, VLC). */
    private static byte[] artwork(String url) {
        try {
            if (url.startsWith("file://")) {
                return Files.readAllBytes(Path.of(URI.create(url)));
            }
            if (url.startsWith("http://") || url.startsWith("https://")) {
                return Http.download(url);
            }
        } catch (Exception e) {
            Glassify.LOGGER.debug("Could not load cover {}", url, e);
        }
        return null;
    }

    private static MprisPlayer player(DBusConnection connection, String name) throws Exception {
        return connection.getRemoteObject(name, PATH, MprisPlayer.class, false);
    }

    private static Properties properties(DBusConnection connection, String name) throws Exception {
        return connection.getRemoteObject(name, PATH, Properties.class, false);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Variant<?>> metadata(Map<String, Variant<?>> props) {
        Variant<?> metadata = props.get("Metadata");
        return metadata != null && metadata.getValue() instanceof Map<?, ?> map ? (Map<String, Variant<?>>) map : Map.of();
    }

    private static String string(Map<String, Variant<?>> map, String key) {
        Variant<?> value = map.get(key);
        return value == null || value.getValue() == null ? null : value.getValue().toString();
    }

    private static Boolean bool(Map<String, Variant<?>> map, String key) {
        Variant<?> value = map.get(key);
        return value != null && value.getValue() instanceof Boolean flag ? flag : null;
    }

    private static long number(Map<String, Variant<?>> map, String key) {
        Variant<?> value = map.get(key);
        return value != null && value.getValue() instanceof Number n ? n.longValue() : 0;
    }
}
