package com.mcseasons.net;

import com.mcseasons.SeasonsMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Temperatures (C) of a slice of blocks for /seasons heatmap. Empty turns the overlay off. */
public record HeatmapPayload(long[] positions, float[] celsius) implements CustomPacketPayload {
    public static final Type<HeatmapPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(SeasonsMod.MOD_ID, "heatmap"));

    public static final StreamCodec<FriendlyByteBuf, HeatmapPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.positions.length);
                for (int i = 0; i < p.positions.length; i++) {
                    buf.writeLong(p.positions[i]);
                    buf.writeFloat(p.celsius[i]);
                }
            },
            buf -> {
                int n = Math.min(buf.readVarInt(), 4096);
                long[] pos = new long[n];
                float[] t = new float[n];
                for (int i = 0; i < n; i++) {
                    pos[i] = buf.readLong();
                    t[i] = buf.readFloat();
                }
                return new HeatmapPayload(pos, t);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
