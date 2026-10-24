package dev.valkdz.glassify.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.valkdz.glassify.Glassify;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * User-editable settings, stored in config/glassify.json.
 */
public final class GlassifyConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("glassify.json");

    /** Part of the Windows media app id to follow ("Spotify.exe"); empty follows whatever Windows considers current. */
    public String sourceApp = "spotify";
    public int pollIntervalMs = 500;
    /** Dynamic Island style now-playing pill at the top of the screen. */
    public boolean hudEnabled = true;
    /** Liquid glass refraction strength, 0..1 (1 = 28 px bend at the rim). */
    public float glassRefraction = 0.5f;
    /** Liquid glass blur, 0..1 (1 = 16 px); panels use twice this. */
    public float glassBlur = 0.32f;
    /** Glass tint, 0..1: 0 is clear glass, 1 strongly tinted (like the iOS clear / tinted setting). */
    public float glassTint = 0.5f;
    /** Colour fringing at the glass rim, 0..1 (1 = strong prism effect). */
    public float glassDispersion = 0.36f;
    /** Colour saturation of what is seen through the glass, 0..1 (0.5 = slightly boosted). */
    public float glassSaturation = 0.5f;
    /** Brightness of the rim light and sheen, 0..1 (0.5 = default, 0 = none). */
    public float glassRim = 0.5f;
    /** Shadow under the island and panels, 0..1 (0.5 = default). */
    public float glassShadow = 0.5f;
    /**
     * Spotify app Client ID for the library (PKCE login, no secret). The app needs the redirect URI
     * http://127.0.0.1:8888/callback; its owner must have Premium while it is in development mode.
     */
    public String spotifyClientId = "";
    /** Library service shown first: "spotify" or "yandex". */
    public String libraryProvider = "spotify";
    /** Blurred album cover behind the player panel. */
    public boolean coverBackground = true;
    /** Show time-synced lyrics (from lrclib.net) in the player. */
    public boolean showLyrics = true;
    /** Look of the island and panels: "liquid_glass" or an opaque color theme (see Theme). */
    public String theme = "liquid_glass";
    /** Draw the mod's text with Inter instead of the Minecraft font. */
    public boolean interFont = false;
    /** Island placement: "top", "top_left", "top_right", "bottom_left" or "bottom_right" (see IslandPosition). */
    public String islandPosition = "top";
    /** Show the album cover in the compact island; off leaves only the equalizer. */
    public boolean islandCover = true;
    /** The lyrics panel next to the /glassify player (its own button toggles it). */
    public boolean lyricsPanel = true;
    /** Gap between the top of the screen and the island, in GUI pixels. */
    public int islandOffset = 4;

    private static GlassifyConfig instance;

    public static synchronized GlassifyConfig get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    private static GlassifyConfig load() {
        GlassifyConfig config = null;
        if (Files.exists(FILE)) {
            try {
                config = GSON.fromJson(Files.readString(FILE, StandardCharsets.UTF_8), GlassifyConfig.class);
            } catch (Exception e) {
                Glassify.LOGGER.error("Failed to read {}, using defaults", FILE, e);
            }
        }
        if (config == null) {
            config = new GlassifyConfig();
        }
        if (config.sourceApp == null) {
            config.sourceApp = "";
        }
        config.save();
        return config;
    }

    public void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            Glassify.LOGGER.error("Failed to write {}", FILE, e);
        }
    }
}
