package com.mcseasons.client;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.core.SectionPos;

/**
 * Season colours (leaves, grass) are baked into chunk meshes, so they need rebuilding when the
 * colours shift. Instead of throwing every mesh away at once (vanilla's allChanged, which looks
 * like the whole world reloading), this marks sections for a rebuild a batch at a time, nearest
 * first. The old mesh stays on screen until its replacement is ready, so the new colours just
 * sweep outward over a couple of seconds.
 */
final class ColorRefresh {
    private ColorRefresh() {}

    private static final int PER_TICK = 400;
    private static final LongArrayList QUEUE = new LongArrayList();
    private static int index;

    static void start(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        QUEUE.clear();
        index = 0;
        int r = mc.options.getEffectiveRenderDistance() + 1;
        SectionPos c = SectionPos.of(mc.player.blockPosition());
        int minY = mc.level.getMinSectionY(), maxY = mc.level.getMaxSectionY() + 1;
        // Rings outward from the player: nearby colours change first.
        for (int d = 0; d <= r; d++) {
            for (int dx = -d; dx <= d; dx++) {
                for (int dz = -d; dz <= d; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != d) continue;
                    for (int y = minY; y < maxY; y++) QUEUE.add(SectionPos.asLong(c.x() + dx, y, c.z() + dz));
                }
            }
        }
    }

    static void tick(Minecraft mc) {
        if (index >= QUEUE.size()) return;
        if (mc.level == null) {
            QUEUE.clear();
            index = 0;
            return;
        }
        int end = Math.min(QUEUE.size(), index + PER_TICK);
        for (; index < end; index++) {
            long s = QUEUE.getLong(index);
            mc.level.setSectionRangeDirty(SectionPos.x(s), SectionPos.y(s), SectionPos.z(s), SectionPos.x(s), SectionPos.y(s), SectionPos.z(s));
        }
        if (index >= QUEUE.size()) {
            QUEUE.clear();
            index = 0;
        }
    }
}
