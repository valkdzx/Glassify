package dev.valkdz.glassify.client.hud;

import dev.valkdz.glassify.config.GlassifyConfig;

import java.util.Locale;

/**
 * Where the island sits. It grows away from its corner or edge when expanded (down from the top, up from the
 * bottom, right from the left), and the now-playing toast slides out of it towards the middle of the screen.
 */
public enum IslandPosition {
    TOP(Horizontal.CENTER, true),
    TOP_LEFT(Horizontal.LEFT, true),
    TOP_RIGHT(Horizontal.RIGHT, true),
    BOTTOM_LEFT(Horizontal.LEFT, false),
    BOTTOM_RIGHT(Horizontal.RIGHT, false);

    private enum Horizontal { LEFT, CENTER, RIGHT }

    private final Horizontal horizontal;
    private final boolean top;

    IslandPosition(Horizontal horizontal, boolean top) {
        this.horizontal = horizontal;
        this.top = top;
    }

    public static IslandPosition current() {
        String name = GlassifyConfig.get().islandPosition;
        for (IslandPosition position : values()) {
            if (position.id().equals(name)) {
                return position;
            }
        }
        return TOP;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String translationKey() {
        return "glassify.position." + id();
    }

    public IslandPosition next() {
        return values()[(ordinal() + 1) % values().length];
    }

    public boolean top() {
        return this.top;
    }

    /** Left edge of a box of this width, {@code margin} away from the screen edge it is anchored to. */
    public float x(int screenWidth, float width, float margin) {
        return switch (horizontal) {
            case LEFT -> margin;
            case CENTER -> (screenWidth - width) / 2f;
            case RIGHT -> screenWidth - margin - width;
        };
    }

    /** Top edge of a box of this height, {@code margin} away from the top or bottom of the screen. */
    public float y(int screenHeight, float height, float margin) {
        return top ? margin : screenHeight - margin - height;
    }
}
