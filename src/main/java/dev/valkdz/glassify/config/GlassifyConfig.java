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
    public float glassBlur = 0.28f;
    /** Glass tint, 0..1: 0 is clear glass, 1 strongly tinted (like the iOS clear / tinted setting). */
    public float glassTint = 0.25f;
    /** Colour fringing at the glass rim, 0..1 (1 = strong prism effect). */
    public float glassDispersion = 0.36f;
    /** Colour saturation of what is seen through the glass, 0..1 (0.5 = slightly boosted). */
    public float glassSaturation = 0.65f;
    /** Brightness of the rim light and sheen, 0..1 (0.5 = default, 0 = none). */
    public float glassRim = 0.5f;
    /** Shadow under the island and panels, 0..1 (0.5 = default). */
    public float glassShadow = 0.5f;
    /** The Spotify app built into the mod; a development-mode app only lets in users its owner added. */
    public static final String DEFAULT_SPOTIFY_CLIENT_ID = "";
    /**
     * Spotify app Client ID for the library. The app needs the redirect URI http://127.0.0.1:<port>/callback;
     * its owner must have Premium while it is in development mode. Empty uses the built-in app.
     */
    public String spotifyClientId = DEFAULT_SPOTIFY_CLIENT_ID;
    /** Optional Client Secret of that app: empty logs in with PKCE, set uses the classic Authorization Code flow. */
    public String spotifyClientSecret = "";
    /** Local port the login redirect comes back to; must match the redirect URI in the Spotify app. */
    public int spotifyRedirectPort = 8888;
    /** Library service shown first: "spotify" or "yandex". */
    public String libraryProvider = "spotify";
    /** Show time-synced lyrics (from lrclib.net) in the player. */
    public boolean showLyrics = true;
    /** Look of the island and panels: "liquid_glass" or an opaque color theme (see Theme). */
    public String theme = "liquid_glass";
    /** Draw the mod's text with Inter instead of the Minecraft font. */
    public boolean interFont = false;
    /** Island placement: "top", "top_left", "top_right", "bottom_left" or "bottom_right" (see IslandPosition). */
    public String islandPosition = "top";
    /** Place the island at a manually chosen screen position. */
    public boolean islandFreePlace = false;
    /** Free placement as a fraction of the available horizontal travel (0 = left, 1 = right). */
    public float islandFreeX = 0.5f;
    /** Free placement as a fraction of the available vertical travel (0 = top, 1 = bottom). */
    public float islandFreeY = 0f;
    /** Show the album cover in the compact island; off leaves only the equalizer. */
    public boolean islandCover = true;
    /** The lyrics panel next to the /glassify player (its own button toggles it). */
    public boolean lyricsPanel = true;
    /** Gap between the top of the screen and the island, in GUI pixels. */
    public int islandOffset = 4;
    /** In inventories and the chat the island expands while hovered. */
    public boolean islandHoverExpand = true;
    /** Boss bars move down below the island at the top centre. */
    public boolean bossBarShift = true;
    /** The synced lyrics line in the expanded island. */
    public boolean islandLyrics = true;
    /** Show playback progress along the bottom edge of the compact island. */
    public boolean islandProgress = false;
    /** How long the island stays after playback pauses, in seconds; ISLAND_ALWAYS keeps it shown. */
    public int islandLingerSeconds = 8;
    /** Equalizer sensitivity, 0.5..2. */
    public float equalizerGain = 1f;
    /** The "Now playing" toast when a track is started from the library. */
    public boolean nowPlayingToast = true;
    /** How long the toast stays, in seconds. */
    public int toastSeconds = 3;
    /** Also show the toast whenever the playing track changes, not only for tracks started from the library. */
    public boolean toastOnTrackChange = false;
    /** Volume step of the volume up / down keys, in percent. */
    public int volumeStep = 5;
    /** The "Up next" list under the player (Spotify, or Yandex Music over its debug port). */
    public boolean upNext = true;
    /** The mini player in the pause menu. */
    public boolean pauseMiniPlayer = true;
    /** The library refreshes its lists in the background while open. */
    public boolean libraryAutoRefresh = true;
    /** Size of the island, 0.5..2 (1 = normal). */
    public float islandScale = 1f;
    /** Size of the Glassify screens (player, library, settings), 0.5..1.5 (1 = normal). */
    public float guiSize = 1f;
    /** Speed of all GUI animations, 0.5..2 (1 = normal). */
    public float animationSpeed = 1f;
    /** Showcase mode (/glassify showcase on): invented names, white covers and made-up lyrics everywhere. */
    public boolean showcase = false;
    /** Lets older config files be upgraded (0 = written before versioning). */
    public int configVersion;

    public static final int ISLAND_ALWAYS = 31;
    private static final int CURRENT_VERSION = 2;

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
            config.configVersion = CURRENT_VERSION;
        }
        config.upgrade();
        if (config.sourceApp == null) {
            config.sourceApp = "";
        }
        if (config.spotifyClientId == null || config.spotifyClientId.isBlank()) {
            config.spotifyClientId = DEFAULT_SPOTIFY_CLIENT_ID;
        }
        if (config.spotifyClientSecret == null) {
            config.spotifyClientSecret = "";
        }
        if (config.spotifyRedirectPort < 1024 || config.spotifyRedirectPort > 65535) {
            config.spotifyRedirectPort = 8888;
        }
        config.volumeStep = Math.clamp(config.volumeStep, 1, 25);
        config.save();
        return config;
    }

    /** Version 2 made the default glass clearer; untouched old defaults move to the new ones. */
    private void upgrade() {
        if (configVersion < 2) {
            if (glassTint == 0.5f && glassBlur == 0.32f && glassSaturation == 0.5f) {
                GlassifyConfig defaults = new GlassifyConfig();
                glassTint = defaults.glassTint;
                glassBlur = defaults.glassBlur;
                glassSaturation = defaults.glassSaturation;
            }
            configVersion = CURRENT_VERSION;
        }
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
