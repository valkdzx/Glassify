package dev.valkdz.glassify.update;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.Workers;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.library.Http;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.SemanticVersion;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;

import java.util.Map;

public final class UpdateChecker {
    public static final String PROJECT_ID = "zjU97zBj";
    private static final String API = "https://api.modrinth.com/v2/project/" + PROJECT_ID + "/version?loaders=%5B%22fabric%22%5D";

    public record Update(String version, String url) {
    }

    private static volatile Update available;
    private static boolean started;

    private UpdateChecker() {
    }

    public static synchronized void start() {
        if (started || !GlassifyConfig.get().updateChecks) {
            return;
        }
        started = true;
        Workers.IO.execute(UpdateChecker::check);
    }

    public static Update available() {
        return GlassifyConfig.get().updateChecks ? available : null;
    }

    private static void check() {
        try {
            Version current = FabricLoader.getInstance().getModContainer(Glassify.MOD_ID).orElseThrow()
                    .getMetadata().getVersion();
            String minecraft = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow()
                    .getMetadata().getVersion().getFriendlyString();
            Http.Response response = Http.request("GET", API, Map.of("User-Agent",
                    "valkdzx/Glassify/" + current.getFriendlyString() + " (modrinth.com/mod/" + PROJECT_ID + ")"), null);
            if (response.status() != 200) {
                Glassify.LOGGER.debug("Update check: Modrinth answered {}", response.status());
                return;
            }
            available = newest(JsonParser.parseString(response.body()).getAsJsonArray(), current, minecraft);
            if (available != null) {
                Glassify.LOGGER.info("Glassify {} is available: {}", available.version(), available.url());
            }
        } catch (Exception e) {
            Glassify.LOGGER.debug("Update check failed", e);
        }
    }

    // The build tag (+26.4) also matches patch releases such as 26.4.1 that a version uploaded earlier does not list.
    static Update newest(JsonArray versions, Version current, String minecraft) {
        String build = buildTag(current.getFriendlyString());
        Update best = null;
        Version bestVersion = current;
        for (JsonElement element : versions) {
            JsonObject version = element.getAsJsonObject();
            if (!"release".equals(string(version, "version_type"))) {
                continue;
            }
            String number = string(version, "version_number");
            boolean forThisGame = build != null && build.equals(buildTag(number));
            if (!forThisGame && version.has("game_versions")) {
                for (JsonElement game : version.getAsJsonArray("game_versions")) {
                    forThisGame |= minecraft.equals(game.getAsString());
                }
            }
            if (!forThisGame || number == null) {
                continue;
            }
            try {
                Version parsed = SemanticVersion.parse(number);
                if (parsed.compareTo(bestVersion) > 0) {
                    bestVersion = parsed;
                    String id = string(version, "id");
                    best = new Update(number.split("\\+", 2)[0], "https://modrinth.com/mod/" + PROJECT_ID
                            + (id == null ? "" : "/version/" + id));
                }
            } catch (VersionParsingException ignored) {
            }
        }
        return best;
    }

    private static String buildTag(String version) {
        int plus = version == null ? -1 : version.indexOf('+');
        return plus < 0 ? null : version.substring(plus + 1);
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }
}
