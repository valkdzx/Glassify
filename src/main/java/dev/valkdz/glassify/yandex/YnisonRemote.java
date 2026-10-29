package dev.valkdz.glassify.yandex;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.Workers;
import dev.valkdz.glassify.media.MediaState;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * Remote control of the Yandex Music app through Ynison, the protocol its apps use to sync and control each other.
 * The app's Windows media session doesn't offer next, shuffle or repeat, so these go through Ynison: Glassify joins
 * as a passive remote (not a player), reads the queue and changes it like the phone app would.
 * <p>
 * Ynison isn't served everywhere: it may answer "temporarily unavailable" with a time to stay away, which is kept.
 */
public final class YnisonRemote {
    private static final String REDIRECT_URL = "wss://ynison.music.yandex.ru/redirector.YnisonRedirectService/GetRedirectToYnison";
    private static final String STATE_PATH = "/ynison_state.YnisonStateService/PutYnisonState";
    private static final String ORIGIN = "https://music.yandex.ru";
    private static final long[] RETRY_SECONDS = {5, 10, 30, 60, 300};
    private static final Gson GSON = new Gson();
    private static YnisonRemote instance;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private volatile boolean wanted;
    private volatile WebSocket socket;
    private volatile boolean connecting;
    private ScheduledFuture<?> retry;
    /** Ynison drops connections that stay silent (it asks for a keep-alive about every minute). */
    private ScheduledFuture<?> keepAlive;
    private int failures;
    /** Not before this time (Ynison's "go away for N seconds"). */
    private volatile long blockedUntil;

    private volatile JsonObject playerState;
    private volatile String activeDevice;
    private String deviceId;

    public static synchronized YnisonRemote get() {
        if (instance == null) {
            instance = new YnisonRemote();
        }
        return instance;
    }

    /** Connects while wanted (in game and logged in to Yandex), disconnects otherwise. */
    public synchronized void setWanted(boolean wanted) {
        wanted = wanted && YandexMusic.get().isLoggedIn();
        if (this.wanted == wanted) {
            return;
        }
        this.wanted = wanted;
        if (wanted) {
            connect();
        } else {
            if (retry != null) {
                retry.cancel(false);
            }
            WebSocket open = socket;
            socket = null;
            playerState = null;
            if (open != null) {
                open.abort();
            }
        }
    }

    /** Whether Ynison knows a playing device and its current track is the one shown. */
    public boolean controls(MediaState state) {
        JsonObject current = currentPlayable();
        return state != null && socket != null && activeDevice != null && current != null && state.title() != null
                && state.title().equalsIgnoreCase(string(current, "title"));
    }

    /** The state with next / shuffle / repeat enabled (and their current values) when Ynison can control them. */
    public MediaState apply(MediaState state) {
        if (!controls(state)) {
            return state;
        }
        JsonObject queue = queue();
        boolean shuffle = queue.get("shuffle_optional") instanceof JsonObject;
        MediaState.RepeatMode repeat = switch (string(options(queue), "repeat_mode")) {
            case "ONE" -> MediaState.RepeatMode.TRACK;
            case "ALL" -> MediaState.RepeatMode.LIST;
            case null, default -> MediaState.RepeatMode.OFF;
        };
        return new MediaState(state.key(), state.title(), state.artist(), state.album(), state.playing(), shuffle, repeat,
                state.durationMs(), state.positionMs(), state.updatedAt(), state.canToggle(),
                state.canNext() || neighbour(queue, 1) >= 0, state.canPrevious() || neighbour(queue, -1) >= 0,
                true, true, state.canSeek(), state.volume());
    }

    public void next() {
        changeTrack(1);
    }

    public void previous() {
        changeTrack(-1);
    }

    public void setShuffle(boolean on) {
        JsonObject queue = queue().deepCopy();
        if (on) {
            // The current track first, the rest in random order.
            int size = playables(queue).size();
            int current = index(queue);
            List<Integer> rest = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                if (i != current) {
                    rest.add(i);
                }
            }
            Collections.shuffle(rest);
            JsonArray order = new JsonArray();
            if (current >= 0) {
                order.add(current);
            }
            rest.forEach(order::add);
            JsonObject shuffle = new JsonObject();
            shuffle.add("playable_indices", order);
            queue.add("shuffle_optional", shuffle);
        } else {
            queue.remove("shuffle_optional");
        }
        sendQueue(queue, currentStatus(false));
    }

    public void setRepeat(MediaState.RepeatMode mode) {
        JsonObject queue = queue().deepCopy();
        JsonObject options = options(queue).deepCopy();
        options.addProperty("repeat_mode", switch (mode) {
            case TRACK -> "ONE";
            case LIST -> "ALL";
            default -> "NONE";
        });
        queue.add("options", options);
        sendQueue(queue, currentStatus(false));
    }

    // ---------------------------------------------------------------- commands

    private void changeTrack(int delta) {
        JsonObject queue = queue().deepCopy();
        int target = neighbour(queue, delta);
        if (target < 0) {
            return;
        }
        queue.addProperty("current_playable_index", target);
        sendQueue(queue, currentStatus(true));
    }

    /** Sends the edited queue and keeps it locally, so the buttons update before Ynison echoes it. */
    private void sendQueue(JsonObject queue, JsonObject status) {
        queue.add("version", version());
        JsonObject state = new JsonObject();
        state.add("player_queue", queue);
        state.add("status", status);
        JsonObject update = new JsonObject();
        update.add("player_state", state);
        JsonObject message = envelope();
        message.add("update_player_state", update);
        if (send(message)) {
            playerState = state;
        }
    }

    /** The playing status with a new version; a track change starts the new track from the beginning. */
    private JsonObject currentStatus(boolean restart) {
        JsonObject old = playerState != null && playerState.get("status") instanceof JsonObject status ? status : new JsonObject();
        boolean paused = old.has("paused") && old.get("paused").getAsBoolean();
        JsonObject status = new JsonObject();
        status.addProperty("progress_ms", restart ? "0" : String.valueOf(progress(old)));
        status.addProperty("duration_ms", restart ? "0" : String.valueOf(longValue(old, "duration_ms")));
        status.addProperty("paused", paused);
        double speed = old.has("playback_speed") ? old.get("playback_speed").getAsDouble() : 1;
        status.addProperty("playback_speed", speed == 0 ? 1 : speed);
        status.add("version", version());
        return status;
    }

    /** Where playback is now: the reported progress plus the time since it was reported, while playing. */
    private static long progress(JsonObject status) {
        long progress = longValue(status, "progress_ms");
        boolean paused = status.has("paused") && status.get("paused").getAsBoolean();
        long reported = status.get("version") instanceof JsonObject version ? longValue(version, "timestamp_ms") : 0;
        if (!paused && reported > 0) {
            progress += Math.max(0, System.currentTimeMillis() - reported);
        }
        long duration = longValue(status, "duration_ms");
        return duration > 0 ? Math.min(progress, duration) : progress;
    }

    private JsonObject envelope() {
        JsonObject message = new JsonObject();
        message.addProperty("rid", UUID.randomUUID().toString());
        message.addProperty("player_action_timestamp_ms", String.valueOf(System.currentTimeMillis()));
        message.addProperty("activity_interception_type", "DO_NOT_INTERCEPT_BY_DEFAULT");
        return message;
    }

    /** Ynison wants versions and timestamps as strings; numbers make it drop the connection. */
    private JsonObject version() {
        JsonObject version = new JsonObject();
        version.addProperty("device_id", deviceId);
        version.addProperty("version", String.valueOf(ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE)));
        version.addProperty("timestamp_ms", String.valueOf(System.currentTimeMillis()));
        return version;
    }

    private boolean send(JsonObject message) {
        WebSocket open = socket;
        if (open == null) {
            return false;
        }
        open.sendText(GSON.toJson(message), true).exceptionally(error -> {
            Glassify.LOGGER.debug("Ynison send failed", error);
            return null;
        });
        return true;
    }

    // ---------------------------------------------------------------- queue

    private JsonObject queue() {
        JsonObject state = playerState;
        return state != null && state.get("player_queue") instanceof JsonObject queue ? queue : new JsonObject();
    }

    private static JsonObject options(JsonObject queue) {
        return queue.get("options") instanceof JsonObject options ? options : new JsonObject();
    }

    private static List<JsonElement> playables(JsonObject queue) {
        return queue.get("playable_list") instanceof JsonArray list ? list.asList() : List.of();
    }

    private static int index(JsonObject queue) {
        return (int) longValue(queue, "current_playable_index");
    }

    private JsonObject currentPlayable() {
        JsonObject queue = queue();
        List<JsonElement> list = playables(queue);
        int index = index(queue);
        return index >= 0 && index < list.size() && list.get(index) instanceof JsonObject playable ? playable : null;
    }

    /** The queue index {@code delta} steps away in playback order (the shuffled one when shuffled), or -1. */
    static int neighbour(JsonObject queue, int delta) {
        List<Integer> order = new ArrayList<>();
        if (queue.get("shuffle_optional") instanceof JsonObject shuffle && shuffle.get("playable_indices") instanceof JsonArray indices) {
            indices.forEach(i -> order.add(i.getAsInt()));
        } else {
            for (int i = 0; i < playables(queue).size(); i++) {
                order.add(i);
            }
        }
        int position = order.indexOf(index(queue));
        int target = position + delta;
        return position >= 0 && target >= 0 && target < order.size() ? order.get(target) : -1;
    }

    // ---------------------------------------------------------------- connection

    private synchronized void connect() {
        if (!wanted || connecting || socket != null) {
            return;
        }
        long wait = blockedUntil - System.currentTimeMillis();
        if (wait > 0) {
            scheduleRetry(wait);
            return;
        }
        connecting = true;
        String token = YandexMusic.get().auth().token();
        deviceId = deviceId(token);
        redirect(token).thenCompose(redirect -> open(token, redirect)).whenComplete((open, error) -> {
            synchronized (this) {
                connecting = false;
                if (error != null || open == null) {
                    Glassify.LOGGER.debug("Ynison connection failed", error);
                    failed();
                } else if (!wanted) {
                    open.abort();
                } else {
                    socket = open;
                    failures = 0;
                    open.sendText(GSON.toJson(fullState()), true);
                    if (keepAlive != null) {
                        keepAlive.cancel(false);
                    }
                    keepAlive = Workers.SCHEDULER.scheduleAtFixedRate(() -> {
                        WebSocket current = socket;
                        if (current != null) {
                            current.sendPing(java.nio.ByteBuffer.allocate(0));
                        }
                    }, 30, 30, TimeUnit.SECONDS);
                }
            }
        });
    }

    /** Asks the redirector which Ynison host serves this account. */
    private CompletableFuture<JsonObject> redirect(String token) {
        CompletableFuture<JsonObject> result = new CompletableFuture<>();
        builder(token, null).buildAsync(URI.create(REDIRECT_URL), new Collector(text -> {
            JsonObject json = JsonParser.parseString(text).getAsJsonObject();
            if (!handleError(json)) {
                result.complete(json);
            } else {
                result.completeExceptionally(new IllegalStateException("Ynison redirect refused"));
            }
            return false;
        }, () -> result.completeExceptionally(new IllegalStateException("Ynison redirect closed"))))
                .exceptionally(error -> {
                    result.completeExceptionally(error);
                    return null;
                });
        return result;
    }

    private CompletableFuture<WebSocket> open(String token, JsonObject redirect) {
        String host = string(redirect, "host");
        return builder(token, redirect).buildAsync(URI.create("wss://" + host + STATE_PATH), new Collector(text -> {
            onState(JsonParser.parseString(text).getAsJsonObject());
            return true;
        }, this::closed));
    }

    private WebSocket.Builder builder(String token, JsonObject redirect) {
        JsonObject info = new JsonObject();
        info.addProperty("Ynison-Device-Id", deviceId);
        info.addProperty("Ynison-Device-Info", "{\"app_name\":\"Glassify\",\"type\":1}");
        if (redirect != null) {
            info.addProperty("Ynison-Redirect-Ticket", string(redirect, "redirect_ticket"));
            info.addProperty("Ynison-Session-Id", string(redirect, "session_id"));
        }
        // The device info travels URL-encoded as the third subprotocol (raw JSON isn't a valid header token).
        return http.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .header("Authorization", "OAuth " + token)
                .header("Origin", ORIGIN)
                .subprotocols("Bearer", "v2", URLEncoder.encode(GSON.toJson(info), StandardCharsets.UTF_8));
    }

    /** Joins as a remote control: no player, no queue of its own, never takes over playback. */
    private JsonObject fullState() {
        JsonObject queue = new JsonObject();
        queue.addProperty("current_playable_index", -1);
        queue.addProperty("entity_id", "");
        queue.addProperty("entity_type", "VARIOUS");
        queue.add("playable_list", new JsonArray());
        JsonObject options = new JsonObject();
        options.addProperty("repeat_mode", "NONE");
        queue.add("options", options);
        queue.addProperty("entity_context", "BASED_ON_ENTITY_BY_DEFAULT");
        queue.addProperty("from_optional", "");
        JsonObject queueVersion = new JsonObject();
        queueVersion.addProperty("device_id", deviceId);
        queueVersion.addProperty("version", "0");
        queueVersion.addProperty("timestamp_ms", "0");
        queue.add("version", queueVersion);
        JsonObject status = new JsonObject();
        status.addProperty("paused", true);
        status.addProperty("playback_speed", 1);
        status.addProperty("progress_ms", "0");
        status.addProperty("duration_ms", "0");
        status.add("version", queueVersion.deepCopy());
        JsonObject state = new JsonObject();
        state.add("player_queue", queue);
        state.add("status", status);

        JsonObject capabilities = new JsonObject();
        capabilities.addProperty("can_be_player", false);
        capabilities.addProperty("can_be_remote_controller", true);
        capabilities.addProperty("volume_granularity", 0);
        JsonObject info = new JsonObject();
        info.addProperty("device_id", deviceId);
        info.addProperty("type", "WEB");
        info.addProperty("title", "Glassify (Minecraft)");
        info.addProperty("app_name", "Glassify");
        JsonObject volume = new JsonObject();
        volume.addProperty("volume", 0);
        JsonObject device = new JsonObject();
        device.add("capabilities", capabilities);
        device.add("info", info);
        device.add("volume_info", volume);

        JsonObject full = new JsonObject();
        full.add("player_state", state);
        full.add("device", device);
        full.addProperty("is_currently_active", false);
        JsonObject message = envelope();
        message.addProperty("player_action_timestamp_ms", "0");
        message.add("update_full_state", full);
        return message;
    }

    private void onState(JsonObject json) {
        if (handleError(json)) {
            WebSocket open = socket;
            if (open != null) {
                open.abort();
            }
            return;
        }
        if (json.get("player_state") instanceof JsonObject state) {
            playerState = state;
        }
        if (json.has("active_device_id_optional")) {
            JsonElement active = json.get("active_device_id_optional");
            activeDevice = active.isJsonNull() || active.getAsString().isEmpty() ? null : active.getAsString();
        }
    }

    /** An error message from Ynison; true when it was one. Its "go away" time is respected. */
    private boolean handleError(JsonObject json) {
        if (!(json.get("error") instanceof JsonObject error)) {
            return false;
        }
        long goAway = error.get("details") instanceof JsonObject details ? longValue(details, "ynison-go-away-for-seconds") : 0;
        if (goAway > 0) {
            blockedUntil = System.currentTimeMillis() + goAway * 1000;
        }
        Glassify.LOGGER.info("Ynison: {} (retrying in {} s)", string(error, "message"),
                goAway > 0 ? goAway : RETRY_SECONDS[Math.min(failures, RETRY_SECONDS.length - 1)]);
        return true;
    }

    private synchronized void closed() {
        if (keepAlive != null) {
            keepAlive.cancel(false);
        }
        socket = null;
        playerState = null;
        activeDevice = null;
        failed();
    }

    private synchronized void failed() {
        if (!wanted) {
            return;
        }
        long delay = Math.max(RETRY_SECONDS[Math.min(failures, RETRY_SECONDS.length - 1)] * 1000,
                blockedUntil - System.currentTimeMillis());
        failures++;
        scheduleRetry(delay);
    }

    private synchronized void scheduleRetry(long delayMs) {
        if (retry != null && !retry.isDone()) {
            return;
        }
        retry = Workers.SCHEDULER.schedule(this::connect, delayMs, TimeUnit.MILLISECONDS);
    }

    /** Stable per login, so reconnecting replaces this remote instead of adding another device. */
    private static String deviceId(String token) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(("glassify:" + token).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 6);
        } catch (Exception e) {
            return Long.toHexString(ThreadLocalRandom.current().nextLong());
        }
    }

    private static String string(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    private static long longValue(JsonObject json, String key) {
        JsonElement value = json.get(key);
        try {
            return value == null || value.isJsonNull() ? 0 : value.getAsLong();
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Joins text frames into messages and hands each one on; the handler returns whether to keep listening. */
    private static final class Collector implements WebSocket.Listener {
        private final java.util.function.Predicate<String> handler;
        private final Runnable onClose;
        private final StringBuilder buffer = new StringBuilder();
        private boolean closed;

        Collector(java.util.function.Predicate<String> handler, Runnable onClose) {
            this.handler = handler;
            this.onClose = onClose;
        }

        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            buffer.append(data);
            if (last) {
                String text = buffer.toString();
                buffer.setLength(0);
                boolean keep;
                try {
                    keep = handler.test(text);
                } catch (Exception e) {
                    Glassify.LOGGER.debug("Bad Ynison message", e);
                    keep = true;
                }
                if (!keep) {
                    socket.sendClose(WebSocket.NORMAL_CLOSURE, "");
                    return null;
                }
            }
            socket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket socket, int statusCode, String reason) {
            finish();
            return null;
        }

        @Override
        public void onError(WebSocket socket, Throwable error) {
            Glassify.LOGGER.debug("Ynison socket error", error);
            finish();
        }

        private void finish() {
            if (!closed) {
                closed = true;
                onClose.run();
            }
        }
    }
}
