package com.mcseasons.world;

import com.mcseasons.config.SeasonsConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;

/** What the weather does to mobs: blizzards freeze skeletons into strays, desert sun dries zombies into husks. */
public final class MobClimate {
    private MobClimate() {}

    /** Out in a blizzard, or in the open below the freezing temperature. */
    public static boolean freezing(LivingEntity e) {
        if (!SeasonsConfig.get().mobTemperature || !(e.level() instanceof ServerLevel level) || !e.canFreeze()) return false;
        BlockPos head = BlockPos.containing(e.getEyePosition());
        if (!level.canSeeSky(head)) return false;
        if (PlayerClimate.blizzardAt(level, head)) return true;
        return SeasonsConfig.get().temperature && Temperature.at(level, head) < SeasonsConfig.get().freezingTemperature;
    }

    /** Hot enough (shade temperature) that a zombie dries out instead of burning. */
    public static boolean hot(LivingEntity e) {
        return SeasonsConfig.get().mobTemperature && e.level() instanceof ServerLevel level
                && Temperature.ambient(level, e.blockPosition()) >= SeasonsConfig.get().huskTemperature;
    }

    /** Under the open sky on a dry day. */
    public static boolean inSun(LivingEntity e) {
        ServerLevel level = (ServerLevel) e.level();
        return level.isBrightOutside() && !level.isRainingAt(e.blockPosition()) && level.canSeeSky(BlockPos.containing(e.getEyePosition()));
    }
}
