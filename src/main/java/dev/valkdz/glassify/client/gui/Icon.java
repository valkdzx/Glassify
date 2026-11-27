package dev.valkdz.glassify.client.gui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.valkdz.glassify.client.render.IslandRendering;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Smooth vector player icons, drawn by the island shader (MODE_ICON). The id must match ICON_ID in island.fsh.
 */
public enum Icon {
    PLAY(0),
    PAUSE(1),
    NEXT(2),
    PREVIOUS(3),
    SHUFFLE(4),
    REPEAT(5),
    REPEAT_ONE(6),
    VOLUME(7),
    SETTINGS(8),
    LIBRARY(9),
    HEART(10),
    HEART_OUTLINE(11),
    GLASS(12),
    ISLAND(13),
    CLOSE(14),
    LYRICS(15),
    DEVICES(16),
    PALETTE(17),
    MUSIC(18);

    private final RenderPipeline pipeline;

    Icon(int id) {
        this.pipeline = IslandRendering.registerIcon(name().toLowerCase(), id);
    }

    /** Draws the icon into a {@code size} x {@code size} square; anti-aliased at any scale. */
    public void draw(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        IslandRendering.shape(graphics, pipeline, x, y, size, size, color);
    }
}
