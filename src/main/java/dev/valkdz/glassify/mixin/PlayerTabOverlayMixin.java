package dev.valkdz.glassify.mixin;

import dev.valkdz.glassify.client.hud.DynamicIsland;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The player list (Tab) moves down below the island at the top centre instead of being covered by it. */
@Mixin(PlayerTabOverlay.class)
public class PlayerTabOverlayMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;ILnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;)V",
            at = @At("HEAD"))
    private void glassify$belowIsland(GuiGraphicsExtractor graphics, int width, Scoreboard scoreboard, Objective objective,
                                      CallbackInfo ci) {
        graphics.pose().pushMatrix();
        graphics.pose().translate(0, DynamicIsland.tabListShift());
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;ILnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;)V",
            at = @At("RETURN"))
    private void glassify$restore(GuiGraphicsExtractor graphics, int width, Scoreboard scoreboard, Objective objective,
                                  CallbackInfo ci) {
        graphics.pose().popMatrix();
    }
}
