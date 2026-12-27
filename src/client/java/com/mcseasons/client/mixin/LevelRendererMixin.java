package com.mcseasons.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mcseasons.client.ClientWind;
import com.mcseasons.config.SeasonsConfig;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Slants rain and snow with the wind. The weather columns are built in camera-relative space,
 * so shearing each vertex sideways by its height tilts every streak: the top sits upwind. The
 * pivot is roughly at the player's feet, so rain still lands where vanilla puts it.
 */
@Mixin(WeatherEffectRenderer.class)
public abstract class LevelRendererMixin {
    @Unique private static final float SLANT = 1.1f;
    @Unique private static final float MAX_SHEAR = 1.4f;
    @Unique private static final float PIVOT_Y = -1.6f;
    @Unique private float mcseasons$kx, mcseasons$kz;

    @Inject(method = "prepare", at = @At("HEAD"))
    private void mcseasons$slant(Vec3 cameraPos, WeatherRenderState state, CallbackInfo ci) {
        mcseasons$kx = mcseasons$kz = 0f;
        if (!SeasonsConfig.get().slantedPrecipitation) return;
        // Looking up (xRot -90) the tilted sheets show face-on as slabs, so fade the slant out.
        float pitch = Minecraft.getInstance().gameRenderer.mainCamera().xRot();
        float lookFade = Math.clamp((pitch + 55f) / 35f, 0f, 1f);
        float kx = -ClientWind.x * SLANT * lookFade;
        float kz = -ClientWind.z * SLANT * lookFade;
        float mag = (float) Math.sqrt(kx * kx + kz * kz);
        if (mag < 0.03f) return;
        if (mag > MAX_SHEAR) {
            kx *= MAX_SHEAR / mag;
            kz *= MAX_SHEAR / mag;
        }
        mcseasons$kx = kx;
        mcseasons$kz = kz;
    }

    @WrapOperation(method = "prepareInstances", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;addVertex(FFF)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private VertexConsumer mcseasons$shear(VertexConsumer builder, float x, float y, float z, Operation<VertexConsumer> original) {
        float h = y - PIVOT_Y;
        return original.call(builder, x + mcseasons$kx * h, y, z + mcseasons$kz * h);
    }
}
