package dev.valkdz.glassify.mixin;

import dev.valkdz.glassify.client.hud.DynamicIsland;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.BossHealthOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Boss bars move down below the island while it is shown at the top of the screen, instead of hiding under it. */
@Mixin(BossHealthOverlay.class)
public class BossHealthOverlayMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void glassify$belowIsland(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        graphics.pose().pushMatrix();
        graphics.pose().translate(0, DynamicIsland.reservedTop());
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void glassify$restore(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        graphics.pose().popMatrix();
    }
}
