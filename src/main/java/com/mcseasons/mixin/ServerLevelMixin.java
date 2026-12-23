package com.mcseasons.mixin;

import com.mcseasons.world.WorldSim;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
    /** Every ticking chunk gets weather, not just the area around players. */
    @Inject(method = "tickChunk", at = @At("TAIL"))
    private void mcseasons$tickChunk(LevelChunk chunk, int randomTickSpeed, CallbackInfo ci) {
        WorldSim.tickChunk((ServerLevel) (Object) this, chunk);
    }
}
