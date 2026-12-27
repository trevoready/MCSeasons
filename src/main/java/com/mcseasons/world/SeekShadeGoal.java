package com.mcseasons.world;

import com.mcseasons.config.SeasonsConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Around noon on a hot day, grazing animals walk into the shade and stand there until the heat
 * of the day passes, so on a summer afternoon the whole herd is under the one tree.
 */
public class SeekShadeGoal extends Goal {
    private final PathfinderMob mob;
    private final double speed;
    private Vec3 target;

    public SeekShadeGoal(PathfinderMob mob, double speed) {
        this.mob = mob;
        this.speed = speed;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    private boolean hotMidday() {
        if (!SeasonsConfig.get().animalsSeekShade || !SeasonsConfig.get().temperature) return false;
        if (!(mob.level() instanceof ServerLevel level) || level.isRaining()) return false;
        long t = Math.floorMod(level.getOverworldClockTime(), 24000L); // 6000 = noon
        if (t < 4500 || t > 9500) return false;
        return Temperature.ambient(level, mob.blockPosition()) >= SeasonsConfig.get().shadeTemperature;
    }

    private boolean shaded(BlockPos p) {
        return !mob.level().canSeeSky(p);
    }

    @Override
    public boolean canUse() {
        if (mob.getRandom().nextInt(reducedTickDelay(40)) != 0 || !hotMidday()) return false;
        target = null;
        if (shaded(mob.blockPosition())) return true; // already in the shade: stay put
        for (int i = 0; i < 12; i++) {
            Vec3 p = LandRandomPos.getPos(mob, 14, 4);
            if (p != null && shaded(BlockPos.containing(p))) {
                target = p;
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean canContinueToUse() {
        if (!hotMidday()) return false;
        return target == null ? shaded(mob.blockPosition()) : !mob.getNavigation().isDone();
    }

    @Override
    public void start() {
        if (target != null) mob.getNavigation().moveTo(target.x, target.y, target.z, speed);
        else mob.getNavigation().stop();
    }

    @Override
    public void stop() {
        target = null;
    }
}
