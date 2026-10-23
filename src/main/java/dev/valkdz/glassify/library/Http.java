package dev.valkdz.glassify.library;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Minimal blocking HTTP on top of HttpURLConnection (java.base only). Bodies default to form encoding. */
public final class Http {
    /** @param retryAfter the Retry-After header in seconds, or 0 */
    public record Response(int status, String body, int retryAfter) {
    }

    private Http() {
    }

    public static Response request(String method, String url, Map<String, String> headers, String formBody) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(12000);
        connection.setRequestMethod(method);
        connection.setRequestProperty("User-Agent", "Glassify");
        headers.forEach(connection::setRequestProperty);
        if (formBody != null) {
            byte[] bytes = formBody.getBytes(StandardCharsets.UTF_8);
            if (!headers.containsKey("Content-Type")) {
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            }
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(bytes);
            }
        }
        int status = connection.getResponseCode();
        int retryAfter = 0;
        try {
            String header = connection.getHeaderField("Retry-After");
            retryAfter = header == null ? 0 : Integer.parseInt(header.trim());
        } catch (NumberFormatException ignored) {
        }
        try (InputStream in = status >= 400 ? connection.getErrorStream() : connection.getInputStream()) {
            return new Response(status, in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8), retryAfter);
        }
    }

    public static byte[] download(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(12000);
        connection.setRequestProperty("User-Agent", "Glassify");
        if (connection.getResponseCode() != 200) {
            throw new IOException("HTTP " + connection.getResponseCode() + " for " + url);
        }
        try (InputStream in = connection.getInputStream()) {
            return in.readAllBytes();
        }
    }
}
