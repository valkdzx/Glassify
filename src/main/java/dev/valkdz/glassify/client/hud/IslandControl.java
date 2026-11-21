package dev.valkdz.glassify.client.hud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.valkdz.glassify.media.MediaService;
import net.minecraft.client.Minecraft;

/**
 * While the expand key (Alt) is held in game, the island expands and the mouse is freed to use its buttons. No screen
 * is opened for this: other mods (minimaps, Jade) hide their HUD while any screen is open, and the player keeps
 * moving normally. Mouse input reaches the island through MouseHandlerMixin instead.
 */
public final class IslandControl {
    private static boolean active;
    private static boolean dragging;
    private static DynamicIsland island;

    private IslandControl() {
    }

    /** Whether the island is held open (Alt) and takes the mouse. */
    public static boolean active() {
        return active;
    }

    /** Call every tick with whether the expand key is held. */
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

    /** A mouse button while held open: the island's buttons and timeline; nothing reaches the game. */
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

    /** Dragging the timeline. */
    public static void moved() {
        if (active && dragging && island != null) {
            island.drag(guiX());
        }
    }

    /** The wheel over the island changes the volume (and never scrolls the hotbar while held open). */
    public static boolean scroll(double amount) {
        if (!active || island == null) {
            return false;
        }
        island.scroll(guiX(), guiY(), amount);
        return true;
    }
}
