package dev.valkdz.glassify.yandex;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.valkdz.glassify.library.Http;
import dev.valkdz.glassify.Glassify;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Yandex OAuth device flow with the Yandex Music app's public client (the same one community clients use,
 * since Yandex Music has no official public API): the mod shows a code, the player confirms it on
 * ya.ru/device, and the token is fetched and stored in config/glassify-yandex.json.
 */
public final class YandexAuth {
    private static final String CLIENT_ID = "23cabbbdc6cd418abb4b39c32c41195d";
    private static final String CLIENT_SECRET = "53bc75238f0c4d08a118e51fe9203300";
    private static final String DEVICE_CODE_URL = "https://oauth.yandex.ru/device/code";
    private static final String TOKEN_URL = "https://oauth.yandex.ru/token";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("glassify-yandex.json");

    /** What the player has to do to log in. */
    public record DeviceLogin(String userCode, String verificationUrl, CompletableFuture<Void> result) {
    }

    private static final class Stored {
        String token;
    }

    private volatile String token;
    private volatile DeviceLogin pending;

    public YandexAuth() {
        try {
            if (Files.exists(FILE)) {
                Stored stored = GSON.fromJson(Files.readString(FILE, StandardCharsets.UTF_8), Stored.class);
                token = stored == null ? null : stored.token;
            }
        } catch (Exception e) {
            Glassify.LOGGER.warn("Failed to read {}", FILE, e);
        }
    }

    public boolean isLoggedIn() {
        return token != null && !token.isBlank();
    }

    public String token() {
        return token;
    }

    public DeviceLogin pending() {
        DeviceLogin login = pending;
        return login != null && !login.result().isDone() ? login : null;
    }

    /** Requests a device code; the returned future completes once the player confirmed it (or failed). */
    public synchronized DeviceLogin startLogin() throws IOException {
        cancelLogin();
        Http.Response response = Http.request("POST", DEVICE_CODE_URL, Map.of(), "client_id=" + CLIENT_ID);
        if (response.status() != 200) {
            throw new IOException("Yandex refused the login request (HTTP " + response.status() + ")");
        }
        JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
        String deviceCode = json.get("device_code").getAsString();
        long intervalMs = Math.max(2, json.has("interval") ? json.get("interval").getAsLong() : 5) * 1000;
        long expiresAt = System.currentTimeMillis() + (json.has("expires_in") ? json.get("expires_in").getAsLong() : 300) * 1000;

        CompletableFuture<Void> result = new CompletableFuture<>();
        DeviceLogin login = new DeviceLogin(json.get("user_code").getAsString(),
                json.has("verification_url") ? json.get("verification_url").getAsString() : "https://ya.ru/device", result);
        pending = login;
        Thread poller = new Thread(() -> poll(deviceCode, intervalMs, expiresAt, result), "Glassify-YandexLogin");
        poller.setDaemon(true);
        poller.start();
        return login;
    }

    public synchronized void cancelLogin() {
        DeviceLogin login = pending;
        if (login != null) {
            login.result().cancel(false);
        }
        pending = null;
    }

    public synchronized void logout() {
        cancelLogin();
        token = null;
        try {
            Files.deleteIfExists(FILE);
        } catch (IOException e) {
            Glassify.LOGGER.warn("Failed to delete {}", FILE, e);
        }
    }

    /** Asks the token endpoint until the code is confirmed, rejected or expired. */
    private void poll(String deviceCode, long intervalMs, long expiresAt, CompletableFuture<Void> result) {
        String form = "grant_type=device_code&code=" + encode(deviceCode) + "&client_id=" + CLIENT_ID
                + "&client_secret=" + CLIENT_SECRET;
        while (!result.isDone()) {
            if (System.currentTimeMillis() > expiresAt) {
                result.completeExceptionally(new IOException("The login code expired"));
                return;
            }
            try {
                Thread.sleep(intervalMs);
                Http.Response response = Http.request("POST", TOKEN_URL, Map.of(), form);
                JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
                if (json.has("access_token")) {
                    save(json.get("access_token").getAsString());
                    result.complete(null);
                    return;
                }
                String error = json.has("error") ? json.get("error").getAsString() : "HTTP " + response.status();
                if (!error.equals("authorization_pending") && !error.equals("slow_down")) {
                    result.completeExceptionally(new IOException(error));
                    return;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                Glassify.LOGGER.debug("Yandex login poll failed", e);
            }
        }
    }

    private void save(String newToken) {
        token = newToken;
        Stored stored = new Stored();
        stored.token = newToken;
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(stored), StandardCharsets.UTF_8);
        } catch (IOException e) {
            Glassify.LOGGER.error("Failed to write {}", FILE, e);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
