package dev.valkdz.glassify.mixin;

import dev.valkdz.glassify.client.hud.DynamicIsland;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Jade (the block info overlay) moves its tooltip down when it would cover the boss bars. The island is added to
 * that area, so the tooltip slides below the island too, and follows it while it expands.
 * Jade is optional: without it this mixin is skipped. Its Rect2f is reached by reflection to avoid a dependency.
 */
@Pseudo
@Mixin(targets = "snownee.jade.util.ClientProxy", remap = false)
public class JadeClientProxyMixin {
    private static Constructor<?> glassify$rect;
    private static Method[] glassify$getters;

    @Inject(method = "getBossBarRect()Lsnownee/jade/api/ui/Rect2f;", at = @At("RETURN"), cancellable = true, require = 0)
    private static void glassify$withIsland(CallbackInfoReturnable<Object> cir) {
        float[] island = DynamicIsland.topArea();
        if (island == null) {
            return;
        }
        try {
            if (glassify$rect == null) {
                Class<?> type = Class.forName("snownee.jade.api.ui.Rect2f");
                glassify$rect = type.getConstructor(float.class, float.class, float.class, float.class);
                glassify$getters = new Method[]{type.getMethod("getX"), type.getMethod("getY"), type.getMethod("getRight"),
                        type.getMethod("getBottom")};
            }
            float left = island[0];
            float top = island[1];
            float right = island[2];
            float bottom = island[3];
            Object bossBars = cir.getReturnValue();
            if (bossBars != null) {
                // One area covering both, so the tooltip ends up below whichever reaches lower.
                left = Math.min(left, (float) glassify$getters[0].invoke(bossBars));
                top = Math.min(top, (float) glassify$getters[1].invoke(bossBars));
                right = Math.max(right, (float) glassify$getters[2].invoke(bossBars));
                bottom = Math.max(bottom, (float) glassify$getters[3].invoke(bossBars));
            }
            cir.setReturnValue(glassify$rect.newInstance(left, top, right - left, bottom - top));
        } catch (ReflectiveOperationException | RuntimeException e) {
            // A Jade version with another API: leave its own area as it was.
        }
    }
}
