package dev.valkdz.spotglass.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.valkdz.spotglass.SpotGlass;
import dev.valkdz.spotglass.client.gui.MiniPlayerWidget;
import dev.valkdz.spotglass.client.gui.SpotifyScreen;
import dev.valkdz.spotglass.client.hud.DynamicIsland;
import dev.valkdz.spotglass.client.hud.IslandScreen;
import dev.valkdz.spotglass.client.render.IslandRendering;
import dev.valkdz.spotglass.config.SpotGlassConfig;
import dev.valkdz.spotglass.media.MediaService;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

public class MainClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        MediaService.init();
        IslandRendering.init();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) ->
                dispatcher.register(ClientCommands.literal("player").executes(command -> {
                    Minecraft client = command.getSource().getClient();
                    // Chat closes itself after running the command, so open the screen on the next tick.
                    client.schedule(() -> client.gui.setScreen(new SpotifyScreen()));
                    return 1;
                })));

        // A player under the pause menu buttons.
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof PauseScreen pause && pause.showsPauseMenu()) {
                int bottom = 0;
                for (AbstractWidget widget : Screens.getWidgets(screen)) {
                    bottom = Math.max(bottom, widget.getBottom());
                }
                // Below the menu buttons when it fits, otherwise pinned to the bottom edge.
                int y = Math.max(6, Math.min(height - MiniPlayerWidget.HEIGHT - 6, bottom + 10));
                Screens.getWidgets(screen).add(new MiniPlayerWidget((width - MiniPlayerWidget.WIDTH) / 2, y));
                MediaService.get().startWatching();
                ScreenEvents.remove(screen).register(removed -> MediaService.get().stopWatching());
            }
        });

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(SpotGlass.MOD_ID, "island"), new DynamicIsland());

        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(SpotGlass.MOD_ID, "main"));
        KeyMapping toggleIsland = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.spotglass.toggle_island", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_M, category));
        KeyMapping expandIsland = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.spotglass.expand_island", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT, category));

        ClientTickEvents.START_CLIENT_TICK.register(IslandScreen::keepMoving);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            SpotGlassConfig config = SpotGlassConfig.get();
            while (toggleIsland.consumeClick()) {
                config.hudEnabled = !config.hudEnabled;
                config.save();
            }
            MediaService media = MediaService.get();
            media.setHudActive(config.hudEnabled && client.level != null);
            // Holding the expand key opens the island controls (only in game, with something playing).
            if (expandIsland.isDown() && client.gui.screen() == null && client.level != null
                    && config.hudEnabled && media.state() != null) {
                client.gui.setScreen(new IslandScreen(expandIsland));
            }
        });
    }
}
