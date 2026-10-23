package dev.valkdz.spotglass.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.valkdz.spotglass.SpotGlass;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * User-editable settings, stored in config/spotglass.json.
 */
public final class SpotGlassConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("spotglass.json");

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
    /** Gap between the top of the screen and the island, in GUI pixels. */
    public int islandOffset = 4;

    private static SpotGlassConfig instance;

    public static synchronized SpotGlassConfig get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    private static SpotGlassConfig load() {
        SpotGlassConfig config = null;
        if (Files.exists(FILE)) {
            try {
                config = GSON.fromJson(Files.readString(FILE, StandardCharsets.UTF_8), SpotGlassConfig.class);
            } catch (Exception e) {
                SpotGlass.LOGGER.error("Failed to read {}, using defaults", FILE, e);
            }
        }
        if (config == null) {
            config = new SpotGlassConfig();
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
            SpotGlass.LOGGER.error("Failed to write {}", FILE, e);
        }
    }
}
