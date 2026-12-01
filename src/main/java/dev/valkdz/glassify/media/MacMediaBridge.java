package dev.valkdz.glassify.media;

import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.library.Http;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public final class MacMediaBridge implements MediaBridge {
    private static final long COMMAND_SETTLE_MS = 200;
    private static final long METER_INTERVAL_MS = 33;
    private static final long SCRIPT_TIMEOUT_MS = 4000;

    enum Player {
        SPOTIFY("Spotify", "spotify", """
                    set out to out & linefeed & (name of t) & linefeed & (artist of t) & linefeed & (album of t) \
                & linefeed & ((duration of t) as string) & linefeed & ((player position) as string) \
                & linefeed & (artwork url of t) & linefeed & ((shuffling) as string) & linefeed & ((repeating) as string) \
                & linefeed & ((sound volume) as string) & linefeed & (id of t)"""),
        MUSIC("Music", "music", """
                    set out to out & linefeed & (name of t) & linefeed & (artist of t) & linefeed & (album of t) \
                & linefeed & ((duration of t) as string) & linefeed & ((player position) as string) \
                & linefeed & "" & linefeed & ((shuffle enabled) as string) & linefeed & ((song repeat) as string) \
                & linefeed & ((sound volume) as string) & linefeed & ((persistent ID of t) as string)""");

        final String app;
        final String id;
        private final String fields;

        Player(String app, String id, String fields) {
            this.app = app;
            this.id = id;
            this.fields = fields;
        }

        String pollScript() {
            return "if application \"" + app + "\" is running then\n"
                    + "  tell application \"" + app + "\"\n"
                    + "    set out to (player state as string)\n"
                    + "    try\n"
                    + "      set t to current track\n"
                    + fields + "\n"
                    + "    end try\n"
                    + "    return out\n"
                    + "  end tell\n"
                    + "end if\n"
                    + "return \"none\"";
        }

        String repeatScript(MediaState.RepeatMode mode) {
            if (this == SPOTIFY) {
                return "set repeating to " + (mode != MediaState.RepeatMode.OFF);
            }
            return "set song repeat to " + switch (mode) {
                case TRACK -> "one";
                case LIST -> "all";
                default -> "off";
            };
        }

        String shuffleScript(boolean on) {
            return (this == SPOTIFY ? "set shuffling to " : "set shuffle enabled to ") + on;
        }
    }

    private interface Command {
        String script(Player player);
    }

    private volatile String sourceApp;
    private volatile List<String> apps = List.of();
    private final int intervalMs;
    private final Listener listener;
    private final LinkedBlockingQueue<Command> commands = new LinkedBlockingQueue<>();
    private volatile Thread thread;
    private volatile boolean watching = true;
    private Player player;

    public MacMediaBridge(String sourceApp, int intervalMs, Listener listener) {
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
        Thread started = new Thread(this::run, "Glassify-AppleScript");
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
        commands.add(p -> "playpause");
    }

    @Override
    public void setPlaying(boolean playing) {
        commands.add(p -> playing ? "play" : "pause");
    }

    @Override
    public void next() {
        commands.add(p -> "next track");
    }

    @Override
    public void previous() {
        commands.add(p -> "previous track");
    }

    @Override
    public void setShuffle(boolean shuffle) {
        commands.add(p -> p.shuffleScript(shuffle));
    }

    @Override
    public void setRepeat(MediaState.RepeatMode mode) {
        commands.add(p -> p.repeatScript(mode));
    }

    @Override
    public boolean supportsTrackRepeat() {
        // Spotify's AppleScript dictionary only exposes a boolean "repeating", with no way to tell it to loop just
        // the current track - unlike Music's "song repeat" (off/one/all). Asking for TRACK would round-trip back to
        // LIST on the next poll.
        return player != Player.SPOTIFY;
    }

    @Override
    public void seek(long positionMs) {
        // AppleScript numbers always use a dot, whatever the system locale.
        commands.add(p -> "set player position to " + String.format(Locale.ROOT, "%.3f", positionMs / 1000.0));
    }

    @Override
    public void setVolume(int percent) {
        commands.add(p -> "set sound volume to " + Math.max(0, Math.min(100, percent)));
    }

    private void run() {
        try {
            osascript("return \"ok\"");
        } catch (IOException e) {
            Glassify.LOGGER.error("macOS media (osascript) is unavailable", e);
            listener.onStopped(e.getMessage());
            return;
        }
        listener.onReady();
        MediaState lastState = null;
        String thumbnailKey = null;
        boolean hadSession = true;
        long nextPoll = 0;
        long nextMeter = 0;
        while (thread == Thread.currentThread()) {
            long now = System.currentTimeMillis();
            boolean playing = watching && lastState != null && lastState.playing();
            if (playing && now >= nextMeter) {
                nextMeter = now + METER_INTERVAL_MS;
                listener.onPeak(0.55f + 0.25f * (float) Math.sin(now / 170.0) * (float) Math.sin(now / 410.0));
                listener.onSpectrum(null);
            }
            if (!playing) {
                listener.onPeak(0);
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
                        // "tell application" launches the app if it isn't running, so guard every command the same
                        // way poll() guards its reads - otherwise a command still in flight after the user quits
                        // the player (e.g. the debounced volume write) silently relaunches it.
                        osascript("if application \"" + player.app + "\" is running then\n"
                                + "  tell application \"" + player.app + "\" to " + command.script(player) + "\n"
                                + "end if");
                    } catch (IOException e) {
                        Glassify.LOGGER.debug("AppleScript command failed", e);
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
                MediaState state = poll();
                if (state == null) {
                    if (hadSession) {
                        listener.onNoSession();
                    }
                    hadSession = false;
                    lastState = null;
                    thumbnailKey = null;
                    continue;
                }
                // Keyed by Spotify's artwork URL too, in case it changes a poll after the track itself.
                String artKey = state.key() + "|" + artUrl;
                if (!Objects.equals(artKey, thumbnailKey)) {
                    thumbnailKey = artKey;
                    byte[] image = artwork();
                    if (image != null) {
                        listener.onThumbnail(state.key(), image);
                    }
                }
                if (!state.equals(lastState)) {
                    lastState = state;
                    listener.onState(state);
                }
                hadSession = true;
            } catch (IOException e) {
                Glassify.LOGGER.debug("AppleScript poll failed", e);
                listener.onError(e.getMessage());
            }
        }
    }

    private String artUrl;

    private MediaState poll() throws IOException {
        String source = sourceApp == null ? "" : sourceApp.toLowerCase(Locale.ROOT);
        List<Player> candidates = new ArrayList<>();
        for (Player candidate : Player.values()) {
            if (source.isEmpty() || candidate.id.contains(source) || source.contains(candidate.id)) {
                candidates.add(candidate);
            }
        }
        List<String> running = new ArrayList<>();
        MediaState chosen = null;
        Player chosenPlayer = null;
        String chosenArt = null;
        for (Player candidate : candidates) {
            String output = osascript(candidate.pollScript());
            if (output.equals("none")) {
                continue;
            }
            running.add(candidate.id);
            MediaState state = parse(output, candidate);
            if (state != null && (chosen == null || state.playing() && !chosen.playing())) {
                chosen = state;
                chosenPlayer = candidate;
                chosenArt = field(output, 6);
            }
        }
        apps = List.copyOf(running);
        player = chosenPlayer;
        artUrl = chosenArt;
        return chosen;
    }

    private byte[] artwork() {
        try {
            if (player == Player.SPOTIFY && artUrl != null && artUrl.startsWith("http")) {
                return Http.download(artUrl);
            }
            if (player == Player.MUSIC) {
                String path = osascript("""
                        tell application "Music" to set d to raw data of artwork 1 of current track
                        set p to (POSIX path of (path to temporary items)) & "glassify-cover"
                        set f to open for access (POSIX file p) with write permission
                        set eof f to 0
                        write d to f
                        close access f
                        return p""");
                return Files.readAllBytes(Path.of(path));
            }
        } catch (Exception e) {
            Glassify.LOGGER.debug("Could not load the cover", e);
        }
        return null;
    }

    private static String osascript(String script) throws IOException {
        Process process = new ProcessBuilder("osascript", "-e", script).redirectErrorStream(true).start();
        String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes(), StandardCharsets.UTF_8).trim();
        }
        try {
            if (!process.waitFor(SCRIPT_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new IOException("osascript timed out");
            }
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted");
        }
        if (process.exitValue() != 0) {
            throw new IOException(output);
        }
        return output;
    }

    private static String field(String output, int index) {
        String[] lines = output.split("\n", -1);
        return index < lines.length ? lines[index] : null;
    }

    static MediaState parse(String output, Player player) {
        String[] lines = output.split("\n", -1);
        if (lines.length < 11) {
            return null;
        }
        String status = lines[0].trim().toLowerCase(Locale.ROOT);
        boolean playing = status.equals("playing");
        String title = blankToNull(lines[1]);
        String artist = blankToNull(lines[2]);
        String album = blankToNull(lines[3]);
        double duration = number(lines[4]);
        long durationMs = Math.round(player == Player.MUSIC ? duration * 1000 : duration);
        long positionMs = Math.round(number(lines[5]) * 1000);
        String shuffleText = lines[7].trim();
        Boolean shuffle = shuffleText.equals("true") ? Boolean.TRUE : shuffleText.equals("false") ? Boolean.FALSE : null;
        MediaState.RepeatMode repeat = switch (lines[8].trim()) {
            case "true", "all" -> MediaState.RepeatMode.LIST;
            case "one" -> MediaState.RepeatMode.TRACK;
            case "false", "off" -> MediaState.RepeatMode.OFF;
            default -> MediaState.RepeatMode.UNKNOWN;
        };
        int volume = (int) Math.round(number(lines[9]));
        return new MediaState(title + "|" + artist + "|" + album, title, artist, album, playing, shuffle, repeat,
                Math.max(0, durationMs), Math.max(0, positionMs), System.currentTimeMillis(),
                true, true, true, shuffle != null, repeat != MediaState.RepeatMode.UNKNOWN, durationMs > 0,
                Math.max(-1, Math.min(100, volume)));
    }

    private static double number(String text) {
        try {
            return Double.parseDouble(text.trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() || text.equals("missing value") ? null : text;
    }
}
