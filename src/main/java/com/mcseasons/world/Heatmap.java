package com.mcseasons.world;

import com.mcseasons.net.HeatmapPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * /seasons heatmap: shows the temperature of every block in a slice through what you're
 * looking at, facing you (a cutaway of a wall shows the room behind it).
 */
public final class Heatmap {
    private Heatmap() {}

    private static final Set<UUID> VIEWERS = new HashSet<>();
    private static final int HALF_WIDTH = 6, BELOW = 4, ABOVE = 6;

    /** Turns the overlay on or off for a player; true if now on. */
    public static boolean toggle(ServerPlayer p) {
        if (VIEWERS.remove(p.getUUID())) {
            ServerPlayNetworking.send(p, new HeatmapPayload(new long[0], new float[0]));
            return false;
        }
        VIEWERS.add(p.getUUID());
        return true;
    }

    public static void clear() {
        VIEWERS.clear();
    }

    public static void tick(ServerLevel level) {
        if (VIEWERS.isEmpty() || level.getGameTime() % 10 != 0) return;
        VIEWERS.removeIf(id -> level.getServer().getPlayerList().getPlayer(id) == null);
        for (ServerPlayer p : level.players()) {
            if (VIEWERS.contains(p.getUUID()) && ServerPlayNetworking.canSend(p, HeatmapPayload.TYPE)) ServerPlayNetworking.send(p, slice(level, p));
        }
    }

    private static HeatmapPayload slice(ServerLevel level, ServerPlayer p) {
        Direction facing = p.getDirection();
        HitResult hit = p.pick(24, 1f, false);
        BlockPos center = hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK
                ? b.getBlockPos().relative(facing) // one in: through a wall into the room behind it
                : BlockPos.containing(p.getEyePosition().add(p.getLookAngle().scale(4)));
        Direction across = facing.getClockWise();
        int n = (HALF_WIDTH * 2 + 1) * (BELOW + ABOVE + 1);
        long[] pos = new long[n];
        float[] t = new float[n];
        int i = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int a = -HALF_WIDTH; a <= HALF_WIDTH; a++) {
            for (int v = -BELOW; v <= ABOVE; v++) {
                m.set(center).move(across, a).move(Direction.UP, v);
                if (!level.hasChunk(m.getX() >> 4, m.getZ() >> 4)) continue;
                pos[i] = m.asLong();
                t[i] = Temperature.at(level, m);
                i++;
            }
        }
        return new HeatmapPayload(java.util.Arrays.copyOf(pos, i), java.util.Arrays.copyOf(t, i));
    }
}
