package com.mcseasons.world;

import com.mcseasons.SeasonTags;
import com.mcseasons.config.SeasonsConfig;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;

/**
 * Heat that moves. Two parts work together:
 * <ul>
 * <li><b>Rooms</b> ({@link ThermalRoom}): the air of an enclosed space is one zone. Fires,
 *     furnaces and torches heat it, walls, roof and openings let the heat out, and the warm air
 *     layers up under the ceiling.</li>
 * <li><b>The field</b>: heat conducting through solid blocks, each by its material. Copper
 *     carries it a long way, stone a little, wood and wool hardly at all. The field reads the
 *     room air on one side of a wall and the outdoor air on the other, so a roof over a warm room
 *     warms up and melts its snow from below, and stone beside lava gets hot.</li>
 * </ul>
 * All of it is an excess over the outdoor air ({@link Temperature#ambient}), so the day, the
 * weather and the seasons change the outdoors without the field having to move. Nothing is
 * saved: sources are found again near players after a restart.
 */
public final class Thermal {
    private Thermal() {}

    static final Direction[] DIRS = Direction.values();
    static final long NONE = Long.MIN_VALUE;
    /** Conductance of the still air film on an indoor surface, and of the wind outdoors. */
    static final float H_IN = 0.5f, H_OUT = 2f;
    /** Conductance of an opening to the outside (draught through a door, window hole or chimney). */
    static final float U_OPEN = 3f;
    /** Over-relaxation: settles the field in fewer updates. */
    private static final float OMEGA = 1.2f;
    /** Cells enter the field above this excess and leave below the lower one. */
    private static final float ENTER = 1f, LEAVE = 0.5f;
    private static final float REQUEUE = 0.2f;
    /** Rooms are worked out again this often (ticks), so they follow the walls warming up. */
    private static final int ROOM_REFRESH = 100;
    private static final int ROOM_BUILDS_PER_TICK = 2;
    /** Sections around each player searched for heat sources: this many chunks out, sections up and down. */
    private static final int SCAN_RADIUS = 4, SCAN_VERTICAL = 2, SECTIONS_PER_TICK = 6;
    /** Beyond this (blocks) from every player the field and rooms are forgotten. */
    private static final int KEEP_DISTANCE = 160;

    /**
     * A hot block: the temperature it holds the blocks touching it at (excess, C), how well it
     * passes that on, and how much it heats a room it stands in.
     */
    public record Source(float pin, float k, float power) {}

    private static final Source LAVA = new Source(300f, 20f, 800f);
    private static final Source FIRE = new Source(150f, 5f, 400f);
    private static final Source CAMPFIRE = new Source(150f, 5f, 600f);
    private static final Source MAGMA = new Source(100f, 2f, 150f);
    private static final Source FURNACE = new Source(60f, 2f, 300f);
    private static final Source LANTERN = new Source(20f, 1f, 20f);
    private static final Source TORCH = new Source(25f, 1f, 15f);
    private static final Source JACK = new Source(15f, 1f, 10f);
    private static final Source[] CANDLES = {
            new Source(10f, 1f, 5f), new Source(12f, 1f, 10f), new Source(14f, 1f, 15f), new Source(16f, 1f, 20f)};

    private static final Long2FloatOpenHashMap FIELD = new Long2FloatOpenHashMap();
    private static final LongArrayFIFOQueue QUEUE = new LongArrayFIFOQueue();
    private static final LongOpenHashSet QUEUED = new LongOpenHashSet();
    private static final Long2ObjectOpenHashMap<ThermalRoom> ROOM_OF = new Long2ObjectOpenHashMap<>();
    private static final List<ThermalRoom> ROOMS = new ArrayList<>();
    private static final LongArrayFIFOQueue ROOM_QUEUE = new LongArrayFIFOQueue();
    private static final LongOpenHashSet ROOM_REQUESTED = new LongOpenHashSet();
    /** Cells that turned out not to be in a room (open air, caves): not tried again for a while. */
    private static final LongOpenHashSet NOT_ROOM = new LongOpenHashSet();
    private static final LongOpenHashSet SCANNED = new LongOpenHashSet();
    /** Lava that has just arrived: the sand round it turns to glass at these times. */
    private static final Long2LongOpenHashMap GLASS = new Long2LongOpenHashMap();
    private static long scanCursor;

    public static void clear() {
        FIELD.clear();
        QUEUE.clear();
        QUEUED.clear();
        ROOM_OF.clear();
        ROOMS.clear();
        ROOM_QUEUE.clear();
        ROOM_REQUESTED.clear();
        NOT_ROOM.clear();
        SCANNED.clear();
        GLASS.clear();
    }

    private static boolean enabled(Level level) {
        return SeasonsConfig.get().temperature && level.dimension() == Level.OVERWORLD;
    }

    // ---------------------------------------------------------------- materials

    /** The heat source this block is, or null. Unlit furnaces, campfires and candles are cold. */
    public static Source source(BlockState s) {
        if (!s.is(SeasonTags.HEAT_SOURCES)) return null;
        if (s.hasProperty(BlockStateProperties.LIT) && !s.getValue(BlockStateProperties.LIT)) return null;
        if (s.is(Blocks.LAVA)) return LAVA;
        if (s.is(BlockTags.FIRE)) return FIRE;
        if (s.is(BlockTags.CAMPFIRES)) return CAMPFIRE;
        if (s.is(Blocks.MAGMA_BLOCK)) return MAGMA;
        if (s.getBlock() instanceof AbstractFurnaceBlock) return FURNACE;
        if (s.is(Blocks.LANTERN) || s.is(Blocks.SOUL_LANTERN)) return LANTERN;
        if (s.is(Blocks.JACK_O_LANTERN)) return JACK;
        if (s.getBlock() instanceof CandleBlock) return CANDLES[Math.max(0, Math.min(3, s.getValue(CandleBlock.CANDLES) - 1))];
        return TORCH;
    }

    /**
     * How well a block conducts heat (roughly W/mK). Copper (the {@code conducts_heat} tag)
     * carries heat a long way, wool and wood keep it in, stone is in between.
     */
    public static float conductivity(BlockState s) {
        if (s.is(SeasonTags.CONDUCTS_HEAT)) return 400f;
        if (s.is(Blocks.GOLD_BLOCK)) return 300f;
        if (s.is(Blocks.IRON_BLOCK) || s.is(Blocks.IRON_BARS) || s.is(Blocks.IRON_DOOR) || s.is(Blocks.IRON_TRAPDOOR)) return 80f;
        if (s.is(BlockTags.WOOL) || s.is(BlockTags.WOOL_CARPETS)) return 0.05f;
        if (s.is(BlockTags.LOGS) || s.is(SeasonTags.SNOW_WEAK) || s.is(BlockTags.WOODEN_DOORS)
                || s.is(BlockTags.WOODEN_FENCES) || s.is(SeasonTags.ROTS)) return 0.15f;
        if (SnowColumn.isSnow(s) || s.is(Blocks.POWDER_SNOW)) return 0.2f;
        if (s.is(BlockTags.ICE)) return 2f;
        if (s.getFluidState().is(FluidTags.WATER)) return 3f; // water moves, so it carries heat well
        if (s.is(BlockTags.IMPERMEABLE)) return 1f; // glass
        if (s.is(BlockTags.LEAVES)) return 0.3f;
        if (s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY)
                || s.is(Blocks.FARMLAND) || s.is(Blocks.MUD)) return 0.5f;
        return 1.2f; // stone, brick and the rest
    }

    /** Conductance from the middle of a block of conductivity k through an air film of h. */
    static float film(float k, float h) {
        return 1f / (0.5f / k + 1f / h);
    }

    private static float between(float k1, float k2) {
        return 1f / (0.5f / k1 + 0.5f / k2);
    }

    /** Air can move through it: open space, torches, plants, open doors. Water can't. */
    static boolean passable(Level level, BlockPos pos, BlockState s) {
        if (!s.getFluidState().isEmpty()) return false;
        if (s.getBlock() instanceof DoorBlock || s.getBlock() instanceof TrapDoorBlock || s.getBlock() instanceof FenceGateBlock) {
            return s.getValue(BlockStateProperties.OPEN);
        }
        return s.getCollisionShape(level, pos).isEmpty();
    }

    /** Open to the sky (glass counts as a roof, unlike for sky light). */
    static boolean outdoor(Level level, BlockPos pos) {
        return pos.getY() >= level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ());
    }

    /** How far up from a room's air a chimney flue is looked for. */
    private static final int FLUE_SEARCH = 16;

    /** Widest chimney (blocks across) that still counts as a flue rather than an open sky. */
    private static final int FLUE_WIDTH = 2;

    /**
     * Air walled in all round within a small enough space: the inside of a flue (up to 2x2),
     * or a hole that size through a roof.
     */
    static boolean flue(Level level, BlockPos pos) {
        int max = FLUE_WIDTH * FLUE_WIDTH;
        long[] found = new long[max];
        int count = 0, head = 0;
        found[count++] = pos.asLong();
        int minX = pos.getX(), maxX = minX, minZ = pos.getZ(), maxZ = minZ;
        BlockPos.MutableBlockPos c = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        while (head < count) {
            c.set(found[head++]);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                n.setWithOffset(c, d);
                long nk = n.asLong();
                boolean seen = false;
                for (int i = 0; i < count; i++) if (found[i] == nk) { seen = true; break; }
                if (seen) continue;
                if (!level.hasChunk(n.getX() >> 4, n.getZ() >> 4)) return false;
                if (!passable(level, n, level.getBlockState(n))) continue;
                if (count == max) return false; // too much open air at this height
                minX = Math.min(minX, n.getX()); maxX = Math.max(maxX, n.getX());
                minZ = Math.min(minZ, n.getZ()); maxZ = Math.max(maxZ, n.getZ());
                if (maxX - minX >= FLUE_WIDTH || maxZ - minZ >= FLUE_WIDTH) return false;
                found[count++] = nk;
            }
        }
        return true;
    }

    /**
     * Open to the sky only through a chimney or a hole in the roof: the air under it is still
     * the room's (only the flue itself is the way out). Expects air that {@link #outdoor} is.
     */
    static boolean underFlue(Level level, BlockPos pos) {
        if (flue(level, pos)) return false;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos().set(pos);
        for (int i = 0; i < FLUE_SEARCH; i++) {
            m.move(Direction.UP);
            if (!passable(level, m, level.getBlockState(m))) return false;
            if (flue(level, m)) return true;
        }
        return false;
    }

    /** Air that can be part of a room: under a roof, or under a chimney through one. */
    static boolean sheltered(Level level, BlockPos pos) {
        return !outdoor(level, pos) || underFlue(level, pos);
    }

    static float fieldAt(long key) {
        return FIELD.get(key);
    }

    // ---------------------------------------------------------------- queries

    /** How much warmer than the outdoor air a spot is (C): a hot block, a room's air, or conducted heat. */
    public static float excess(ServerLevel level, BlockPos pos) {
        if (!enabled(level)) return 0f;
        BlockState s = level.getBlockState(pos);
        Source src = source(s);
        if (src != null) return src.pin();
        ThermalRoom room = ROOM_OF.get(pos.asLong());
        if (room != null) return room.air(pos.getY()) + nearSources(level, pos);
        // Air that isn't a room (outdoors, a cave, a dugout open to the sky) still feels a fire beside it.
        if (passable(level, pos, s)) return FIELD.get(pos.asLong()) + nearSources(level, pos);
        return FIELD.get(pos.asLong());
    }

    /** Extra warmth right beside a fire or furnace, on top of the room's air. */
    private static float nearSources(ServerLevel level, BlockPos pos) {
        float out = 0f;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -3; dx <= 3; dx++) for (int dy = -3; dy <= 3; dy++) for (int dz = -3; dz <= 3; dz++) {
            float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d >= 4f) continue;
            Source s = source(level.getBlockState(m.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz)));
            if (s != null) out += s.pin() * 0.2f * (1f - d / 4f);
        }
        return out;
    }

    /**
     * Degrees above freezing at the bottom of this snow column from heat coming up through
     * the roof or ground (a warm room below, a copper path, lava nearby); 0 if none.
     */
    public static float warmthBelow(ServerLevel level, SnowColumn c, BlockPos air) {
        if (!enabled(level) || (FIELD.isEmpty() && ROOMS.isEmpty())) return 0f;
        float ex = FIELD.get(c.support().asLong());
        if (c.depth() > 0) ex = Math.max(ex, FIELD.get(BlockPos.asLong(c.x(), c.support().getY() + 1, c.z())));
        ex = Math.max(ex, roofOverRoom(level, c));
        if (ex <= LEAVE) return 0f;
        return Math.max(0f, Temperature.ambient(level, air) + ex);
    }

    /** How many solid blocks a roof can be for the room under it to be felt on top. */
    private static final int ROOF_DEPTH = 4;

    /**
     * Excess (C) at the top of a roof right over a heated room: the room's ceiling air, less what
     * the roof drops on the way through. Snow lying on the roof is a blanket, so the more of it
     * there is, the closer the roof's top gets to the room's warmth, until the bottom of the
     * snow is over freezing and melts. 0 if there's no heated room under this column.
     */
    private static float roofOverRoom(ServerLevel level, SnowColumn c) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos().set(c.support());
        float rRoof = 0f;
        for (int i = 0; i < ROOF_DEPTH; i++) {
            BlockState s = level.getBlockState(m);
            if (passable(level, m, s)) {
                ThermalRoom room = ROOM_OF.get(m.asLong());
                if (room == null || i == 0) return 0f;
                float ceiling = room.air(m.getY());
                if (ceiling <= 0f) return 0f;
                rRoof += 1f / H_IN;
                // Outward: through the snow (eight layers to a block) and its surface film.
                float rOut = c.depth() > 0 ? (c.depth() / 8f) / 0.2f + 1f / H_OUT : 1f / H_OUT;
                return ceiling * rOut / (rRoof + rOut);
            }
            if (source(s) != null) return 0f;
            rRoof += 1f / conductivity(s);
            m.move(Direction.DOWN);
        }
        return 0f;
    }

    /** Is there campfire smoke at this spot? */
    public static boolean smoky(ServerLevel level, BlockPos pos) {
        ThermalRoom room = ROOM_OF.get(pos.asLong());
        return room != null && room.smoky(pos.getY());
    }

    /** A line for /seasons temperature: what kind of place this is, thermally. */
    public static String describe(ServerLevel level, BlockPos pos) {
        ThermalRoom room = ROOM_OF.get(pos.asLong());
        if (room != null) {
            return String.format(java.util.Locale.ROOT, "In a room of %d blocks: heat in %.0f, average %+.1f C over outside, this height x%.2f%s",
                    room.cells.size(), room.power, room.mean, room.layer(pos.getY()),
                    room.campfires > 0 ? String.format(java.util.Locale.ROOT, ", smoke %.0f of %d", room.smoke, room.smokeOrder.length) : "");
        }
        return !sheltered(level, pos) ? "Outdoors" : "Indoors, unheated";
    }

    public static String stats() {
        return "Heat field: " + FIELD.size() + " blocks (" + QUEUE.size() + " settling), " + ROOMS.size() + " heated rooms";
    }

    // ---------------------------------------------------------------- the field

    private static void enqueue(long key) {
        if (QUEUED.add(key)) QUEUE.enqueue(key);
    }

    private static void requestRoom(long cell) {
        ThermalRoom r = ROOM_OF.get(cell);
        if (r != null) {
            r.dirty = true;
            return;
        }
        if (NOT_ROOM.contains(cell)) return;
        if (ROOM_REQUESTED.add(cell)) ROOM_QUEUE.enqueue(cell);
    }

    /** A heat source here: let the blocks and the room around it know. */
    private static void seedSource(ServerLevel level, BlockPos pos) {
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        for (Direction d : DIRS) {
            n.setWithOffset(pos, d);
            if (!level.hasChunk(n.getX() >> 4, n.getZ() >> 4)) continue;
            BlockState s = level.getBlockState(n);
            if (passable(level, n, s)) {
                if (sheltered(level, n)) requestRoom(n.asLong());
            } else if (source(s) == null) {
                enqueue(n.asLong());
            }
        }
        if (passable(level, pos, level.getBlockState(pos)) && sheltered(level, pos)) requestRoom(pos.asLong()); // a torch in a room
    }

    private static void update(ServerLevel level, long key, int cap) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos().set(key);
        if (!level.hasChunk(p.getX() >> 4, p.getZ() >> 4)) {
            FIELD.remove(key);
            return;
        }
        BlockState s = level.getBlockState(p);
        if (source(s) != null || passable(level, p, s)) {
            FIELD.remove(key);
            return;
        }
        float k = conductivity(s);
        float sum = 0f, den = 0f;
        long unroomed = NONE;
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        for (Direction d : DIRS) {
            n.setWithOffset(p, d);
            float g, t;
            if (!level.hasChunk(n.getX() >> 4, n.getZ() >> 4)) {
                g = between(k, 1.2f);
                t = 0f;
            } else {
                BlockState ns = level.getBlockState(n);
                long nk = n.asLong();
                Source src = source(ns);
                if (src != null) {
                    g = between(k, src.k());
                    t = src.pin();
                } else if (passable(level, n, ns)) {
                    ThermalRoom r = ROOM_OF.get(nk);
                    if (r != null) {
                        g = film(k, H_IN);
                        t = r.air(n.getY());
                    } else if (outdoor(level, n)) {
                        g = film(k, H_OUT);
                        t = 0f;
                    } else {
                        g = film(k, H_IN);
                        t = 0f;
                        unroomed = nk;
                    }
                } else {
                    g = between(k, conductivity(ns));
                    t = FIELD.get(nk);
                }
            }
            sum += g * t;
            den += g;
        }
        boolean had = FIELD.containsKey(key);
        float old = FIELD.get(key);
        float nv = old + OMEGA * (sum / den - old);
        if (Math.abs(nv) < (had ? LEAVE : ENTER) || (!had && FIELD.size() >= cap)) {
            nv = 0f;
            if (had) FIELD.remove(key);
        } else {
            FIELD.put(key, nv);
        }
        if (Math.abs(nv - old) > REQUEUE) {
            for (Direction d : DIRS) {
                n.setWithOffset(p, d);
                if (!level.hasChunk(n.getX() >> 4, n.getZ() >> 4)) continue;
                BlockState ns = level.getBlockState(n);
                if (!passable(level, n, ns) && source(ns) == null) enqueue(n.asLong());
            }
        }
        // A hot wall next to indoor air that isn't a room yet: that air is a room now.
        if (unroomed != NONE && nv > 3f) requestRoom(unroomed);
    }

    // ---------------------------------------------------------------- rooms

    private static void removeRoom(ThermalRoom room) {
        for (long c : room.cells) {
            if (ROOM_OF.get(c) == room) ROOM_OF.remove(c);
        }
        ROOMS.remove(room);
    }

    /** Works out the room at {@code seed} again (or for the first time) and puts it in place. */
    private static void solveRoom(ServerLevel level, long seed, ThermalRoom old, long time) {
        ThermalRoom room = ThermalRoom.build(level, seed, NOT_ROOM);
        if (room == null && old != null) {
            // The anchor may be gone (a block placed there): try the rest of the old room.
            for (long c : old.cells) {
                if (c == seed) continue;
                room = ThermalRoom.build(level, c, NOT_ROOM);
                if (room != null) break;
            }
        }
        if (old != null) removeRoom(old);
        if (room == null) return;
        // Whatever rooms this space now joins up with are part of it.
        for (long c : room.cells) {
            ThermalRoom other = ROOM_OF.get(c);
            if (other != null) {
                room.smoke = Math.max(room.smoke, other.smoke);
                removeRoom(other);
            }
        }
        if (old != null) room.smoke = Math.max(room.smoke, old.smoke);
        room.smoke = Math.min(room.smoke, room.smokeOrder.length);
        boolean keep = room.power > 0 || Math.abs(room.mean) > LEAVE || room.smoke > 0;
        float before = old == null ? 0f : old.mean;
        if (keep) {
            room.solved = time;
            ROOMS.add(room);
            for (long c : room.cells) ROOM_OF.put(c, room);
        } else {
            NOT_ROOM.addAll(room.cells); // a cold room: nothing to keep track of
        }
        if (Math.abs(room.mean - before) > 0.3f || old == null) {
            for (int i = 0; i < room.walls.size(); i++) enqueue(room.walls.getLong(i));
        }
    }

    // ---------------------------------------------------------------- finding sources

    /** Searches a few sections around the players for heat sources each tick. */
    private static void discover(ServerLevel level) {
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) return;
        int side = SCAN_RADIUS * 2 + 1, tall = SCAN_VERTICAL * 2 + 1, per = side * side * tall;
        int budget = SECTIONS_PER_TICK;
        for (int attempt = 0; attempt < 256 && budget > 0; attempt++) {
            long idx = scanCursor++;
            ServerPlayer p = players.get((int) ((idx / per) % players.size()));
            int i = (int) (idx % per);
            int dy = i % tall - SCAN_VERTICAL;
            i /= tall;
            int dx = i % side - SCAN_RADIUS, dz = i / side - SCAN_RADIUS;
            SectionPos home = SectionPos.of(p.blockPosition());
            int sx = home.x() + dx, sy = home.y() + dy, sz = home.z() + dz;
            if (!level.hasChunk(sx, sz)) continue;
            long key = SectionPos.asLong(sx, sy, sz);
            if (!SCANNED.add(key)) continue;
            budget--;
            scanSection(level, sx, sy, sz);
        }
    }

    private static void scanSection(ServerLevel level, int sx, int sy, int sz) {
        LevelChunk chunk = level.getChunk(sx, sz);
        int index = chunk.getSectionIndexFromSectionY(sy);
        if (index < 0 || index >= chunk.getSections().length) return;
        LevelChunkSection section = chunk.getSection(index);
        if (section.hasOnlyAir() || !section.maybeHas(s -> s.is(SeasonTags.HEAT_SOURCES))) return;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            if (source(section.getBlockState(x, y, z)) == null) continue;
            seedSource(level, m.set(SectionPos.sectionToBlockCoord(sx) + x, SectionPos.sectionToBlockCoord(sy) + y,
                    SectionPos.sectionToBlockCoord(sz) + z));
        }
    }

    /** Every block change in the overworld (from LevelChunkMixin). */
    public static void onBlockChanged(ServerLevel level, BlockPos pos, BlockState old, BlockState now) {
        if (!enabled(level) || !level.getServer().isSameThread()) return;
        SeasonsConfig cfg = SeasonsConfig.get();
        long key = pos.asLong();
        if (cfg.lavaGlass && now.is(Blocks.LAVA) && !old.is(Blocks.LAVA)) {
            GLASS.put(key, level.getGameTime() + 20 + level.getRandom().nextInt(60));
        }
        Source was = source(old), is = source(now);
        boolean touched = was != is || FIELD.containsKey(key);
        ThermalRoom here = ROOM_OF.get(key);
        if (here != null) {
            here.dirty = true;
            touched = true;
        }
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        for (Direction d : DIRS) {
            long nk = n.setWithOffset(pos, d).asLong();
            if (FIELD.containsKey(nk)) touched = true;
            ThermalRoom r = ROOM_OF.get(nk);
            if (r != null) {
                r.dirty = true;
                touched = true;
            }
        }
        if (!touched) return;
        enqueue(key);
        for (Direction d : DIRS) enqueue(n.setWithOffset(pos, d).asLong());
        if (is != null) seedSource(level, pos);
        // Something opened or closed: the air beside it may be a different room now.
        if (passable(level, pos, now) && sheltered(level, pos)) {
            NOT_ROOM.remove(key);
            if (here == null && (is != null || was != null)) requestRoom(key);
        }
    }

    /** Lava's random tick: sand touching it fuses to glass. */
    public static void lavaTick(ServerLevel level, BlockPos pos, RandomSource r) {
        if (!SeasonsConfig.get().lavaGlass) return;
        Direction d = DIRS[r.nextInt(DIRS.length)];
        BlockPos q = pos.relative(d);
        if (level.getBlockState(q).is(BlockTags.SAND)) level.setBlockAndUpdate(q, Blocks.GLASS.defaultBlockState());
    }

    private static void glassAround(ServerLevel level, BlockPos pos) {
        if (!level.getBlockState(pos).is(Blocks.LAVA)) return;
        for (Direction d : DIRS) {
            BlockPos q = pos.relative(d);
            if (level.getBlockState(q).is(BlockTags.SAND)) level.setBlockAndUpdate(q, Blocks.GLASS.defaultBlockState());
        }
    }

    // ---------------------------------------------------------------- tick

    public static void tick(ServerLevel level) {
        SeasonsConfig cfg = SeasonsConfig.get();
        if (!cfg.temperature) {
            if (!FIELD.isEmpty() || !ROOMS.isEmpty() || !SCANNED.isEmpty()) clear();
            return;
        }
        long time = level.getGameTime();
        if (!GLASS.isEmpty()) {
            // Collect first: an entry can't be read once removed, and turning sand to glass can
            // queue more (block changes come back here), which would break a live iterator.
            it.unimi.dsi.fastutil.longs.LongArrayList due = new it.unimi.dsi.fastutil.longs.LongArrayList();
            for (var e : GLASS.long2LongEntrySet()) if (e.getLongValue() <= time) due.add(e.getLongKey());
            for (int i = 0; i < due.size(); i++) {
                long key = due.getLong(i);
                GLASS.remove(key);
                if (level.hasChunk(BlockPos.getX(key) >> 4, BlockPos.getZ(key) >> 4)) glassAround(level, BlockPos.of(key));
            }
        }
        discover(level);

        int builds = ROOM_BUILDS_PER_TICK;
        while (builds > 0 && !ROOM_QUEUE.isEmpty()) {
            long seed = ROOM_QUEUE.dequeueLong();
            ROOM_REQUESTED.remove(seed);
            if (ROOM_OF.containsKey(seed) || NOT_ROOM.contains(seed)) continue;
            solveRoom(level, seed, null, time);
            builds--;
        }
        if (builds > 0) {
            for (ThermalRoom room : List.copyOf(ROOMS)) {
                if (builds <= 0) break;
                if (!ROOMS.contains(room) || !(room.dirty || time - room.solved > ROOM_REFRESH)) continue;
                solveRoom(level, room.anchor, room, time);
                builds--;
            }
        }

        int budget = cfg.heatCellsPerTick, cap = cfg.maxHeatCells;
        while (budget-- > 0 && !QUEUE.isEmpty()) {
            long key = QUEUE.dequeueLong();
            QUEUED.remove(key);
            update(level, key, cap);
        }

        if (time % 20 == 0) smokeTick(level, cfg);
        if (time % 10 == 5 && cfg.smoke) smokeParticles(level);
        if (time % 200 == 0) prune(level);
        if (time % 1200 == 0) NOT_ROOM.clear();
    }

    /** Once a second: smoke builds up in rooms with a campfire and clears out of the rest. */
    private static void smokeTick(ServerLevel level, SeasonsConfig cfg) {
        for (ThermalRoom room : ROOMS) {
            if (!cfg.smoke) room.smoke = 0;
            else if (room.campfires > 0) room.smoke = Math.min(room.smokeOrder.length, room.smoke + 1.5f * room.campfires);
            else room.smoke = Math.max(0f, room.smoke - 3f);
        }
    }

    private static void smokeParticles(ServerLevel level) {
        RandomSource r = level.getRandom();
        for (ThermalRoom room : ROOMS) {
            int filled = Math.min(room.smokeOrder.length, (int) room.smoke);
            if (filled <= 0) continue;
            BlockPos a = BlockPos.of(room.anchor);
            if (level.getNearestPlayer(a.getX(), a.getY(), a.getZ(), 48, false) == null) continue;
            int n = Math.min(filled, 3 + filled / 8);
            for (int i = 0; i < n; i++) {
                long c = room.smokeOrder[r.nextInt(filled)];
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                        BlockPos.getX(c) + r.nextDouble(), BlockPos.getY(c) + r.nextDouble() * 0.8, BlockPos.getZ(c) + r.nextDouble(),
                        0, (r.nextDouble() - 0.5) * 0.01, 0.002, (r.nextDouble() - 0.5) * 0.01, 1.0);
            }
        }
    }

    /** Forgets everything far from all players. */
    private static void prune(ServerLevel level) {
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) {
            clear();
            return;
        }
        long keep = (long) KEEP_DISTANCE * KEEP_DISTANCE;
        java.util.function.LongPredicate far = k -> {
            int x = BlockPos.getX(k), z = BlockPos.getZ(k);
            for (ServerPlayer p : players) {
                long dx = x - p.getBlockX(), dz = z - p.getBlockZ();
                if (dx * dx + dz * dz <= keep) return false;
            }
            return true;
        };
        FIELD.keySet().removeIf(far::test);
        for (ThermalRoom room : List.copyOf(ROOMS)) {
            if (far.test(room.anchor)) removeRoom(room);
        }
        int chunks = KEEP_DISTANCE / 16;
        SCANNED.removeIf(k -> {
            int sx = SectionPos.x(k), sz = SectionPos.z(k);
            for (ServerPlayer p : players) {
                if (Math.abs(sx - (p.getBlockX() >> 4)) <= chunks && Math.abs(sz - (p.getBlockZ() >> 4)) <= chunks) return false;
            }
            return true;
        });
    }
}
