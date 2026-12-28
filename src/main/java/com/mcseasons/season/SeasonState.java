package com.mcseasons.season;

import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.state.BlockState;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Persistent world data: season offset, weather memory and water-sim bookkeeping. */
public class SeasonState extends SavedData {
    public static final SavedData.Factory<SeasonState> FACTORY =
            new SavedData.Factory<>(SeasonState::new, SeasonState::load, null);

    public int dayOffset;
    public float waterBalance;
    public float daysSinceRain;
    public float windAngle;
    public float windStrength;
    public float storm;
    public float stormPeak = 0.8f;
    public int weatherTimer;
    /** Ticks of "dry thunderstorm" left: wind and lightning with no rain. */
    public int dryStormTicks;
    /** Ticks left on a manual /seasons wind override. */
    public int windOverrideTicks;

    /** Water blocks we added (floods, meltwater ponds). */
    public final LongOpenHashSet flooded = new LongOpenHashSet();
    /** Water blocks we removed in droughts, restored when it rains. */
    public final LongOpenHashSet dried = new LongOpenHashSet();
    /** Snowmelt pooled in hollows, valleys and on flooded river banks. */
    public final LongOpenHashSet runoff = new LongOpenHashSet();
    /** Temporary springs feeding snowmelt streams down slopes. */
    public final LongOpenHashSet streams = new LongOpenHashSet();

    /** Rot progress (0-1) of soaked wooden blocks. */
    public final Long2FloatOpenHashMap rot = new Long2FloatOpenHashMap();
    /** Built wood brushed with preservative: it never rots. */
    public final LongOpenHashSet treated = new LongOpenHashSet();
    /** Wood players placed: only this rots, so villages, shipwrecks and mineshafts last. */
    public final LongOpenHashSet placedWood = new LongOpenHashSet();
    private static final int MAX_PLACED_WOOD = 250_000;

    public void markPlacedWood(net.minecraft.core.BlockPos p) {
        if (placedWood.size() < MAX_PLACED_WOOD && placedWood.add(p.asLong())) setDirty();
    }
    /** Stone, dirt and other terrain blocks players placed: building material, not ground, for building stress. */
    public final LongOpenHashSet placedTerrain = new LongOpenHashSet();
    private static final int MAX_PLACED_TERRAIN = 250_000;

    public void markPlacedTerrain(net.minecraft.core.BlockPos p) {
        if (placedTerrain.size() < MAX_PLACED_TERRAIN && placedTerrain.add(p.asLong())) setDirty();
    }

    public void unmarkPlacedTerrain(net.minecraft.core.BlockPos p) {
        if (placedTerrain.remove(p.asLong())) setDirty();
    }
    /**
     * Water held in snow that has packed down, per column (x, 0, z), in layers of fresh snow:
     * settling squeezes the air out, not the water, so it melts out with the pack.
     */
    public final Long2FloatOpenHashMap packed = new Long2FloatOpenHashMap();
    /** Water table per 128x128 region (x>>7, 0, z>>7), 0..1 full. Regions never touched start at 0.7. */
    public final Long2FloatOpenHashMap groundwater = new Long2FloatOpenHashMap();
    { groundwater.defaultReturnValue(0.7f); }
    /** Hillside springs fed by the water table. */
    public final LongOpenHashSet springs = new LongOpenHashSet();
    /** Avalanche debris buried in snow, per column (x, 0, z): comes out when the snow melts. */
    public final Long2ObjectOpenHashMap<List<BlockState>> rubble = new Long2ObjectOpenHashMap<>();
    /** Flowers and saplings under the snow, per column (x, 0, z): they come back when it melts. */
    public final Long2ObjectOpenHashMap<BlockState> buriedPlants = new Long2ObjectOpenHashMap<>();

    public int runoffCount() { return runoff.size() + streams.size(); }

    public static SeasonState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "mcseasons");
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("dayOffset", dayOffset);
        tag.putFloat("waterBalance", waterBalance);
        tag.putFloat("daysSinceRain", daysSinceRain);
        tag.putFloat("windAngle", windAngle);
        tag.putFloat("windStrength", windStrength);
        tag.putFloat("storm", storm);
        tag.putFloat("stormPeak", stormPeak);
        tag.putInt("weatherTimer", weatherTimer);
        tag.putInt("dryStormTicks", dryStormTicks);
        tag.putLongArray("flooded", flooded.toLongArray());
        tag.putLongArray("dried", dried.toLongArray());
        tag.putLongArray("runoff", runoff.toLongArray());
        tag.putLongArray("streams", streams.toLongArray());
        long[] rk = new long[rot.size()];
        int[] rv = new int[rot.size()];
        int i = 0;
        for (var e : rot.long2FloatEntrySet()) {
            rk[i] = e.getLongKey();
            rv[i++] = Float.floatToIntBits(e.getFloatValue());
        }
        tag.putLongArray("rotPos", rk);
        tag.putLongArray("treated", treated.toLongArray());
        tag.putLongArray("placedWood", placedWood.toLongArray());
        tag.putLongArray("placedTerrain", placedTerrain.toLongArray());
        tag.putIntArray("rotVal", rv);
        long[] pk = new long[packed.size()];
        int[] pv = new int[packed.size()];
        i = 0;
        for (var e : packed.long2FloatEntrySet()) {
            pk[i] = e.getLongKey();
            pv[i++] = Float.floatToIntBits(e.getFloatValue());
        }
        tag.putLongArray("packedPos", pk);
        tag.putIntArray("packedVal", pv);
        long[] gk = new long[groundwater.size()];
        int[] gv = new int[groundwater.size()];
        i = 0;
        for (var e : groundwater.long2FloatEntrySet()) {
            gk[i] = e.getLongKey();
            gv[i++] = Float.floatToIntBits(e.getFloatValue());
        }
        tag.putLongArray("groundPos", gk);
        tag.putIntArray("groundVal", gv);
        tag.putLongArray("springs", springs.toLongArray());
        ListTag rl = new ListTag();
        for (var e : rubble.long2ObjectEntrySet()) {
            CompoundTag c = new CompoundTag();
            c.putLong("p", e.getLongKey());
            ListTag bl = new ListTag();
            for (BlockState b : e.getValue()) bl.add(NbtUtils.writeBlockState(b));
            c.put("b", bl);
            rl.add(c);
        }
        tag.put("rubble", rl);
        ListTag pl = new ListTag();
        for (var e : buriedPlants.long2ObjectEntrySet()) {
            CompoundTag c = NbtUtils.writeBlockState(e.getValue());
            c.putLong("mcseasonsPos", e.getLongKey());
            pl.add(c);
        }
        tag.put("buriedPlants", pl);
        return tag;
    }

    public static SeasonState load(CompoundTag tag, HolderLookup.Provider registries) {
        SeasonState s = new SeasonState();
        s.dayOffset = tag.getInt("dayOffset");
        s.waterBalance = tag.getFloat("waterBalance");
        s.daysSinceRain = tag.getFloat("daysSinceRain");
        s.windAngle = tag.getFloat("windAngle");
        s.windStrength = tag.getFloat("windStrength");
        s.storm = tag.getFloat("storm");
        s.stormPeak = tag.contains("stormPeak") ? tag.getFloat("stormPeak") : 0.8f;
        s.weatherTimer = tag.getInt("weatherTimer");
        s.dryStormTicks = tag.getInt("dryStormTicks");
        for (long l : tag.getLongArray("flooded")) s.flooded.add(l);
        for (long l : tag.getLongArray("dried")) s.dried.add(l);
        for (long l : tag.getLongArray("runoff")) s.runoff.add(l);
        for (long l : tag.getLongArray("streams")) s.streams.add(l);
        long[] rk = tag.getLongArray("rotPos");
        int[] rv = tag.getIntArray("rotVal");
        for (int i = 0; i < Math.min(rk.length, rv.length); i++) s.rot.put(rk[i], Float.intBitsToFloat(rv[i]));
        for (long l : tag.getLongArray("treated")) s.treated.add(l);
        for (long l : tag.getLongArray("placedWood")) s.placedWood.add(l);
        for (long l : tag.getLongArray("placedTerrain")) s.placedTerrain.add(l);
        long[] pk = tag.getLongArray("packedPos");
        int[] pv = tag.getIntArray("packedVal");
        for (int i = 0; i < Math.min(pk.length, pv.length); i++) s.packed.put(pk[i], Float.intBitsToFloat(pv[i]));
        long[] gk = tag.getLongArray("groundPos");
        int[] gv = tag.getIntArray("groundVal");
        for (int i = 0; i < Math.min(gk.length, gv.length); i++) s.groundwater.put(gk[i], Float.intBitsToFloat(gv[i]));
        for (long l : tag.getLongArray("springs")) s.springs.add(l);
        var blocks = BuiltInRegistries.BLOCK.asLookup();
        for (Tag t : tag.getList("rubble", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            List<BlockState> list = new ArrayList<>();
            for (Tag b : c.getList("b", Tag.TAG_COMPOUND)) list.add(NbtUtils.readBlockState(blocks, (CompoundTag) b));
            if (!list.isEmpty()) s.rubble.put(c.getLong("p"), list);
        }
        for (Tag t : tag.getList("buriedPlants", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            s.buriedPlants.put(c.getLong("mcseasonsPos"), NbtUtils.readBlockState(blocks, c));
        }
        return s;
    }
}
