package dev.valkdz.glassify.yandex;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.Workers;
import dev.valkdz.glassify.library.Http;
import dev.valkdz.glassify.library.LibraryProvider;
import dev.valkdz.glassify.media.MediaState;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Full control of the Yandex Music desktop app (Electron) through its Chrome DevTools port, when the app runs with
 * {@code --remote-debugging-port}. Its Windows media session has no next, shuffle or repeat; here the player bar's
 * own buttons are clicked and their state is read from the page. Without the port the app can be restarted with it
 * ({@link #restartWithDebugPort()}).
 * <p>
 * The port only listens on 127.0.0.1; no Origin header is sent, so the app needs no {@code --remote-allow-origins}.
 */
public final class YandexCdp {
    public static final int PORT = 9222;
    private static final String CLIENT_EXE = "Яндекс Музыка.exe";
    /** YM Connect's permanent debug launcher renames the real app to this and takes its name. */
    private static final String ORIGINAL_EXE = "YandexMusic.Original.exe";
    private static final long POLL_MS = 500;
    private static final Gson GSON = new Gson();

    /** The player bar: the nearest ancestor of the next button that holds the time slider and the like button. */
    private static final String BAR_JS = """
            (() => {
              for (const n of document.querySelectorAll('[data-test-id=NEXT_TRACK_BUTTON]')) {
                let e = n;
                while (e && !(e.querySelector('[data-test-id$=TIMECODE_SLIDER]') && e.querySelector('[data-test-id=LIKE_BUTTON]'))) e = e.parentElement;
                if (e) return e;
              }
              return null;
            })()""";

    private static final String STATE_JS = """
            ((bar) => {
              const q = s => bar && bar.querySelector(s);
              const md = navigator.mediaSession.metadata;
              const rep = q('[data-test-id^=REPEAT_BUTTON]');
              const sh = q('[data-test-id^=SHUFFLE_BUTTON]');
              const like = q('[data-test-id=LIKE_BUTTON]');
              const next = q('[data-test-id=NEXT_TRACK_BUTTON]');
              const prev = q('[data-test-id=PREVIOUS_TRACK_BUTTON]');
              return JSON.stringify({
                bar: !!bar,
                title: md ? md.title : '',
                shuffle: sh ? sh.dataset.testId === 'SHUFFLE_BUTTON_ON' : null,
                repeat: rep ? ({REPEAT_BUTTON_NO_REPEAT: 'none', REPEAT_BUTTON_REPEAT_CONTEXT: 'context', REPEAT_BUTTON_REPEAT_ONE: 'one'})[rep.dataset.testId] ?? null : null,
                liked: like ? like.getAttribute('aria-pressed') === 'true' : null,
                canNext: !!next && !next.disabled,
                canPrevious: !!prev && !prev.disabled,
              });
            })(%s)""".formatted(BAR_JS);

    private static final String CLICK_JS = """
            ((bar, sel) => {
              const b = bar && bar.querySelector(sel);
              if (!b || b.disabled) return false;
              b.click();
              return true;
            })(%s, %%s)""".formatted(BAR_JS);

    /**
     * The next tracks of the app's queue, in play order (shuffled order when shuffled). The playback controller is
     * found through the React context of the player bar; its queue entries carry the same track JSON as the API.
     */
    private static final String QUEUE_JS = """
            ((count) => {
              const el = document.querySelector('[data-test-id=NEXT_TRACK_BUTTON]');
              if (!el) return '[]';
              const key = Object.keys(el).find(k => k.startsWith('__reactFiber'));
              let f = el[key], pc = null;
              for (let d = 0; f && d < 30 && !pc; d++, f = f.return) {
                for (let c = f.dependencies && f.dependencies.firstContext; c; c = c.next) {
                  if (c.memoizedValue && c.memoizedValue.playbackController) pc = c.memoizedValue.playbackController;
                }
              }
              const playback = pc && pc.activePlayback && pc.activePlayback.value;
              const q = playback && playback.state && playback.state.queueState;
              if (!q) return '[]';
              const unwrap = v => (v && typeof v === 'object' && 'value' in v) ? v.value : v;
              const list = unwrap(q.entityList) || [], order = unwrap(q.order) || [], index = unwrap(q.index);
              const at = order.indexOf(index);
              const out = [];
              for (let i = at + 1; at >= 0 && i < order.length && out.length < count; i++) {
                const entry = list[order[i]];
                const meta = entry && entry.entity && entry.entity.data && entry.entity.data.meta;
                if (meta) out.push({id: meta.id, title: meta.title, durationMs: meta.durationMs, coverUri: meta.coverUri,
                  artists: (meta.artists || []).map(a => ({id: a.id, name: a.name})),
                  albums: (meta.albums || []).slice(0, 1).map(a => ({id: a.id, title: a.title, coverUri: a.coverUri, artists: []}))});
              }
              return JSON.stringify(out);
            })(%d)""";

    /** So a fallback hotkey isn't typed into the search box. */
    private static final String BLUR_JS = "(() => { const a = document.activeElement; if (a && /^(INPUT|TEXTAREA)$/.test(a.tagName)) a.blur(); })()";

    /** What the player bar shows: null fields are unknown or unavailable (My Wave has no shuffle or repeat). */
    public record Bar(String title, Boolean shuffle, MediaState.RepeatMode repeat, Boolean liked, boolean canNext,
                      boolean canPrevious) {
    }

    private static YandexCdp instance;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final AtomicInteger ids = new AtomicInteger();
    private final Map<Integer, CompletableFuture<JsonObject>> calls = new ConcurrentHashMap<>();
    private volatile WebSocket socket;
    private volatile Bar bar;
    private volatile boolean wanted;
    private volatile boolean restarting;
    /** Cached because enumerating OS processes can stall the render thread on some Windows installations. */
    private volatile boolean clientRunning;
    private final AtomicLong lastClientCheckAt = new AtomicLong();
    private final AtomicBoolean clientCheckRunning = new AtomicBoolean();
    private ScheduledFuture<?> poller;
    private long nextConnectAt;

    public static synchronized YandexCdp get() {
        if (instance == null) {
            instance = new YandexCdp();
        }
        return instance;
    }

    /** The desktop app with a debug port only exists on Windows. */
    public static boolean supported() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /** Polls the app while wanted (the game is watching the player); Windows only. */
    public synchronized void setWanted(boolean wanted) {
        wanted = wanted && supported();
        if (this.wanted == wanted) {
            return;
        }
        this.wanted = wanted;
        if (wanted) {
            poller = Workers.SCHEDULER.scheduleWithFixedDelay(this::poll, 0, POLL_MS, TimeUnit.MILLISECONDS);
        } else {
            if (poller != null) {
                poller.cancel(false);
            }
            disconnect();
        }
    }

    /** Connected to the app's page. */
    public boolean connected() {
        return socket != null && bar != null;
    }

    /** Whether the Yandex Music app runs without the debug port, so the mod can offer to restart it with it. */
    public boolean canOfferRestart() {
        refreshClientProcessStatus();
        return !connected() && !restarting && clientRunning;
    }

    /** Refreshes the process cache at most every two seconds, never on the caller (usually render) thread. */
    private void refreshClientProcessStatus() {
        long now = System.nanoTime();
        long last = lastClientCheckAt.get();
        if ((last != 0 && now - last < TimeUnit.SECONDS.toNanos(2))
                || !lastClientCheckAt.compareAndSet(last, now)
                || !clientCheckRunning.compareAndSet(false, true)) {
            return;
        }
        try {
            Workers.IO.execute(() -> {
                try {
                    clientRunning = clientProcess().isPresent();
                } catch (RuntimeException e) {
                    Glassify.LOGGER.debug("Could not check whether Yandex Music is running", e);
                } finally {
                    clientCheckRunning.set(false);
                }
            });
        } catch (RuntimeException e) {
            clientCheckRunning.set(false);
            lastClientCheckAt.set(0);
        }
    }

    public boolean restarting() {
        return restarting;
    }

    /** Whether the player bar shows the track the system media session reports. */
    public boolean controls(MediaState state) {
        Bar current = bar;
        return current != null && state != null && state.title() != null && state.title().equalsIgnoreCase(current.title());
    }

    /** The state with the player bar's shuffle, repeat and next / previous (when they exist for this queue). */
    public MediaState apply(MediaState state) {
        Bar current = bar;
        if (!controls(state)) {
            return state;
        }
        boolean shuffle = current.shuffle() != null;
        boolean repeat = current.repeat() != null;
        return new MediaState(state.key(), state.title(), state.artist(), state.album(), state.playing(),
                shuffle ? current.shuffle() : state.shuffle(), repeat ? current.repeat() : state.repeat(),
                state.durationMs(), state.positionMs(), state.updatedAt(), state.canToggle(),
                state.canNext() || current.canNext(), state.canPrevious() || current.canPrevious(),
                state.canShuffle() || shuffle, state.canRepeat() || repeat, state.canSeek(), state.volume());
    }

    /** The like on the playing track, or null when unknown. */
    public Boolean liked() {
        Bar current = bar;
        return current != null ? current.liked() : null;
    }

    /** The next {@code count} tracks of the app's queue (empty when it can't be read, e.g. before anything plays). */
    public CompletableFuture<List<LibraryProvider.Track>> queue(int count) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                JsonElement value = evaluate(QUEUE_JS.formatted(count));
                if (value == null || !value.isJsonPrimitive()) {
                    return List.<LibraryProvider.Track>of();
                }
                return YandexMusic.parseTracks(JsonParser.parseString(value.getAsString()).getAsJsonArray());
            } catch (Exception e) {
                Glassify.LOGGER.debug("Could not read the Yandex Music queue", e);
                return List.<LibraryProvider.Track>of();
            }
        }, Workers.IO);
    }

    public void next() {
        click("[data-test-id=NEXT_TRACK_BUTTON]", "KeyN");
    }

    public void previous() {
        click("[data-test-id=PREVIOUS_TRACK_BUTTON]", "KeyP");
    }

    public void toggleShuffle() {
        click("[data-test-id^=SHUFFLE_BUTTON]", "KeyS");
    }

    /** Off, whole queue, one track: the app's own repeat button cycles in this order. */
    public void cycleRepeat() {
        click("[data-test-id^=REPEAT_BUTTON]", "KeyR");
    }

    public void toggleLike() {
        click("[data-test-id=LIKE_BUTTON]", "KeyF");
    }

    /**
     * Closes the app and starts it again with the debug port (it keeps one instance, so a second start with the
     * flag would only bring the running one forward). Playback stops; the app restores its last track itself.
     */
    public void restartWithDebugPort() {
        if (restarting) {
            return;
        }
        Optional<ProcessHandle> running = clientProcess();
        String exe = running.flatMap(process -> process.info().command())
                .orElse(System.getenv("LOCALAPPDATA") + "\\Programs\\YandexMusic\\" + CLIENT_EXE);
        // Start through the app's usual name (the debug launcher, when installed), not the renamed original.
        File usual = new File(new File(exe).getParentFile(), CLIENT_EXE);
        if (usual.isFile()) {
            exe = usual.getPath();
        }
        if (!new File(exe).isFile()) {
            Glassify.LOGGER.warn("Yandex Music not found at {}", exe);
            return;
        }
        String launch = exe;
        restarting = true;
        disconnect();
        Workers.IO.execute(() -> {
            try {
                for (ProcessHandle process : clientProcesses()) {
                    process.destroy();
                }
                long deadline = System.currentTimeMillis() + 10_000;
                while (!clientProcesses().isEmpty() && System.currentTimeMillis() < deadline) {
                    Thread.sleep(200);
                }
                for (ProcessHandle process : clientProcesses()) {
                    process.destroyForcibly();
                }
                Thread.sleep(500);
                new ProcessBuilder(launch, "--remote-debugging-port=" + PORT).start();
                Thread.sleep(4000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                Glassify.LOGGER.warn("Could not restart Yandex Music", e);
            } finally {
                restarting = false;
                nextConnectAt = 0;
            }
        });
    }

    // ---------------------------------------------------------------- page

    private void click(String selector, String hotkey) {
        Workers.IO.execute(() -> {
            try {
                JsonElement clicked = evaluate(CLICK_JS.formatted(GSON.toJson(selector)));
                if (clicked == null || !clicked.getAsBoolean()) {
                    // The button isn't in the bar (or disabled): the app's own shortcut still reaches it.
                    evaluate(BLUR_JS);
                    String key = hotkey.substring(3).toLowerCase(Locale.ROOT);
                    for (String type : List.of("keyDown", "keyUp")) {
                        JsonObject params = new JsonObject();
                        params.addProperty("type", type);
                        params.addProperty("code", hotkey);
                        params.addProperty("key", key);
                        params.addProperty("windowsVirtualKeyCode", (int) Character.toUpperCase(key.charAt(0)));
                        call("Input.dispatchKeyEvent", params).get(2, TimeUnit.SECONDS);
                    }
                }
                // Show the new state right away instead of on the next poll.
                Thread.sleep(150);
                readBar();
            } catch (Exception e) {
                Glassify.LOGGER.debug("Yandex Music command failed", e);
            }
        });
    }

    private void poll() {
        try {
            if (restarting) {
                return;
            }
            if (socket == null) {
                long now = System.currentTimeMillis();
                if (now < nextConnectAt) {
                    return;
                }
                // Checking the port is cheap but not free: retry every few seconds while it's closed.
                nextConnectAt = now + 3000;
                if (clientProcess().isEmpty() || !connect()) {
                    return;
                }
            }
            readBar();
        } catch (Exception e) {
            Glassify.LOGGER.debug("Yandex Music CDP poll failed", e);
            disconnect();
        }
    }

    private void readBar() throws Exception {
        JsonElement value = evaluate(STATE_JS);
        if (value == null || !value.isJsonPrimitive()) {
            bar = null;
            return;
        }
        JsonObject json = JsonParser.parseString(value.getAsString()).getAsJsonObject();
        if (!json.get("bar").getAsBoolean()) {
            bar = null;
            return;
        }
        MediaState.RepeatMode repeat = json.get("repeat").isJsonNull() ? null : switch (json.get("repeat").getAsString()) {
            case "one" -> MediaState.RepeatMode.TRACK;
            case "context" -> MediaState.RepeatMode.LIST;
            default -> MediaState.RepeatMode.OFF;
        };
        bar = new Bar(json.get("title").getAsString(),
                json.get("shuffle").isJsonNull() ? null : json.get("shuffle").getAsBoolean(), repeat,
                json.get("liked").isJsonNull() ? null : json.get("liked").getAsBoolean(),
                json.get("canNext").getAsBoolean(), json.get("canPrevious").getAsBoolean());
    }

    private JsonElement evaluate(String expression) throws Exception {
        JsonObject params = new JsonObject();
        params.addProperty("expression", expression);
        params.addProperty("returnByValue", true);
        JsonObject result = call("Runtime.evaluate", params).get(2, TimeUnit.SECONDS);
        if (result.has("exceptionDetails")) {
            throw new IOException("JS error: " + result.get("exceptionDetails"));
        }
        JsonObject value = result.getAsJsonObject("result");
        return value != null ? value.get("value") : null;
    }

    private CompletableFuture<JsonObject> call(String method, JsonObject params) {
        WebSocket open = socket;
        if (open == null) {
            return CompletableFuture.failedFuture(new IOException("Not connected"));
        }
        int id = ids.incrementAndGet();
        CompletableFuture<JsonObject> result = new CompletableFuture<>();
        calls.put(id, result);
        JsonObject message = new JsonObject();
        message.addProperty("id", id);
        message.addProperty("method", method);
        message.add("params", params);
        open.sendText(GSON.toJson(message), true);
        return result.whenComplete((value, error) -> calls.remove(id));
    }

    /** Finds the app's page in the DevTools target list and opens its socket. */
    private boolean connect() throws Exception {
        Http.Response list;
        try {
            list = Http.request("GET", "http://127.0.0.1:" + PORT + "/json/list", Map.of(), null);
        } catch (IOException e) {
            return false;
        }
        if (list.status() != 200 || !(JsonParser.parseString(list.body()) instanceof JsonArray targets)) {
            return false;
        }
        String url = null;
        for (JsonElement element : targets) {
            JsonObject target = element.getAsJsonObject();
            if ("page".equals(string(target, "type")) && String.valueOf(string(target, "url")).startsWith("music-application://")) {
                url = string(target, "webSocketDebuggerUrl");
                break;
            }
        }
        if (url == null) {
            return false;
        }
        socket = http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(2))
                .buildAsync(URI.create(url), new Listener()).get(3, TimeUnit.SECONDS);
        Glassify.LOGGER.info("Connected to Yandex Music over its debug port");
        return true;
    }

    private void disconnect() {
        WebSocket open = socket;
        socket = null;
        bar = null;
        calls.values().forEach(call -> call.completeExceptionally(new IOException("Disconnected")));
        calls.clear();
        if (open != null) {
            open.abort();
        }
    }

    private static List<ProcessHandle> clientProcesses() {
        return ProcessHandle.allProcesses()
                .filter(process -> process.info().command().map(command -> command.endsWith(CLIENT_EXE) || command.endsWith(ORIGINAL_EXE)).orElse(false))
                .toList();
    }

    /** The app's main process (the one without a parent of the same app). */
    private static Optional<ProcessHandle> clientProcess() {
        List<ProcessHandle> processes = clientProcesses();
        return processes.stream()
                .filter(process -> process.parent().map(parent -> !processes.contains(parent)).orElse(true))
                .findFirst();
    }

    private static String string(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    private final class Listener implements WebSocket.Listener {
        private final StringBuilder buffer = new StringBuilder();

        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            buffer.append(data);
            if (last) {
                try {
                    JsonObject message = JsonParser.parseString(buffer.toString()).getAsJsonObject();
                    if (message.has("id")) {
                        CompletableFuture<JsonObject> call = calls.get(message.get("id").getAsInt());
                        if (call != null) {
                            if (message.get("error") instanceof JsonObject error) {
                                call.completeExceptionally(new IOException(String.valueOf(error.get("message"))));
                            } else {
                                call.complete(message.has("result") ? message.getAsJsonObject("result") : new JsonObject());
                            }
                        }
                    }
                } catch (Exception e) {
                    Glassify.LOGGER.debug("Bad DevTools message", e);
                }
                buffer.setLength(0);
            }
            socket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket socket, int statusCode, String reason) {
            if (YandexCdp.this.socket == socket) {
                disconnect();
            }
            return null;
        }

        @Override
        public void onError(WebSocket socket, Throwable error) {
            if (YandexCdp.this.socket == socket) {
                disconnect();
            }
        }
    }
}
