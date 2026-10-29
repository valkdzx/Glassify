package dev.valkdz.glassify.mixin;

import dev.valkdz.glassify.client.hud.IslandControl;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While the island is held open (Alt) without a screen, the mouse drives it instead of the game. */
@Mixin(MouseHandler.class)
public class MouseHandlerMixin {
    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void glassify$islandButton(long window, MouseButtonInfo info, int action, CallbackInfo ci) {
        // action: 1 = press, 0 = release (GLFW)
        if (IslandControl.button(info.button(), action == 1)) {
            ci.cancel();
        }
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void glassify$islandScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (IslandControl.scroll(vertical)) {
            ci.cancel();
        }
    }

    @Inject(method = "onMove", at = @At("TAIL"))
    private void glassify$islandDrag(long window, double x, double y, CallbackInfo ci) {
        IslandControl.moved();
    }
}
