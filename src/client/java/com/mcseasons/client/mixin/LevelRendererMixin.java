package com.mcseasons.client.mixin;

import com.mcseasons.client.ClientWind;
import com.mcseasons.config.SeasonsConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Slants rain and snow with the wind. The precipitation is drawn in camera-relative space,
 * so a shear on the model-view matrix tilts every streak: the top of each streak sits upwind.
 * The pivot is roughly at the player's feet, so rain still lands where vanilla puts it.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @Unique private static final float SLANT = 1.1f;
    @Unique private static final float MAX_SHEAR = 1.4f;
    @Unique private static final float PIVOT_Y = -1.6f;
    @Unique private boolean mcseasons$pushed;

    @Inject(method = "renderSnowAndRain", at = @At("HEAD"))
    private void mcseasons$slantStart(LightTexture light, float partialTick, double camX, double camY, double camZ, CallbackInfo ci) {
        mcseasons$pushed = false;
        if (!SeasonsConfig.get().slantedPrecipitation) return;
        // Looking up (xRot -90) the tilted sheets show face-on as slabs, so fade the slant out.
        float pitch = Minecraft.getInstance().gameRenderer.getMainCamera().getXRot();
        float lookFade = Mth.clamp((pitch + 55f) / 35f, 0f, 1f);
        float kx = -ClientWind.x * SLANT * lookFade;
        float kz = -ClientWind.z * SLANT * lookFade;
        float mag = (float) Math.sqrt(kx * kx + kz * kz);
        if (mag < 0.03f) return;
        if (mag > MAX_SHEAR) {
            kx *= MAX_SHEAR / mag;
            kz *= MAX_SHEAR / mag;
        }
        Matrix4fStack stack = RenderSystem.getModelViewStack();
        stack.pushMatrix();
        stack.translate(0, PIVOT_Y, 0);
        stack.mul(new Matrix4f().m10(kx).m12(kz)); // x += kx*y, z += kz*y
        stack.translate(0, -PIVOT_Y, 0);
        RenderSystem.applyModelViewMatrix();
        mcseasons$pushed = true;
    }

    @Inject(method = "renderSnowAndRain", at = @At("RETURN"))
    private void mcseasons$slantEnd(LightTexture light, float partialTick, double camX, double camY, double camZ, CallbackInfo ci) {
        if (!mcseasons$pushed) return;
        RenderSystem.getModelViewStack().popMatrix();
        RenderSystem.applyModelViewMatrix();
        mcseasons$pushed = false;
    }
}
