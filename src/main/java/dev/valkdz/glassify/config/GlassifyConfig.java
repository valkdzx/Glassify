package dev.valkdz.glassify.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.valkdz.glassify.Glassify;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class GlassifyConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("glassify.json");

    public String sourceApp = "spotify";
    public int pollIntervalMs = 500;
    public boolean hudEnabled = true;
    public float glassRefraction = 0.5f;
    public float glassBlur = 0.28f;
    public float glassTint = 0.25f;
    public float glassDispersion = 0.36f;
    public float glassSaturation = 0.5f;
    public float glassRim = 0.5f;
    public float glassShadow = 0.5f;
    public String spotifyClientId = "";
    public String spotifyClientSecret = "";
    public int spotifyRedirectPort = 8888;
    public String libraryProvider = "spotify";
    public boolean showLyrics = true;
    public String theme = "liquid_glass";
    public boolean interFont = false;
    public String islandPosition = "top";
    public boolean islandFreePlace = false;
    public float islandFreeX = 0.5f;
    public float islandFreeY = 0f;
    public boolean islandDrop = false;
    public boolean islandCover = true;
    public boolean lyricsPanel = true;
    public int islandOffset = 4;
    public boolean islandHoverExpand = true;
    public boolean bossBarShift = true;
    public boolean islandLyrics = true;
    public boolean islandProgress = false;
    public int islandLingerSeconds = 8;
    public float equalizerGain = 1f;
    public String equalizerColorMode = "cover";
    public int equalizerColor = 0x1ED760;
    public boolean progressAccent = false;
    public boolean nowPlayingToast = true;
    public int toastSeconds = 3;
    public boolean toastOnTrackChange = false;
    public int volumeStep = 5;
    public boolean upNext = true;
    public boolean pauseMiniPlayer = true;
    public boolean libraryAutoRefresh = true;
    public float islandScale = 1f;
    public float guiSize = 1f;
    public float animationSpeed = 1f;
    public boolean showcase = false;
    public int configVersion;

    public static final int ISLAND_ALWAYS = 31;
    private static final int CURRENT_VERSION = 3;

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
        config.spotifyClientId = config.spotifyClientId == null ? "" : config.spotifyClientId.strip();
        if (config.spotifyClientSecret == null) {
            config.spotifyClientSecret = "";
        }
        if (config.spotifyRedirectPort < 1024 || config.spotifyRedirectPort > 65535) {
            config.spotifyRedirectPort = 8888;
        }
        config.volumeStep = Math.clamp(config.volumeStep, 1, 25);
        if (!"white".equals(config.equalizerColorMode) && !"custom".equals(config.equalizerColorMode)) {
            config.equalizerColorMode = "cover";
        }
        config.equalizerColor &= 0xFFFFFF;
        config.save();
        return config;
    }

    private void upgrade() {
        if (configVersion < 2) {
            if (glassTint == 0.5f && glassBlur == 0.32f && glassSaturation == 0.5f) {
                GlassifyConfig defaults = new GlassifyConfig();
                glassTint = defaults.glassTint;
                glassBlur = defaults.glassBlur;
                glassSaturation = defaults.glassSaturation;
            }
        }
        // Version 3 made glass saturation neutral at 0.5; the old default (0.65) boosted it by half, so the world
        // looked more saturated through the glass than around it.
        if (configVersion < 3 && Math.abs(glassSaturation - 0.65f) < 0.001f) {
            glassSaturation = 0.5f;
        }
        configVersion = CURRENT_VERSION;
    }

    public void resetToDefaults() {
        GlassifyConfig defaults = new GlassifyConfig();
        for (java.lang.reflect.Field field : GlassifyConfig.class.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            String name = field.getName();
            if (java.lang.reflect.Modifier.isStatic(modifiers) || name.startsWith("spotify") || name.equals("sourceApp")
                    || name.equals("libraryProvider") || name.equals("configVersion") || name.equals("showcase")) {
                continue;
            }
            try {
                field.set(this, field.get(defaults));
            } catch (IllegalAccessException e) {
                Glassify.LOGGER.warn("Could not reset {}", name, e);
            }
        }
        save();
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
