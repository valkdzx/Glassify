package dev.valkdz.glassify.media.linux;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.media.SpectrumAnalyzer;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Captures what one Linux app plays for the island's equalizer, through PulseAudio's tools (also served by
 * PipeWire): {@code pactl} finds the app's playback stream, {@code parec --monitor-stream} records just that
 * stream as raw float samples. Without a matching stream (or without pulseaudio-utils) {@link #isWorking()} turns
 * false and the island animates without a spectrum; the bridge tries again a little later.
 */
public final class LinuxSpectrumCapture {
    private static final int SAMPLE_RATE = 44100;
    private static final long ANALYZE_INTERVAL_NS = TimeUnit.MILLISECONDS.toNanos(16);

    private static volatile String lastLogged;

    private final String app;
    private final SpectrumAnalyzer analyzer = new SpectrumAnalyzer(SAMPLE_RATE);
    private final Thread thread;
    private volatile Process process;
    private volatile boolean running = true;
    private volatile boolean failed;

    /** @param app the MPRIS name of the player ("spotify", "firefox"), matched against the stream's properties */
    public LinuxSpectrumCapture(String app) {
        this.app = app.toLowerCase(Locale.ROOT);
        thread = new Thread(this::run, "Glassify-Spectrum");
        thread.setDaemon(true);
        thread.start();
    }

    public String app() {
        return app;
    }

    public boolean isWorking() {
        return !failed && thread.isAlive();
    }

    public float[] bands() {
        return analyzer.bands();
    }

    public float level() {
        return analyzer.level();
    }

    public void stop() {
        running = false;
        Process current = process;
        if (current != null) {
            current.destroy();
        }
    }

    private void run() {
        try {
            Integer stream = findStream(app);
            if (stream == null) {
                // Never fall back to the whole output: that would show Minecraft's own sounds.
                return;
            }
            List<String> command = List.of("parec", "--raw", "--format=float32le", "--rate=" + SAMPLE_RATE,
                    "--channels=1", "--latency-msec=30", "--monitor-stream=" + stream);
            process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            Glassify.LOGGER.debug("Capturing {} for the spectrum: {}", app, command);
            read(process.getInputStream());
        } catch (IOException e) {
            if (running) {
                Glassify.LOGGER.info("No audio capture for the equalizer (install pulseaudio-utils for parec / pactl): {}",
                        e.getMessage());
            }
        } finally {
            failed = true;
            Process current = process;
            if (current != null) {
                current.destroy();
            }
        }
    }

    private void read(InputStream input) throws IOException {
        DataInputStream data = new DataInputStream(input);
        byte[] sample = new byte[4];
        long nextAnalyze = 0;
        while (running) {
            data.readFully(sample);
            int bits = (sample[0] & 0xFF) | (sample[1] & 0xFF) << 8 | (sample[2] & 0xFF) << 16 | (sample[3] & 0xFF) << 24;
            analyzer.push(Float.intBitsToFloat(bits));
            long now = System.nanoTime();
            if (now >= nextAnalyze) {
                nextAnalyze = now + ANALYZE_INTERVAL_NS;
                analyzer.analyze();
            }
        }
    }

    /** The index of the app's playback stream ("sink input"), from {@code pactl -f json list sink-inputs}. */
    static Integer findStream(String app) throws IOException {
        Process pactl = new ProcessBuilder("pactl", "-f", "json", "list", "sink-inputs")
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        String json;
        try (InputStream output = pactl.getInputStream()) {
            json = new String(output.readAllBytes(), StandardCharsets.UTF_8);
        }
        Integer stream = matchStream(json, app);
        if (stream == null) {
            // Retried every few seconds: only log when what pactl sees changes.
            String seen = describeStreams(json);
            if (!seen.equals(lastLogged)) {
                lastLogged = seen;
                Glassify.LOGGER.info("No playback stream of '{}' for the equalizer; pactl lists: {}", app, seen);
            }
        }
        return stream;
    }

    /** "index: name (binary)" of every stream, for the log. */
    private static String describeStreams(String json) {
        try {
            List<String> streams = new ArrayList<>();
            for (JsonElement element : JsonParser.parseString(json).getAsJsonArray()) {
                JsonObject input = element.getAsJsonObject();
                JsonObject props = input.has("properties") ? input.getAsJsonObject("properties") : new JsonObject();
                streams.add(input.get("index") + ": " + text(props, "application.name") + " (" + text(props, "application.process.binary") + ")");
            }
            return streams.toString();
        } catch (RuntimeException e) {
            return json.length() > 200 ? json.substring(0, 200) : json;
        }
    }

    private static String text(JsonObject props, String key) {
        return props.has(key) ? props.get(key).getAsString() : "?";
    }

    /** Package-private for tests. */
    static Integer matchStream(String json, String app) {
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(json);
        } catch (RuntimeException e) {
            return null;
        }
        if (!parsed.isJsonArray()) {
            return null;
        }
        String wanted = app.toLowerCase(Locale.ROOT);
        for (JsonElement element : parsed.getAsJsonArray()) {
            JsonObject input = element.getAsJsonObject();
            JsonObject props = input.has("properties") ? input.getAsJsonObject("properties") : new JsonObject();
            for (String key : List.of("application.process.binary", "application.name", "application.id", "node.name")) {
                if (props.has(key) && props.get(key).getAsString().toLowerCase(Locale.ROOT).contains(wanted)) {
                    return input.get("index").getAsInt();
                }
            }
        }
        return null;
    }
}
