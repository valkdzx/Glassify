package dev.valkdz.glassify.client;

import net.minecraft.network.chat.Component;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import com.mojang.blaze3d.platform.InputConstants;
import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.Workers;
import dev.valkdz.glassify.client.gui.LibraryScreen;
import dev.valkdz.glassify.client.gui.LikeController;
import dev.valkdz.glassify.client.gui.MiniPlayerWidget;
import dev.valkdz.glassify.client.gui.PlayerScreen;
import dev.valkdz.glassify.client.hud.DynamicIsland;
import dev.valkdz.glassify.client.hud.IslandControl;
import dev.valkdz.glassify.client.hud.NowPlayingToast;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.media.MediaService;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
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

public class MainClient implements ClientModInitializer {
    /** Opens the player (X by default); pressing it again in the player closes it. */
    public static KeyMapping openPlayer;


    /** Space between the pause menu buttons and the mini player, and around the screen's edge. */
    private static final int PAUSE_GAP = 8;
    /** The pause menu's "Game Menu" title ends about here; its buttons never move above it. */
    private static final int PAUSE_TITLE_BOTTOM = 54;

    /**
     * The mini player for the pause menu, placed for the window: below the buttons when it fits; beside them on a
     * wide but short window; otherwise the compact version below, moving the buttons up (never over the title)
     * when even that doesn't fit.
     */
    private static MiniPlayerWidget pauseMiniPlayer(java.util.List<AbstractWidget> buttons, int width, int height,
                                                    int top, int bottom, int right) {
        int centredX = (width - MiniPlayerWidget.WIDTH) / 2;
        int free = height - PAUSE_GAP - bottom - PAUSE_GAP;
        if (free >= MiniPlayerWidget.HEIGHT) {
            return new MiniPlayerWidget(centredX, bottom + PAUSE_GAP + Math.min(2, free - MiniPlayerWidget.HEIGHT));
        }
        int side = width - right - 2 * PAUSE_GAP;
        if (side >= MiniPlayerWidget.WIDTH) {
            int x = right + PAUSE_GAP + (side - MiniPlayerWidget.WIDTH) / 2;
            int y = Math.max(PAUSE_GAP, top + (bottom - top - MiniPlayerWidget.HEIGHT) / 2);
            return new MiniPlayerWidget(x, y);
        }
        int missing = MiniPlayerWidget.COMPACT_HEIGHT - free;
        int shift = Math.clamp(missing, 0, Math.max(0, top - PAUSE_TITLE_BOTTOM));
        if (shift > 0) {
            for (AbstractWidget button : buttons) {
                button.setY(button.getY() - shift);
            }
        }
        int y = Math.min(bottom - shift + PAUSE_GAP, height - PAUSE_GAP - MiniPlayerWidget.COMPACT_HEIGHT);
        return new MiniPlayerWidget(centredX, Math.max(PAUSE_GAP, y), true);
    }

    /** Showcase mode: invented names, white covers and made-up lyrics, for recording without showing one's music. */
    private static int showcase(FabricClientCommandSource source, boolean on) {
        GlassifyConfig config = GlassifyConfig.get();
        config.showcase = on;
        config.save();
        source.sendFeedback(Component.translatable(on ? "glassify.showcase.on" : "glassify.showcase.off"));
        return 1;
    }

    @Override
    public void onInitializeClient() {
        // TEMPORARY: applies `gradlew classes` to the running dev client (does nothing outside runClient).
        dev.valkdz.glassify.dev.HotSwap.start();
        MediaService.init();
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            MediaService.get().shutdown();
            Workers.shutdown();
        });
        IslandRendering.init();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) ->
                dispatcher.register(ClientCommands.literal("glassify").executes(command -> {
                    Minecraft client = command.getSource().getClient();
                    // Chat closes itself after running the command, so open the screen on the next tick.
                    client.schedule(() -> client.gui.setScreen(new PlayerScreen()));
                    return 1;
                }).then(ClientCommands.literal("showcase")
                        .then(ClientCommands.literal("on").executes(command -> showcase(command.getSource(), true)))
                        .then(ClientCommands.literal("off").executes(command -> showcase(command.getSource(), false))))));

        // A player under the pause menu buttons.
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof PauseScreen pause && pause.showsPauseMenu() && GlassifyConfig.get().pauseMiniPlayer) {
                java.util.List<AbstractWidget> buttons = java.util.List.copyOf(Screens.getWidgets(screen));
                int top = height;
                int bottom = 0;
                int right = 0;
                for (AbstractWidget widget : buttons) {
                    top = Math.min(top, widget.getY());
                    bottom = Math.max(bottom, widget.getBottom());
                    right = Math.max(right, widget.getRight());
                }
                Screens.getWidgets(screen).add(pauseMiniPlayer(buttons, width, height, top, bottom, right));
                MediaService.get().startWatching();
                ScreenEvents.remove(screen).register(removed -> MediaService.get().stopWatching());
            }
        });

        DynamicIsland island = new DynamicIsland();
        // Added once every mod has started, so the island is drawn after (above) the HUD of other mods too.
        ClientLifecycleEvents.CLIENT_STARTED.register(client ->
                HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "island"), island));
        // In inventories and the chat the island is drawn over the screen and expands on hover.
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof AbstractContainerScreen<?> || screen instanceof ChatScreen) {
                ScreenEvents.afterExtract(screen).register((over, graphics, mouseX, mouseY, partialTick) ->
                        island.drawOver(over, graphics, mouseX, mouseY));
                ScreenMouseEvents.allowMouseClick(screen).register((over, event) ->
                        event.button() != InputConstants.MOUSE_BUTTON_LEFT || !island.hostClick(event.x(), event.y()));
                ScreenMouseEvents.allowMouseDrag(screen).register((over, event, dragX, dragY) -> !island.hostDrag(event.x()));
                ScreenMouseEvents.allowMouseRelease(screen).register((over, event) -> !island.hostRelease());
                ScreenMouseEvents.allowMouseScroll(screen).register((over, mouseX, mouseY, horizontal, vertical) ->
                        !island.hostScroll(mouseX, mouseY, vertical));
                ScreenEvents.remove(screen).register(island::hostRemoved);
            }
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "now_playing"), new NowPlayingToast());

        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "main"));
        KeyMapping toggleIsland = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.glassify.toggle_island", InputConstants.Type.KEYSYM, InputConstants.KEY_M, category));
        openPlayer = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.glassify.open_player", InputConstants.Type.KEYSYM, InputConstants.KEY_X, category));
        KeyMapping expandIsland = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.glassify.expand_island", InputConstants.Type.KEYSYM, InputConstants.KEY_LALT, category));
        // Playback keys are unbound by default so they don't clash with other mods; set them in Controls.
        KeyMapping playPause = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.glassify.play_pause", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), category));
        KeyMapping nextTrack = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.glassify.next", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), category));
        KeyMapping previousTrack = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.glassify.previous", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), category));
        KeyMapping likeTrack = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.glassify.like", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), category));
        KeyMapping shuffle = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.glassify.shuffle", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), category));
        KeyMapping repeat = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.glassify.repeat", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), category));
        KeyMapping volumeUp = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.glassify.volume_up", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), category));
        KeyMapping volumeDown = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.glassify.volume_down", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), category));
        KeyMapping openLibrary = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.glassify.open_library", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            GlassifyConfig config = GlassifyConfig.get();
            while (toggleIsland.consumeClick()) {
                config.hudEnabled = !config.hudEnabled;
                config.save();
            }
            while (openPlayer.consumeClick()) {
                if (client.gui.screen() == null) {
                    client.gui.setScreen(new PlayerScreen());
                }
            }
            MediaService media = MediaService.get();
            while (playPause.consumeClick()) {
                media.togglePlay();
            }
            while (nextTrack.consumeClick()) {
                media.next();
            }
            while (previousTrack.consumeClick()) {
                media.previous();
            }
            while (likeTrack.consumeClick()) {
                LikeController.INSTANCE.toggleFromKey();
            }
            while (shuffle.consumeClick()) {
                media.toggleShuffle();
            }
            while (repeat.consumeClick()) {
                media.cycleRepeat();
            }
            while (volumeUp.consumeClick()) {
                island.nudgeVolume(config.volumeStep);
            }
            while (volumeDown.consumeClick()) {
                island.nudgeVolume(-config.volumeStep);
            }
            while (openLibrary.consumeClick()) {
                if (client.gui.screen() == null) {
                    client.gui.setScreen(new LibraryScreen(null));
                }
            }
            NowPlayingToast.follow(media.state());
            // Watched in game even while the island is toggled off, so the expand key can still open it.
            media.setHudActive(client.level != null);
            // Holding the expand key opens the island controls (only in game, with something playing).
            IslandControl.update(client, expandIsland.isDown(), island);
        });
    }
}
