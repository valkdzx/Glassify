package dev.valkdz.glassify.client.hud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.valkdz.glassify.media.MediaService;
import net.minecraft.client.Minecraft;

public final class IslandControl {
    private static boolean active;
    private static boolean dragging;
    private static DynamicIsland island;

    private IslandControl() {
    }

    public static boolean active() {
        return active;
    }

    public static void update(Minecraft client, boolean held, DynamicIsland target) {
        island = target;
        boolean allowed = held && client.gui.screen() == null && client.level != null && MediaService.get().state() != null;
        if (allowed && !active) {
            active = true;
            client.mouseHandler.releaseMouse();
        } else if (!allowed && active) {
            active = false;
            if (dragging) {
                dragging = false;
                island.release();
            }
            // Back to steering the camera, unless a screen opened meanwhile (it manages the mouse itself).
            if (client.gui.screen() == null && client.isWindowActive()) {
                client.mouseHandler.grabMouse();
            }
        }
    }

    public static double guiX() {
        Minecraft client = Minecraft.getInstance();
        return client.mouseHandler.getScaledXPos(client.getWindow());
    }

    public static double guiY() {
        Minecraft client = Minecraft.getInstance();
        return client.mouseHandler.getScaledYPos(client.getWindow());
    }

    public static boolean button(int button, boolean pressed) {
        if (!active || island == null) {
            return false;
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT && pressed) {
            dragging = true;
            island.click(guiX(), guiY());
        } else if (button == InputConstants.MOUSE_BUTTON_LEFT && dragging) {
            dragging = false;
            island.release();
        }
        return true;
    }

    public static void moved() {
        if (active && dragging && island != null) {
            island.drag(guiX());
        }
    }

    public static boolean scroll(double amount) {
        if (!active || island == null) {
            return false;
        }
        island.scroll(guiX(), guiY(), amount);
        return true;
    }
}
