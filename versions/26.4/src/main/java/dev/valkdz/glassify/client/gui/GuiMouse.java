package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.mixin.GuiGraphicsExtractorAccessor;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * 26.4 only: render methods no longer take the mouse position, widgets read it from the extractor. A scaled screen
 * draws its widgets with the mouse divided by its size, and puts the real one back afterwards.
 */
final class GuiMouse {
    private GuiMouse() {
    }

    static void scaled(GuiGraphicsExtractor graphics, float size, Runnable draw) {
        GuiGraphicsExtractorAccessor mouse = (GuiGraphicsExtractorAccessor) graphics;
        int x = mouse.glassify$mouseX();
        int y = mouse.glassify$mouseY();
        mouse.glassify$setMouseX(Math.round(x / size));
        mouse.glassify$setMouseY(Math.round(y / size));
        try {
            draw.run();
        } finally {
            mouse.glassify$setMouseX(x);
            mouse.glassify$setMouseY(y);
        }
    }
}
