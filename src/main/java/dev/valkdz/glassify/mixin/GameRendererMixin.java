package dev.valkdz.glassify.mixin;

import dev.valkdz.glassify.client.render.Backdrop;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class GameRendererMixin {
    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V"))
    private void glassify$captureBackdrop(DeltaTracker deltaTracker, boolean advanceGameTime, CallbackInfo ci) {
        Backdrop.capture();
    }
}
