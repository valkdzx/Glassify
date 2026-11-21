package dev.valkdz.glassify.spotify;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.library.Http;
import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Spotify login. With only a Client ID it uses the Authorization Code flow with PKCE (no secret); when the user set
 * their app's Client Secret it uses the classic Authorization Code flow with HTTP Basic client authentication.
 * The browser redirect is caught by a one-shot listener on 127.0.0.1 (port from the config, 8888 by default);
 * tokens live in config/glassify-spotify.json and refresh themselves.
 */
public final class SpotifyAuth {
    private static final String AUTHORIZE_URL = "https://accounts.spotify.com/authorize";
    private static final String TOKEN_URL = "https://accounts.spotify.com/api/token";
    /** Needed to like tracks; logins from before it was requested lack it and have to log in again. */
    private static final String LIBRARY_MODIFY = "user-library-modify";
    private static final String SCOPES = "user-library-read " + LIBRARY_MODIFY + " playlist-read-private playlist-read-collaborative "
            + "user-read-playback-state user-modify-playback-state user-read-private";
    private static final long LOGIN_TIMEOUT_MS = 5 * 60 * 1000;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("glassify-spotify.json");

    /** The URL to open in a browser and the future that completes once the callback arrived. */
    public record Login(String url, CompletableFuture<Void> result) {
    }

    private static final class Tokens {
        String accessToken;
        String refreshToken;
        long expiresAt;
        /** Scopes Spotify granted, space separated. */
        String scope;
        /** The app that issued these tokens; null in files written before custom apps (taken as the current one). */
        String clientId;
    }

    private volatile Tokens tokens;
    private volatile Login pending;
    private volatile ServerSocket server;

    public SpotifyAuth() {
        try {
            if (Files.exists(FILE)) {
                tokens = GSON.fromJson(Files.readString(FILE, StandardCharsets.UTF_8), Tokens.class);
            }
        } catch (Exception e) {
            Glassify.LOGGER.warn("Failed to read {}", FILE, e);
        }
    }

    public boolean isLoggedIn() {
        Tokens current = tokens;
        return current != null && current.refreshToken != null && current.scope != null
                && (current.clientId == null || current.clientId.equals(clientId()))
                && java.util.Arrays.asList(current.scope.split(" ")).contains(LIBRARY_MODIFY);
    }

    public Login pending() {
        Login login = pending;
        return login != null && !login.result().isDone() ? login : null;
    }

    public synchronized String accessToken() throws IOException {
        Tokens current = tokens;
        if (current == null || current.refreshToken == null) {
            throw new IOException("Not logged in to Spotify");
        }
        if (current.accessToken == null || System.currentTimeMillis() >= current.expiresAt) {
            Map<String, String> form = new LinkedHashMap<>();
            form.put("grant_type", "refresh_token");
            form.put("refresh_token", current.refreshToken);
            requestToken(form, current.refreshToken);
        }
        return tokens.accessToken;
    }

    public synchronized void invalidate() {
        if (tokens != null) {
            tokens.expiresAt = 0;
        }
    }

    public synchronized void logout() {
        cancelLogin();
        tokens = null;
        try {
            Files.deleteIfExists(FILE);
        } catch (IOException e) {
            Glassify.LOGGER.warn("Failed to delete {}", FILE, e);
        }
    }

    public synchronized Login startLogin() throws IOException {
        cancelLogin();
        String clientId = clientId();
        if (clientId.isBlank()) {
            throw new IOException("Set the Spotify Client ID in Glassify settings");
        }
        ServerSocket socket = new ServerSocket();
        socket.setReuseAddress(true);
        try {
            socket.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), redirectPort()));
        } catch (IOException e) {
            socket.close();
            throw new IOException("Port " + redirectPort() + " is busy: pick another redirect port in Glassify settings", e);
        }
        socket.setSoTimeout(1000);
        server = socket;

        // With a secret the classic flow is used, so no PKCE verifier is sent.
        String verifier = hasSecret() ? null : randomUrlSafe(48);
        String state = randomUrlSafe(16);
        Map<String, String> query = new LinkedHashMap<>();
        query.put("client_id", clientId);
        query.put("response_type", "code");
        query.put("redirect_uri", redirectUri());
        query.put("scope", SCOPES);
        query.put("state", state);
        if (verifier != null) {
            query.put("code_challenge_method", "S256");
            query.put("code_challenge", challenge(verifier));
        }
        String url = AUTHORIZE_URL + "?" + form(query);

        CompletableFuture<Void> result = new CompletableFuture<>();
        Thread thread = new Thread(() -> listen(socket, state, verifier, result), "Glassify-SpotifyLogin");
        thread.setDaemon(true);
        thread.start();
        Login login = new Login(url, result);
        pending = login;
        return login;
    }

    public synchronized void cancelLogin() {
        Login login = pending;
        if (login != null) {
            login.result().cancel(false);
        }
        pending = null;
        ServerSocket socket = server;
        server = null;
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void listen(ServerSocket socket, String state, String verifier, CompletableFuture<Void> result) {
        long deadline = System.currentTimeMillis() + LOGIN_TIMEOUT_MS;
        try (socket) {
            while (!result.isDone()) {
                if (System.currentTimeMillis() > deadline) {
                    result.completeExceptionally(new IOException("Login timed out"));
                    return;
                }
                Socket client;
                try {
                    client = socket.accept();
                } catch (SocketTimeoutException e) {
                    continue;
                }
                try (client) {
                    handle(client, state, verifier, result);
                } catch (IOException | RuntimeException e) {
                    Glassify.LOGGER.debug("Bad Spotify callback", e);
                }
            }
        } catch (IOException e) {
            result.completeExceptionally(e);
        }
    }

    private void handle(Socket client, String state, String verifier, CompletableFuture<Void> result) throws IOException {
        client.setSoTimeout(5000);
        String line = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII)).readLine();
        if (line == null || line.split(" ").length < 2) {
            return;
        }
        URI target = URI.create(line.split(" ")[1]);
        if (!"/callback".equals(target.getPath())) {
            respond(client, 404, "Not found");
            return;
        }
        Map<String, String> query = parseQuery(target.getRawQuery());
        if (query.containsKey("error") || !state.equals(query.get("state")) || query.get("code") == null) {
            respond(client, 400, page(false));
            result.completeExceptionally(new IOException(query.getOrDefault("error", "Invalid login response")));
            return;
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "authorization_code");
        form.put("code", query.get("code"));
        form.put("redirect_uri", redirectUri());
        if (verifier != null) {
            form.put("code_verifier", verifier);
        }
        try {
            requestToken(form, null);
            respond(client, 200, page(true));
            result.complete(null);
        } catch (IOException e) {
            respond(client, 500, page(false));
            result.completeExceptionally(e);
        }
    }

    private synchronized void requestToken(Map<String, String> form, String previousRefresh) throws IOException {
        Map<String, String> headers;
        if (hasSecret()) {
            // Confidential client: the app authenticates with its id and secret instead of a PKCE verifier.
            String credentials = clientId() + ":" + clientSecret();
            headers = Map.of("Authorization", "Basic "
                    + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8)));
        } else {
            headers = Map.of();
            form.put("client_id", clientId());
        }
        Http.Response response = Http.request("POST", TOKEN_URL, headers, form(form));
        if (response.status() != 200) {
            if (response.status() == 400 && previousRefresh != null) {
                logout();
            }
            throw new IOException("Spotify login failed (HTTP " + response.status() + ")");
        }
        JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
        Tokens updated = new Tokens();
        updated.accessToken = json.get("access_token").getAsString();
        updated.refreshToken = json.has("refresh_token") ? json.get("refresh_token").getAsString() : previousRefresh;
        Tokens previous = tokens;
        updated.scope = json.has("scope") ? json.get("scope").getAsString() : previous != null ? previous.scope : null;
        updated.clientId = clientId();
        long expiresIn = json.has("expires_in") ? json.get("expires_in").getAsLong() : 3600;
        updated.expiresAt = System.currentTimeMillis() + Math.max(60, expiresIn - 60) * 1000;
        tokens = updated;
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(updated), StandardCharsets.UTF_8);
        } catch (IOException e) {
            Glassify.LOGGER.error("Failed to write {}", FILE, e);
        }
    }

    private static String clientId() {
        String id = GlassifyConfig.get().spotifyClientId;
        return id == null || id.isBlank() ? GlassifyConfig.DEFAULT_SPOTIFY_CLIENT_ID : id.trim();
    }

    private static String clientSecret() {
        String secret = GlassifyConfig.get().spotifyClientSecret;
        return secret == null ? "" : secret.trim();
    }

    /** The built-in app has no secret here; a secret only means something with the user's own Client ID. */
    private static boolean hasSecret() {
        return !clientSecret().isEmpty() && !GlassifyConfig.DEFAULT_SPOTIFY_CLIENT_ID.equals(clientId());
    }

    private static int redirectPort() {
        return GlassifyConfig.get().spotifyRedirectPort;
    }

    /** What to add as a Redirect URI in the Spotify app; it must match exactly. */
    public static String redirectUri() {
        return "http://127.0.0.1:" + redirectPort() + "/callback";
    }

    private static String challenge(String verifier) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String randomUrlSafe(int bytes) {
        byte[] random = new byte[bytes];
        new SecureRandom().nextBytes(random);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }

    private static String form(Map<String, String> values) {
        StringBuilder out = new StringBuilder();
        values.forEach((key, value) -> {
            if (!out.isEmpty()) {
                out.append('&');
            }
            out.append(URLEncoder.encode(key, StandardCharsets.UTF_8)).append('=')
                    .append(URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20"));
        });
        return out.toString();
    }

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> result = new HashMap<>();
        if (raw == null) {
            return result;
        }
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            result.put(URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8),
                    eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return result;
    }

    private static void respond(Socket client, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + status + " OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "
                + bytes.length + "\r\nConnection: close\r\n\r\n";
        OutputStream out = client.getOutputStream();
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.flush();
    }

    private static String page(boolean success) {
        String text = success ? "Glassify подключён к Spotify. Можно вернуться в Minecraft."
                : "Не удалось подключить Spotify. Попробуйте ещё раз из игры.";
        return "<!doctype html><html><head><meta charset=\"utf-8\"><title>Glassify</title></head>"
                + "<body style=\"background:#111;color:#fff;font-family:system-ui;display:flex;align-items:center;"
                + "justify-content:center;height:100vh;margin:0\"><h2>" + text + "</h2></body></html>";
    }
}
