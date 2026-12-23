package com.mcseasons.net;

import com.mcseasons.SeasonsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SeasonSyncPayload(int dayOffset, int daysPerSeason, float waterBalance,
                                float windX, float windZ, float storm) implements CustomPacketPayload {
    public static final Type<SeasonSyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(SeasonsMod.MOD_ID, "sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SeasonSyncPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.INT, SeasonSyncPayload::dayOffset,
            ByteBufCodecs.VAR_INT, SeasonSyncPayload::daysPerSeason,
            ByteBufCodecs.FLOAT, SeasonSyncPayload::waterBalance,
            ByteBufCodecs.FLOAT, SeasonSyncPayload::windX,
            ByteBufCodecs.FLOAT, SeasonSyncPayload::windZ,
            ByteBufCodecs.FLOAT, SeasonSyncPayload::storm,
            SeasonSyncPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
