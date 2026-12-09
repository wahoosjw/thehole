package com.opvi.theholekeepsgettingbigger;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * The state of The Hole, saved with the overworld in {@code data/thehole/hole.dat}.
 */
public class TheHole extends SavedData {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** Ticks to wait after one expansion finishes before starting the next (200 ticks = 10 seconds). */
    public static int EXPAND_INTERVAL_TICKS = 200;
    public static final int INITIAL_RADIUS = 5;
    /** How far above the surface the hole's shaft is kept clear. */
    public static final int CLEAR_HEIGHT_ABOVE = 500;
    /** The hole opens up to this many blocks away from the player (or world spawn) in X and Z. */
    private static final int SPAWN_SPREAD = 10;
    private static final long TICKS_PER_DAY = 24000L;
    /**
     * Update clients only. Skipping neighbour updates keeps sand, gravel and water from cascading
     * into the hole, and is much faster when removing thousands of blocks.
     */
    private static final int SET_BLOCK_FLAGS = Block.UPDATE_CLIENTS;

    public static final Codec<TheHole> CODEC = CompoundTag.CODEC.xmap(TheHole::fromTag, TheHole::toTag);
    public static final SavedDataType<TheHole> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath(TheHoleKeepsGettingBigger.MODID, "hole"), TheHole::new, CODEC);

    /** Blocks waiting to be removed, oldest first. A set, so duplicate checks are O(1). */
    public final Set<BlockPos> blocksToRemove = new LinkedHashSet<>();
    public boolean holeGenerated = false;
    public int holeX = 0;
    public int holeY = 0;
    public int holeZ = 0;
    public int holeLevel = 0;
    public int holeDepth = 0;
    public int holeRadiusX = 0;
    public int holeRadiusZ = 0;
    public int rateX = 1;
    public int rateY = 1;
    public int rateZ = 1;
    public boolean needsShaftClear = false;
    /** Ticks since the last expansion finished. Saved, so a restart doesn't reset the timer. */
    public int tickCounter = 0;
    /** How many queued blocks to remove each tick. Set at each expansion so the queue drains in about one interval. */
    public int blocksPerTick = 1;
    /** The last overworld day number seen, used to notice each new day. -1 until the first tick. */
    public long lastSeenDay = -1;

    // Hole growth handlers by level
    private static final Map<Integer, BiConsumer<ServerLevel, BlockPos>> LEVEL_HANDLERS = new HashMap<>();
    static {
        LEVEL_HANDLERS.put(1, (level, pos) -> {
            // Example: deeper pit
            for (int y = 0; y < 3; y++) {
                level.setBlock(pos.below(y), Blocks.AIR.defaultBlockState(), SET_BLOCK_FLAGS);
            }
        });

        LEVEL_HANDLERS.put(2, (level, pos) -> {
            // Example: place obsidian floor
            for (int x = -2; x <= 2; x++) {
                for (int z = -2; z <= 2; z++) {
                    level.setBlock(pos.offset(x, -5, z), Blocks.OBSIDIAN.defaultBlockState(), SET_BLOCK_FLAGS);
                }
            }
        });
    }

    public static TheHole get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    /** Runs once per overworld tick. */
    public void tick(ServerLevel level) {
        checkForNewDay(level);
        if (!holeGenerated) return;

        if (!blocksToRemove.isEmpty()) {
            removeQueuedBlocks(level);
        } else if (needsShaftClear) {
            clearShaft(level);
            needsShaftClear = false;
            tickCounter = 0;
        } else if (++tickCounter >= EXPAND_INTERVAL_TICKS) {
            expandHole(level);
            tickCounter = 0;
        }
        setDirty();
    }

    /** Opens the hole at the first dawn after the mod is running. */
    private void checkForNewDay(ServerLevel level) {
        long day = level.getOverworldClockTime() / TICKS_PER_DAY;
        boolean newDay = lastSeenDay >= 0 && day > lastSeenDay;
        if (day != lastSeenDay) {
            lastSeenDay = day;
            setDirty();
        }
        if (newDay && !holeGenerated) {
            BlockPos origin = level.players().isEmpty()
                ? level.getRespawnData().pos()
                : level.players().get(0).blockPosition();
            LOGGER.info("A new day has dawned. The Hole opens...");
            generateHole(level, origin.getX(), origin.getZ());
        }
    }

    public boolean levelUpHole(ServerLevel level) {
        BiConsumer<ServerLevel, BlockPos> handler = LEVEL_HANDLERS.get(this.holeLevel + 1);
        if (handler == null) {
            LOGGER.info("Hole level {} does not exist.", this.holeLevel + 1);
            return false;
        }
        this.holeLevel++;
        handler.accept(level, center());
        setDirty();
        LOGGER.info("Hole leveled up to {}", this.holeLevel);
        return true;
    }

    public BlockPos center() {
        return new BlockPos(holeX, holeY, holeZ);
    }

    /** Returns the Y of the ground at (x, z), ignoring water, trees, and plants growing on top of it. */
    public static int findSurfaceY(ServerLevel level, int x, int z) {
        int topY = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = topY; y >= level.getMinY(); y--) {
            pos.set(x, y, z);
            if (isGround(level, pos, level.getBlockState(pos))) {
                return y;
            }
        }
        return level.getMinY();
    }

    private static boolean isGround(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.isAir() || state.getFluidState().is(FluidTags.WATER)) return false; // also kelp and seagrass
        if (state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES) || state.is(Blocks.BAMBOO)) return false;
        if (state.is(Blocks.BROWN_MUSHROOM_BLOCK) || state.is(Blocks.RED_MUSHROOM_BLOCK) || state.is(Blocks.MUSHROOM_STEM)) return false;
        // Things you can walk through: grass, flowers, sugar cane, saplings, coral fans...
        return !state.getCollisionShape(level, pos).isEmpty();
    }

    /** Opens the hole on the ground near (originX, originZ). */
    public void generateHole(ServerLevel level, int originX, int originZ) {
        int x = originX + level.getRandom().nextInt(SPAWN_SPREAD * 2 + 1) - SPAWN_SPREAD;
        int z = originZ + level.getRandom().nextInt(SPAWN_SPREAD * 2 + 1) - SPAWN_SPREAD;
        generateHoleAt(level, new BlockPos(x, findSurfaceY(level, x, z), z));
    }

    /** Opens the hole with its surface centre at {@code center}. */
    public void generateHoleAt(ServerLevel level, BlockPos center) {
        if (holeGenerated) {
            LOGGER.info("The hole has already been generated.");
            return;
        }
        holeX = center.getX();
        holeY = center.getY();
        holeZ = center.getZ();
        holeRadiusX = INITIAL_RADIUS;
        holeRadiusZ = INITIAL_RADIUS;
        holeDepth = INITIAL_RADIUS;
        LOGGER.info("Generating hole at {}, {}, {}", holeX, holeY, holeZ);

        // Carve the initial pit and the shaft above it right away.
        carve(level);

        holeGenerated = true;
        needsShaftClear = false;
        tickCounter = 0;
        setDirty();
        runLevelHandler(level, center);
    }

    /**
     * Sweeps the whole hole again after an expansion, catching anything that ended up inside it
     * (blocks placed by players, falling blocks, and so on).
     */
    public void clearShaft(ServerLevel level) {
        carve(level);
    }

    /** Removes every removable block inside the hole's current outline, from its floor to the top of the shaft. */
    private void carve(ServerLevel level) {
        int bottomY = Math.max(level.getMinY(), holeY - holeDepth);
        int topY = Math.min(level.getMaxY(), holeY + CLEAR_HEIGHT_ABOVE);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -holeRadiusX; dx <= holeRadiusX; dx++) {
            for (int dz = -holeRadiusZ; dz <= holeRadiusZ; dz++) {
                if (!isInside(dx, dz, holeRadiusX, holeRadiusZ)) continue;
                for (int y = bottomY; y <= topY; y++) {
                    pos.set(holeX + dx, y, holeZ + dz);
                    if (isRemovable(level, pos)) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), SET_BLOCK_FLAGS);
                    }
                }
            }
        }
    }

    /** Grows the hole by one step and queues the newly swallowed blocks for gradual removal. */
    public void expandHole(ServerLevel level) {
        LOGGER.info("Expanding hole...");
        int prevRadiusX = holeRadiusX;
        int prevRadiusZ = holeRadiusZ;
        int prevDepth = holeDepth;
        holeRadiusX += rateX;
        holeRadiusZ += rateZ;
        holeDepth += rateY;

        int newFloorY = holeY - holeDepth;
        int oldFloorY = holeY - prevDepth;
        int topY = Math.min(level.getMaxY(), holeY + CLEAR_HEIGHT_ABOVE);

        // Columns that are inside the hole now but weren't before.
        List<int[]> newRing = new ArrayList<>();
        for (int dx = -holeRadiusX; dx <= holeRadiusX; dx++) {
            for (int dz = -holeRadiusZ; dz <= holeRadiusZ; dz++) {
                if (isInside(dx, dz, holeRadiusX, holeRadiusZ) && !isInside(dx, dz, prevRadiusX, prevRadiusZ)) {
                    newRing.add(new int[] {dx, dz});
                }
            }
        }

        // 1. The new floor, across the whole hole (removed first).
        for (int dx = -holeRadiusX; dx <= holeRadiusX; dx++) {
            for (int dz = -holeRadiusZ; dz <= holeRadiusZ; dz++) {
                if (!isInside(dx, dz, holeRadiusX, holeRadiusZ)) continue;
                for (int y = oldFloorY - 1; y >= newFloorY; y--) {
                    queueIfRemovable(level, holeX + dx, y, holeZ + dz);
                }
            }
        }
        // 2. The new ring of wall, from the surface down to the old floor.
        for (int[] column : newRing) {
            for (int y = holeY; y >= oldFloorY; y--) {
                queueIfRemovable(level, holeX + column[0], y, holeZ + column[1]);
            }
        }
        // 3. The new ring above the surface, one layer at a time from the bottom up.
        for (int y = holeY + 1; y <= topY; y++) {
            for (int[] column : newRing) {
                queueIfRemovable(level, holeX + column[0], y, holeZ + column[1]);
            }
        }

        blocksPerTick = Math.max(1, (blocksToRemove.size() + EXPAND_INTERVAL_TICKS - 1) / EXPAND_INTERVAL_TICKS);
        needsShaftClear = true;
        setDirty();
    }

    /** Removes up to {@link #blocksPerTick} queued blocks. */
    public void removeQueuedBlocks(ServerLevel level) {
        Iterator<BlockPos> it = blocksToRemove.iterator();
        for (int i = 0; i < blocksPerTick && it.hasNext(); i++) {
            BlockPos pos = it.next();
            it.remove();
            if (isRemovable(level, pos)) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), SET_BLOCK_FLAGS);
            }
        }
        setDirty();
    }

    private void queueIfRemovable(ServerLevel level, int x, int y, int z) {
        if (y < level.getMinY() || y > level.getMaxY()) return;
        BlockPos pos = new BlockPos(x, y, z);
        if (isRemovable(level, pos)) {
            blocksToRemove.add(pos);
        }
    }

    /** Air is already gone, and unbreakable blocks (bedrock, end portal frames...) are left alone. */
    private static boolean isRemovable(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return !state.isAir() && state.getDestroySpeed(level, pos) >= 0;
    }

    /** Whether the column at offset (dx, dz) from the centre is inside an ellipse with radii (rx, rz). */
    private static boolean isInside(int dx, int dz, int rx, int rz) {
        if (rx <= 0 || rz <= 0) return false;
        return (dx * dx) / (double) (rx * rx) + (dz * dz) / (double) (rz * rz) <= 1.0;
    }

    public void runLevelHandler(ServerLevel level, BlockPos center) {
        BiConsumer<ServerLevel, BlockPos> handler = LEVEL_HANDLERS.get(holeLevel);
        if (handler != null) {
            handler.accept(level, center);
        }
    }

    private static TheHole fromTag(CompoundTag tag) {
        TheHole data = new TheHole();
        data.holeGenerated = tag.getBooleanOr("HoleGenerated", false);
        data.holeX = tag.getIntOr("holeX", 0);
        data.holeY = tag.getIntOr("holeY", 0);
        data.holeZ = tag.getIntOr("holeZ", 0);
        data.holeLevel = tag.getIntOr("holeLevel", 0);
        data.needsShaftClear = tag.getBooleanOr("needsShaftClear", false);
        data.tickCounter = tag.getIntOr("tickCounter", 0);
        data.blocksPerTick = tag.getIntOr("blocksPerTick", 1);
        data.lastSeenDay = tag.getLongOr("lastSeenDay", -1L);
        data.holeRadiusX = tag.getIntOr("holeRadiusX", 0);
        data.holeRadiusZ = tag.getIntOr("holeRadiusZ", 0);
        data.holeDepth = tag.getIntOr("holeDepth", 0);
        data.rateX = tag.getIntOr("rateX", 1);
        data.rateY = tag.getIntOr("rateY", 1);
        data.rateZ = tag.getIntOr("rateZ", 1);
        // Positions are packed into longs: far smaller on disk than one compound tag per block.
        for (long packed : tag.getLongArray("blocksToRemove").orElse(new long[0])) {
            data.blocksToRemove.add(BlockPos.of(packed));
        }
        return data;
    }

    private CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("HoleGenerated", holeGenerated);
        tag.putInt("holeX", holeX);
        tag.putInt("holeY", holeY);
        tag.putInt("holeZ", holeZ);
        tag.putInt("holeLevel", holeLevel);
        tag.putBoolean("needsShaftClear", needsShaftClear);
        tag.putInt("tickCounter", tickCounter);
        tag.putInt("blocksPerTick", blocksPerTick);
        tag.putLong("lastSeenDay", lastSeenDay);
        tag.putInt("holeRadiusX", holeRadiusX);
        tag.putInt("holeRadiusZ", holeRadiusZ);
        tag.putInt("holeDepth", holeDepth);
        tag.putInt("rateX", rateX);
        tag.putInt("rateY", rateY);
        tag.putInt("rateZ", rateZ);
        tag.putLongArray("blocksToRemove", blocksToRemove.stream().mapToLong(BlockPos::asLong).toArray());
        return tag;
    }
}
