package dev.valkdz.glassify.lyrics;

import dev.valkdz.glassify.showcase.Showcase;
import dev.valkdz.glassify.Workers;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.library.Http;
import dev.valkdz.glassify.yandex.YandexMusic;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Lyrics {
    private static final String API = "https://lrclib.net/api";
    private static final Pattern LRC_LINE = Pattern.compile("\\[(\\d+):(\\d+(?:\\.\\d+)?)]\\s*(.*)");
    private static final int CACHE_SIZE = 64;
    private static Lyrics instance;

    public record Line(long timeMs, String text) {
    }

    private final Map<String, List<Line>> cache = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<Line>> eldest) {
            return size() > CACHE_SIZE;
        }
    });
    private final Map<String, CompletableFuture<?>> pending = new LinkedHashMap<>();
    private final Map<String, Long> retryAt = new LinkedHashMap<>();
    private static final long RETRY_MS = 30_000;

    public static synchronized Lyrics get() {
        if (instance == null) {
            instance = new Lyrics();
        }
        return instance;
    }

    public synchronized List<Line> lines(String title, String artist, long durationMs) {
        if (title == null) {
            return List.of();
        }
        if (Showcase.enabled()) {
            return Showcase.lyrics(title, durationMs);
        }
        // The length is part of the key: right after a track change the session can report the new title with the
        // previous track's length, and a lookup matched on that length must not stick to the new track.
        String key = title + "|" + artist + "|" + Math.round(durationMs / 1000.0);
        List<Line> cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        Long retry = retryAt.get(key);
        if (retry != null && System.currentTimeMillis() < retry) {
            return List.of();
        }
        if (!pending.containsKey(key)) {
            retryAt.remove(key);
            pending.put(key, CompletableFuture.runAsync(() -> {
                List<Line> lines = null;
                try {
                    lines = fetch(title, artist, durationMs);
                } catch (Exception e) {
                    Glassify.LOGGER.debug("Lyrics lookup failed for {}", key, e);
                }
                synchronized (this) {
                    if (lines != null) {
                        cache.put(key, lines);
                    } else {
                        retryAt.put(key, System.currentTimeMillis() + RETRY_MS);
                        if (retryAt.size() > CACHE_SIZE) {
                            retryAt.remove(retryAt.keySet().iterator().next());
                        }
                    }
                    pending.remove(key);
                }
            }, Workers.IO));
        }
        return null;
    }

    public static int indexAt(List<Line> lines, long positionMs) {
        int found = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).timeMs() <= positionMs) {
                found = i;
            } else {
                break;
            }
        }
        return found;
    }

    private static List<Line> fetch(String title, String artist, long durationMs) throws Exception {
        if (YandexMusic.get().isLoggedIn()) {
            try {
                String lrc = YandexMusic.get().syncedLyrics(title, artist != null ? firstArtist(artist) : null, durationMs);
                if (lrc != null && !parseLrc(lrc).isEmpty()) {
                    return parseLrc(lrc);
                }
            } catch (Exception e) {
                Glassify.LOGGER.debug("Yandex lyrics lookup failed for {}", title, e);
            }
        }
        String query = "track_name=" + encode(title) + (artist != null ? "&artist_name=" + encode(firstArtist(artist)) : "");
        Http.Response exact = Http.request("GET", API + "/get?" + query + "&duration=" + Math.round(durationMs / 1000.0),
                Map.of(), null);
        if (exact.status() == 200) {
            List<Line> lines = parse(JsonParser.parseString(exact.body()).getAsJsonObject());
            if (!lines.isEmpty()) {
                return lines;
            }
        }
        Http.Response search = Http.request("GET", API + "/search?" + query, Map.of(), null);
        if (search.status() != 200 || !(JsonParser.parseString(search.body()) instanceof JsonArray results)) {
            return List.of();
        }
        JsonObject best = null;
        double bestDelta = Double.MAX_VALUE;
        for (JsonElement element : results) {
            JsonObject result = element.getAsJsonObject();
            if (!result.has("syncedLyrics") || result.get("syncedLyrics").isJsonNull()) {
                continue;
            }
            double delta = result.has("duration") ? Math.abs(result.get("duration").getAsDouble() - durationMs / 1000.0) : 999;
            if (delta < bestDelta) {
                bestDelta = delta;
                best = result;
            }
        }
        return best != null && bestDelta < 10 ? parse(best) : List.of();
    }

    static List<Line> parse(JsonObject result) {
        if (!result.has("syncedLyrics") || result.get("syncedLyrics").isJsonNull()) {
            return List.of();
        }
        return parseLrc(result.get("syncedLyrics").getAsString());
    }

    static List<Line> parseLrc(String lrc) {
        List<Line> lines = new ArrayList<>();
        for (String raw : lrc.split("\n")) {
            Matcher matcher = LRC_LINE.matcher(raw.trim());
            if (matcher.matches()) {
                long time = Long.parseLong(matcher.group(1)) * 60_000 + Math.round(Double.parseDouble(matcher.group(2)) * 1000);
                lines.add(new Line(time, matcher.group(3).trim()));
            }
        }
        lines.sort((a, b) -> Long.compare(a.timeMs(), b.timeMs()));
        return lines;
    }

    private static String firstArtist(String artist) {
        int comma = artist.indexOf(',');
        return comma > 0 ? artist.substring(0, comma).trim() : artist;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
