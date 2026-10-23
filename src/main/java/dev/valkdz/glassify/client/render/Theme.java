package dev.valkdz.glassify.client.render;

import dev.valkdz.glassify.client.gui.CoverArt;
import dev.valkdz.glassify.config.GlassifyConfig;

import java.util.Locale;

/**
 * Look of the island and panels: liquid glass over the world (the default) or an opaque color.
 * All opaque colors are dark enough for the white text used everywhere.
 */
public enum Theme {
    LIQUID_GLASS(0),
    GRAPHITE(0x1C1C1E),
    MIDNIGHT(0x111B30),
    OCEAN(0x0D3440),
    FOREST(0x142C1E),
    WINE(0x3B1426),
    AMETHYST(0x291A47),
    /** A dark version of the current cover's color. */
    ALBUM(-1);

    private final int color;

    Theme(int color) {
        this.color = color;
    }

    public static Theme current() {
        String name = GlassifyConfig.get().theme;
        if (name != null) {
            for (Theme theme : values()) {
                if (theme.id().equals(name)) {
                    return theme;
                }
            }
        }
        return LIQUID_GLASS;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String translationKey() {
        return "glassify.theme." + id();
    }

    public boolean opaque() {
        return this != LIQUID_GLASS;
    }

    public Theme next() {
        return values()[(ordinal() + 1) % values().length];
    }

    /** The fill color (RGB) of an opaque theme. */
    public int fill() {
        if (this != ALBUM) {
            return color;
        }
        int accent = CoverArt.INSTANCE.accent();
        int r = (accent >> 16 & 0xFF) * 30 / 100 + 8;
        int g = (accent >> 8 & 0xFF) * 30 / 100 + 8;
        int b = (accent & 0xFF) * 30 / 100 + 10;
        return r << 16 | g << 8 | b;
    }
}
