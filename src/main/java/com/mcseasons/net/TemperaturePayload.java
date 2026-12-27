package com.mcseasons.net;

import com.mcseasons.SeasonsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** The air temperature where the player stands (C), for the HUD. */
public record TemperaturePayload(float celsius) implements CustomPacketPayload {
    public static final Type<TemperaturePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(SeasonsMod.MOD_ID, "temperature"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TemperaturePayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.FLOAT, TemperaturePayload::celsius, TemperaturePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
