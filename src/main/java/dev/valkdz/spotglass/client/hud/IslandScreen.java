package dev.valkdz.spotglass.client.hud;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Invisible screen that is open while the expand key is held: it frees the mouse so the expanded
 * island's buttons can be clicked, and closes itself as soon as the key is released.
 * The island itself is still drawn by the HUD underneath.
 */
public final class IslandScreen extends Screen {
    private static IslandScreen current;

    private final KeyMapping holdKey;
    private double mouseX = -1;
    private double mouseY = -1;

    public IslandScreen(KeyMapping holdKey) {
        super(Component.empty());
        this.holdKey = holdKey;
    }

    public static boolean isOpen() {
        return current != null;
    }

    public static double mouseX() {
        return current != null ? current.mouseX : -1;
    }

    public static double mouseY() {
        return current != null ? current.mouseY : -1;
    }

    @Override
    public void added() {
        super.added();
        current = this;
    }

    @Override
    public void removed() {
        DynamicIsland.release();
        if (current == this) {
            current = null;
        }
        super.removed();
    }

    @Override
    public void tick() {
        // Key events go to the screen now, so poll the physical key instead of the mapping.
        InputConstants.Key key = KeyMappingHelper.getBoundKeyOf(holdKey);
        if (key.getType() != InputConstants.Type.KEYSYM || !InputConstants.isKeyDown(minecraft.getWindow(), key.getValue())) {
            onClose();
        }
    }

    /**
     * Opening a screen releases every key mapping and stops feeding them, which would stop the player.
     * While the island is held open, mirror the physical movement keys back onto their mappings each tick.
     */
    public static void keepMoving(Minecraft client) {
        if (current == null) {
            return;
        }
        Options options = client.options;
        for (KeyMapping mapping : new KeyMapping[]{options.keyUp, options.keyDown, options.keyLeft, options.keyRight,
                options.keyJump, options.keySprint, options.keyShift}) {
            InputConstants.Key key = KeyMappingHelper.getBoundKeyOf(mapping);
            mapping.setDown(key.getType() == InputConstants.Type.KEYSYM && key.getValue() != InputConstants.UNKNOWN.getValue()
                    && InputConstants.isKeyDown(client.getWindow(), key.getValue()));
        }
    }

    @Override
    public void mouseMoved(double x, double y) {
        mouseX = x;
        mouseY = y;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return event.button() == 0 && DynamicIsland.click(event.x(), event.y());
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        mouseX = event.x();
        mouseY = event.y();
        return DynamicIsland.drag(event.x());
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return DynamicIsland.release();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // Nothing: the world stays fully visible.
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
