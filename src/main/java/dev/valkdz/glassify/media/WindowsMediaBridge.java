package dev.valkdz.glassify.media;

import com.sun.jna.Pointer;
import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.media.windows.SmtcClient;
import dev.valkdz.glassify.media.windows.SpectrumCapture;
import dev.valkdz.glassify.media.windows.WinRt;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Owns the thread that talks to Windows media (SMTC). WinRT objects are only touched on that thread,
 * commands from the GUI are queued onto it.
 */
public final class WindowsMediaBridge implements MediaBridge {
    private static final long COMMAND_SETTLE_MS = 150;
    /**
     * After a track change the thumbnail is read again for this long: players (Spotify) publish the new title
     * before the new cover, so the first read can still return the previous track's image.
     */
    private static final long THUMBNAIL_RETRY_MS = 5000;
    private static final long METER_INTERVAL_MS = 33;
    private static final long SPECTRUM_RETRY_MS = 10_000;

    private interface Command {
        void run(SmtcClient client, Pointer session, String processName);
    }

    private volatile String sourceApp;
    /** Apps with a media session, refreshed with every poll (for picking a source in the settings). */
    private volatile List<String> apps = List.of();
    private final int intervalMs;
    private final Listener listener;
    private final LinkedBlockingQueue<Command> commands = new LinkedBlockingQueue<>();

    private volatile Thread thread;
    private volatile boolean watching = true;
    private SpectrumCapture spectrum;
    private long spectrumRetryAt;

    public WindowsMediaBridge(String sourceApp, int intervalMs, Listener listener) {
        this.sourceApp = sourceApp;
        this.intervalMs = intervalMs;
        this.listener = listener;
    }

    /** Takes effect the next time the bridge starts. */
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
        Thread started = new Thread(this::run, "Glassify-Media");
        started.setDaemon(true);
        thread = started;
        started.start();
    }

    @Override
    public synchronized void stop() {
        Thread current = thread;
        thread = null;
        if (current != null) {
            current.interrupt();
        }
    }

    /** Polling only runs while the GUI is open. */
    @Override
    public void setWatching(boolean watching) {
        this.watching = watching;
        Thread current = thread;
        if (watching && current != null) {
            current.interrupt();
        }
    }

    @Override
    public void togglePlayPause() {
        enqueue("play/pause", (client, session, process) -> client.togglePlayPause(session));
    }

    @Override
    public void setPlaying(boolean playing) {
        enqueue(playing ? "play" : "pause", (client, session, process) -> client.setPlaying(session, playing));
    }

    @Override
    public void next() {
        enqueue("next", (client, session, process) -> client.next(session));
    }

    @Override
    public void previous() {
        enqueue("previous", (client, session, process) -> client.previous(session));
    }

    @Override
    public void setShuffle(boolean shuffle) {
        enqueue("shuffle", (client, session, process) -> client.setShuffle(session, shuffle));
    }

    @Override
    public void setRepeat(MediaState.RepeatMode mode) {
        enqueue("repeat", (client, session, process) -> client.setRepeat(session, mode));
    }

    @Override
    public void seek(long positionMs) {
        enqueue("seek", (client, session, process) -> client.seek(session, positionMs));
    }

    @Override
    public void setVolume(int percent) {
        commands.add((client, session, process) -> {
            if (process != null) {
                client.setVolume(process, percent);
            }
        });
    }

    private void enqueue(String name, CommandResult command) {
        commands.add((client, session, process) -> {
            if (!command.run(client, session, process)) {
                listener.onError(name + " was rejected by the player");
            }
        });
    }

    @FunctionalInterface
    private interface CommandResult {
        boolean run(SmtcClient client, Pointer session, String processName);
    }

    private void run() {
        SmtcClient client;
        try {
            WinRt.initThread();
            client = new SmtcClient(sourceApp);
        } catch (Throwable e) {
            Glassify.LOGGER.error("Windows media is unavailable", e);
            listener.onStopped(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            return;
        }
        listener.onReady();

        MediaState lastState = null;
        String thumbnailKey = null;
        long thumbnailRetryUntil = 0;
        byte[] lastThumbnail = null;
        String meterProcess = null;
        boolean hadSession = true;
        long nextPoll = 0;
        long nextMeter = 0;
        try {
            while (thread == Thread.currentThread()) {
                long now = System.currentTimeMillis();
                // The visualizer samples the app's output level much more often than the full state poll.
                boolean metering = watching && meterProcess != null && lastState != null && lastState.playing();
                if (metering && now >= nextMeter) {
                    nextMeter = now + METER_INTERVAL_MS;
                    try {
                        listener.onPeak(client.peak(meterProcess));
                        updateSpectrum(client, meterProcess, now);
                        listener.onSpectrum(spectrum != null && spectrum.isWorking() ? spectrum.bands() : null);
                    } catch (RuntimeException e) {
                        Glassify.LOGGER.debug("Peak meter failed", e);
                    }
                    continue;
                }
                if (!metering) {
                    listener.onPeak(0);
                    listener.onSpectrum(null);
                    stopSpectrum();
                }
                long until = metering ? Math.min(nextPoll, nextMeter) : nextPoll;
                long wait = watching ? Math.max(0, until - now) : Long.MAX_VALUE;
                Command command;
                try {
                    command = wait == 0 ? commands.poll() : commands.poll(Math.min(wait, 60_000), TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    // stop() or setWatching(true): re-check the loop condition and poll right away.
                    nextPoll = 0;
                    lastState = null;
                    continue;
                }

                if (command != null) {
                    runCommand(client, command);
                    // Give the player a moment to apply it before reading the new state.
                    nextPoll = System.currentTimeMillis() + COMMAND_SETTLE_MS;
                    continue;
                }
                if (!watching || System.currentTimeMillis() < nextPoll) {
                    continue;
                }
                nextPoll = System.currentTimeMillis() + intervalMs;

                Pointer session = null;
                SmtcClient.Snapshot snapshot = null;
                try {
                    apps = List.copyOf(client.appIds());
                    session = client.findSession();
                    if (session == null) {
                        if (hadSession) {
                            listener.onNoSession();
                        }
                        hadSession = false;
                        lastState = null;
                        meterProcess = null;
                        thumbnailKey = null;
                        thumbnailRetryUntil = 0;
                        lastThumbnail = null;
                        continue;
                    }
                    snapshot = client.read(session);
                    meterProcess = snapshot.processName();
                    MediaState state = snapshot.state();
                    boolean newTrack = !Objects.equals(state.key(), thumbnailKey);
                    boolean retrying = !newTrack && System.currentTimeMillis() < thumbnailRetryUntil;
                    if ((newTrack || retrying) && snapshot.thumbnailReference() != null) {
                        if (newTrack) {
                            thumbnailKey = state.key();
                            thumbnailRetryUntil = System.currentTimeMillis() + THUMBNAIL_RETRY_MS;
                        }
                        byte[] image = client.readThumbnail(snapshot.thumbnailReference());
                        // The same bytes as the last cover are either the previous track's image (not updated yet:
                        // read again next poll) or the same album art (already shown): either way nothing to send.
                        if (image != null && !Arrays.equals(image, lastThumbnail)) {
                            lastThumbnail = image;
                            thumbnailRetryUntil = 0;
                            listener.onThumbnail(state.key(), image);
                        }
                    }
                    if (!state.equals(lastState)) {
                        lastState = state;
                        listener.onState(state);
                    }
                    hadSession = true;
                } catch (RuntimeException e) {
                    Glassify.LOGGER.debug("Windows media poll failed", e);
                    listener.onError(e.getMessage());
                } finally {
                    if (snapshot != null) {
                        WinRt.release(snapshot.thumbnailReference());
                    }
                    WinRt.release(session);
                }
            }
        } finally {
            stopSpectrum();
            client.close();
        }
    }

    /** Starts capturing the player's audio for the frequency bars; retries later if Windows refuses. */
    private void updateSpectrum(SmtcClient client, String processName, long now) {
        if (spectrum != null && !spectrum.isWorking()) {
            spectrum = null;
            spectrumRetryAt = now + SPECTRUM_RETRY_MS;
        }
        if (spectrum == null && now >= spectrumRetryAt) {
            int pid = client.audioPid(processName);
            if (pid != 0) {
                spectrum = new SpectrumCapture(pid);
            } else {
                spectrumRetryAt = now + 2000;
            }
        }
    }

    private void stopSpectrum() {
        if (spectrum != null) {
            spectrum.stop();
            spectrum = null;
        }
    }

    private void runCommand(SmtcClient client, Command command) {
        Pointer session = null;
        try {
            session = client.findSession();
            String processName = null;
            if (session != null) {
                processName = SmtcClient.processName(client.appId(session));
                command.run(client, session, processName);
            }
        } catch (RuntimeException e) {
            Glassify.LOGGER.warn("Windows media command failed", e);
            listener.onError(e.getMessage());
        } finally {
            WinRt.release(session);
        }
    }
}
