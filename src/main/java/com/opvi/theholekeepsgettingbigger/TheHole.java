package com.opvi.theholekeepsgettingbigger;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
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
    /**
     * The shaft sweep's budget per tick, in 16x16x16 chunk sections that hold blocks (up to 4,096
     * block checks each). Sections that are all air, or in chunks that aren't loaded, cost almost
     * nothing and are skipped, up to {@link #SWEEP_SKIPS_PER_TICK} of them a tick.
     */
    private static final int SWEEP_SECTIONS_PER_TICK = 8;
    private static final int SWEEP_SKIPS_PER_TICK = 1024;

    /** Phases of the scan after an expansion; see {@link #scanStep}. */
    public static final int SCAN_NONE = 0;
    public static final int SCAN_FLOOR = 1;
    public static final int SCAN_WALL = 2;
    public static final int SCAN_SKY = 3;
    /** The expansion scan's budget per tick, in blocks checked. Not final, so tests can make scans take longer. */
    public static int SCAN_CHECKS_PER_TICK = 32768;
    /** How many chunks the expansion scan asks to have loaded each tick. */
    private static final int CHUNK_REQUESTS_PER_TICK = 8;

    /**
     * Keeps a chunk the hole needs loaded until 1,200 ticks (1 minute) after it loaded or the hole last
     * asked for it. It loads the chunk without ticking it (no mobs or crops), and isn't saved with the world.
     */
    public static final DeferredRegister<TicketType> TICKET_TYPES =
        DeferredRegister.create(Registries.TICKET_TYPE, TheHoleKeepsGettingBigger.MODID);
    public static final DeferredHolder<TicketType, TicketType> DIG_TICKET =
        TICKET_TYPES.register("dig", () -> new TicketType(1200L, TicketType.FLAG_LOADING));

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
    /**
     * Progress of the shaft sweep that runs after each expansion: the index of the next chunk
     * section to check, or -1 when no sweep is running. See {@link #sweepStep}.
     */
    public int sweepCursor = -1;
    /** Which phase of the expansion scan is running ({@link #SCAN_NONE} when none is), and how far it has got. */
    public int scanPhase = SCAN_NONE;
    public int scanCursor = 0;
    /** The hole's size before the expansion being scanned. */
    public int scanFromRadiusX = 0;
    public int scanFromRadiusZ = 0;
    public int scanFromDepth = 0;
    /** {@link #newRing()} worked out once per expansion. Not saved: it's rebuilt when needed. */
    private int @Nullable [] ringCache;
    private long ringCacheKey;
    /** How far {@link #requestChunks} has got. Not saved: after a restart it starts over, which only re-asks for loaded chunks. */
    private int chunkRequestCursor = 0;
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

        if (scanPhase != SCAN_NONE) {
            scanStep(level);
        } else if (!blocksToRemove.isEmpty()) {
            removeQueuedBlocks(level);
        } else {
            // The sweep runs during the wait before the next expansion, so it doesn't slow the hole down.
            if (sweepCursor >= 0) {
                sweepStep(level);
            }
            if (++tickCounter >= EXPAND_INTERVAL_TICKS && sweepCursor < 0) {
                expandHole(level);
                tickCounter = 0;
            }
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
        sweepCursor = -1;
        scanPhase = SCAN_NONE;
        tickCounter = 0;
        setDirty();
        runLevelHandler(level, center);
    }

    /**
     * Removes every removable block inside the hole's current outline, from its floor to the top of
     * the shaft, all at once. Only for the small initial pit: for a big hole this takes far too long
     * for one tick, so expansions use the gradual {@link #sweepStep} instead.
     */
    void carve(ServerLevel level) {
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

    /**
     * Grows the hole by one step. The blocks it swallows are found by a scan spread over the next few
     * ticks ({@link #scanStep}), then removed gradually from {@link #blocksToRemove}.
     */
    public void expandHole(ServerLevel level) {
        LOGGER.info("Expanding hole...");
        scanFromRadiusX = holeRadiusX;
        scanFromRadiusZ = holeRadiusZ;
        scanFromDepth = holeDepth;
        holeRadiusX += rateX;
        holeRadiusZ += rateZ;
        holeDepth += rateY;
        scanPhase = SCAN_FLOOR;
        scanCursor = 0;
        chunkRequestCursor = 0;
        setDirty();
    }

    /**
     * Does one tick's share of the expansion scan, queueing up to {@link #SCAN_CHECKS_PER_TICK} blocks'
     * worth of checks. The scan runs in three phases, which set the order the blocks are removed in:
     * <ol>
     *   <li>{@link #SCAN_FLOOR}: the new floor layer, across the whole hole.</li>
     *   <li>{@link #SCAN_WALL}: the new ring of wall, from the surface down to the old floor.</li>
     *   <li>{@link #SCAN_SKY}: the new ring above the surface, one layer at a time from the bottom up.</li>
     * </ol>
     * When it reaches a chunk that isn't loaded yet it stops for the tick and waits, rather than
     * loading the chunk on the spot (which can take tens of milliseconds per chunk). Meanwhile
     * {@link #requestChunks} asks for the chunks it will need, a few per tick.
     */
    public void scanStep(ServerLevel level) {
        int newFloorY = holeY - holeDepth;
        int oldFloorY = holeY - scanFromDepth;
        int topY = Math.min(level.getMaxY(), holeY + CLEAR_HEIGHT_ABOVE);
        // Once the floor reaches the bottom of the world there's no floor left to dig.
        boolean hasFloor = oldFloorY - 1 >= Math.max(newFloorY, level.getMinY());
        requestChunks(level, hasFloor);
        int budget = SCAN_CHECKS_PER_TICK;
        while (budget > 0 && scanPhase != SCAN_NONE) {
            if (scanPhase == SCAN_FLOOR) {
                int depthZ = 2 * holeRadiusZ + 1;
                if (!hasFloor || scanCursor >= (2 * holeRadiusX + 1) * depthZ) {
                    scanPhase = SCAN_WALL;
                    scanCursor = 0;
                    continue;
                }
                int dx = scanCursor / depthZ - holeRadiusX;
                int dz = scanCursor % depthZ - holeRadiusZ;
                budget--;
                if (isInside(dx, dz, holeRadiusX, holeRadiusZ)) {
                    LevelChunk chunk = loadedChunk(level, holeX + dx, holeZ + dz);
                    if (chunk == null) break;
                    budget -= queueColumn(level, chunk, holeX + dx, holeZ + dz, oldFloorY - 1, newFloorY);
                }
                scanCursor++;
            } else {
                int[] ring = newRing();
                int columns = ring.length / 2;
                boolean wall = scanPhase == SCAN_WALL;
                int steps = wall ? columns : columns * Math.max(0, topY - holeY);
                if (scanCursor >= steps) {
                    if (wall) {
                        scanPhase = SCAN_SKY;
                        scanCursor = 0;
                    } else {
                        finishScan();
                    }
                    continue;
                }
                int column = scanCursor % columns;
                int x = holeX + ring[column * 2];
                int z = holeZ + ring[column * 2 + 1];
                LevelChunk chunk = loadedChunk(level, x, z);
                if (chunk == null) break;
                if (wall) {
                    budget -= queueColumn(level, chunk, x, z, holeY, oldFloorY);
                } else {
                    int y = holeY + 1 + scanCursor / columns;
                    budget -= queueColumn(level, chunk, x, z, y, y);
                }
                scanCursor++;
            }
        }
        setDirty();
    }

    private void finishScan() {
        scanPhase = SCAN_NONE;
        scanCursor = 0;
        blocksPerTick = Math.max(1, (blocksToRemove.size() + EXPAND_INTERVAL_TICKS - 1) / EXPAND_INTERVAL_TICKS);
        sweepCursor = 0; // starts once the queue has drained
    }

    /**
     * Queues the removable blocks in one column, from fromY down to toY (both included).
     * Returns how many blocks it checked, at least 1.
     */
    private int queueColumn(ServerLevel level, LevelChunk chunk, int x, int z, int fromY, int toY) {
        fromY = Math.min(fromY, level.getMaxY());
        toY = Math.max(toY, level.getMinY());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = fromY; y >= toY; y--) {
            pos.set(x, y, z);
            BlockState state = chunk.getBlockState(pos);
            if (!state.isAir() && state.getDestroySpeed(level, pos) >= 0) {
                blocksToRemove.add(pos.immutable());
            }
        }
        return Math.max(1, fromY - toY + 1);
    }

    /** The columns inside the hole now that weren't before the current expansion, as (dx, dz) pairs. */
    private int[] newRing() {
        if (ringCache == null || ringCacheKey != ringKey()) {
            int[] ring = new int[64];
            int size = 0;
            for (int dx = -holeRadiusX; dx <= holeRadiusX; dx++) {
                for (int dz = -holeRadiusZ; dz <= holeRadiusZ; dz++) {
                    if (isInside(dx, dz, holeRadiusX, holeRadiusZ) && !isInside(dx, dz, scanFromRadiusX, scanFromRadiusZ)) {
                        if (size + 2 > ring.length) ring = Arrays.copyOf(ring, ring.length * 2);
                        ring[size++] = dx;
                        ring[size++] = dz;
                    }
                }
            }
            ringCache = Arrays.copyOf(ring, size);
            ringCacheKey = ringKey();
        }
        return ringCache;
    }

    /** The four sizes {@link #newRing()} depends on, packed 16 bits each. */
    private long ringKey() {
        return ((long) (holeRadiusX & 0xFFFF) << 48) | ((long) (holeRadiusZ & 0xFFFF) << 32)
            | ((long) (scanFromRadiusX & 0xFFFF) << 16) | (scanFromRadiusZ & 0xFFFF);
    }

    /**
     * Returns the chunk at block (x, z) if it is loaded. Otherwise asks for it to be loaded in the
     * background and returns null, so the caller can wait for it instead of loading it on the spot.
     */
    private static @Nullable LevelChunk loadedChunk(ServerLevel level, int x, int z) {
        int chunkX = SectionPos.blockToSectionCoord(x);
        int chunkZ = SectionPos.blockToSectionCoord(z);
        LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        if (chunk == null) {
            level.getChunkSource().addTicketWithRadius(DIG_TICKET.get(), new ChunkPos(chunkX, chunkZ), 0);
        }
        return chunk;
    }

    /**
     * Asks for up to {@link #CHUNK_REQUESTS_PER_TICK} more of the chunks this expansion's scan needs to
     * be loaded in the background, in the order the scan reaches them, so it rarely has to wait.
     * Asking for them all at once would make many chunks finish loading in the same tick, which is
     * its own lag spike. With a floor to dig the scan needs every chunk the hole covers; without one,
     * only the chunks the new ring passes through.
     */
    private void requestChunks(ServerLevel level, boolean hasFloor) {
        int minChunkX = SectionPos.blockToSectionCoord(holeX - holeRadiusX);
        int minChunkZ = SectionPos.blockToSectionCoord(holeZ - holeRadiusZ);
        int chunksZ = SectionPos.blockToSectionCoord(holeZ + holeRadiusZ) - minChunkZ + 1;
        int total = (SectionPos.blockToSectionCoord(holeX + holeRadiusX) - minChunkX + 1) * chunksZ;
        int requested = 0;
        for (int looked = 0; chunkRequestCursor < total && requested < CHUNK_REQUESTS_PER_TICK && looked < 4096; looked++) {
            int chunkX = minChunkX + chunkRequestCursor / chunksZ;
            int chunkZ = minChunkZ + chunkRequestCursor % chunksZ;
            chunkRequestCursor++;
            if (!scanNeedsChunk(chunkX, chunkZ, hasFloor)) continue;
            if (level.getChunkSource().getChunkNow(chunkX, chunkZ) == null) {
                requested++;
            }
            // Also refreshes the ticket of a chunk that is already loaded, so it stays loaded until the
            // queue reaches it.
            level.getChunkSource().addTicketWithRadius(DIG_TICKET.get(), new ChunkPos(chunkX, chunkZ), 0);
        }
    }

    private boolean scanNeedsChunk(int chunkX, int chunkZ, boolean hasFloor) {
        int minX = SectionPos.sectionToBlockCoord(chunkX) - holeX;
        int minZ = SectionPos.sectionToBlockCoord(chunkZ) - holeZ;
        // The chunk's column closest to the centre decides whether the hole reaches into it...
        if (!isInside(Math.clamp(0, minX, minX + 15), Math.clamp(0, minZ, minZ + 15), holeRadiusX, holeRadiusZ)) return false;
        if (hasFloor) return true;
        // ...and its farthest corner whether it reaches past the hole's old edge, into the new ring.
        int farX = Math.abs(minX) > Math.abs(minX + 15) ? minX : minX + 15;
        int farZ = Math.abs(minZ) > Math.abs(minZ + 15) ? minZ : minZ + 15;
        return !isInside(farX, farZ, scanFromRadiusX, scanFromRadiusZ);
    }

    /**
     * Does one tick's share of the shaft sweep, which goes over the whole hole after each expansion
     * and removes anything that ended up inside it (blocks placed by players, falling sand, and so on).
     * <p>
     * It walks the chunk sections overlapping the hole, one chunk column at a time from the floor up,
     * and stops for the tick after {@link #SWEEP_SECTIONS_PER_TICK} sections that hold blocks.
     * Sections that are all air (most of a dug-out hole) and chunks that aren't loaded are skipped.
     * Nothing can change in an unloaded chunk, and the expansion queue loads the ones it needs.
     * Sets {@link #sweepCursor} to -1 when the sweep is done.
     */
    public void sweepStep(ServerLevel level) {
        int bottomY = Math.max(level.getMinY(), holeY - holeDepth);
        int topY = Math.min(level.getMaxY(), holeY + CLEAR_HEIGHT_ABOVE);
        int minChunkX = SectionPos.blockToSectionCoord(holeX - holeRadiusX);
        int minChunkZ = SectionPos.blockToSectionCoord(holeZ - holeRadiusZ);
        int chunksX = SectionPos.blockToSectionCoord(holeX + holeRadiusX) - minChunkX + 1;
        int chunksZ = SectionPos.blockToSectionCoord(holeZ + holeRadiusZ) - minChunkZ + 1;
        int minSectionY = SectionPos.blockToSectionCoord(bottomY);
        int sectionsY = SectionPos.blockToSectionCoord(topY) - minSectionY + 1;
        int total = chunksX * chunksZ * sectionsY;

        int scanned = 0;
        int skipped = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (sweepCursor >= 0 && sweepCursor < total
                && scanned < SWEEP_SECTIONS_PER_TICK && skipped < SWEEP_SKIPS_PER_TICK) {
            int chunkIndex = sweepCursor / sectionsY;
            int sectionY = minSectionY + sweepCursor % sectionsY;
            int chunkX = minChunkX + chunkIndex % chunksX;
            int chunkZ = minChunkZ + chunkIndex / chunksX;
            sweepCursor++;

            LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
            if (chunk == null) {
                // Skip the rest of this chunk column in one go.
                sweepCursor = (chunkIndex + 1) * sectionsY;
                skipped++;
                continue;
            }
            LevelChunkSection section = chunk.getSection(level.getSectionIndexFromSectionY(sectionY));
            if (section.hasOnlyAir()) {
                skipped++;
                continue;
            }
            scanned++;
            sweepSection(level, section, chunkX, sectionY, chunkZ, bottomY, topY, pos);
        }
        if (sweepCursor >= total) {
            sweepCursor = -1;
        }
        setDirty();
    }

    /** Removes the removable blocks of one chunk section that are inside the hole and between bottomY and topY. */
    private void sweepSection(ServerLevel level, LevelChunkSection section, int chunkX, int sectionY, int chunkZ,
                              int bottomY, int topY, BlockPos.MutableBlockPos pos) {
        int baseX = SectionPos.sectionToBlockCoord(chunkX);
        int baseY = SectionPos.sectionToBlockCoord(sectionY);
        int baseZ = SectionPos.sectionToBlockCoord(chunkZ);
        int fromY = Math.max(bottomY, baseY) - baseY;
        int toY = Math.min(topY, baseY + 15) - baseY;
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                if (!isInside(baseX + lx - holeX, baseZ + lz - holeZ, holeRadiusX, holeRadiusZ)) continue;
                for (int ly = fromY; ly <= toY; ly++) {
                    BlockState state = section.getBlockState(lx, ly, lz);
                    if (state.isAir()) continue;
                    pos.set(baseX + lx, baseY + ly, baseZ + lz);
                    if (state.getDestroySpeed(level, pos) >= 0) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), SET_BLOCK_FLAGS);
                    }
                }
            }
        }
    }

    /** Removes up to {@link #blocksPerTick} queued blocks, waiting for any chunk that isn't loaded. */
    public void removeQueuedBlocks(ServerLevel level) {
        Iterator<BlockPos> it = blocksToRemove.iterator();
        for (int i = 0; i < blocksPerTick && it.hasNext(); i++) {
            BlockPos pos = it.next();
            LevelChunk chunk = loadedChunk(level, pos.getX(), pos.getZ());
            if (chunk == null) break;
            it.remove();
            BlockState state = chunk.getBlockState(pos);
            if (!state.isAir() && state.getDestroySpeed(level, pos) >= 0) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), SET_BLOCK_FLAGS);
            }
        }
        setDirty();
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
        // Saves from before the gradual sweep stored a needsShaftClear flag instead of a cursor.
        data.sweepCursor = tag.getIntOr("sweepCursor", tag.getBooleanOr("needsShaftClear", false) ? 0 : -1);
        data.scanPhase = tag.getIntOr("scanPhase", SCAN_NONE);
        data.scanCursor = tag.getIntOr("scanCursor", 0);
        data.scanFromRadiusX = tag.getIntOr("scanFromRadiusX", 0);
        data.scanFromRadiusZ = tag.getIntOr("scanFromRadiusZ", 0);
        data.scanFromDepth = tag.getIntOr("scanFromDepth", 0);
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
        tag.putInt("sweepCursor", sweepCursor);
        tag.putInt("scanPhase", scanPhase);
        tag.putInt("scanCursor", scanCursor);
        tag.putInt("scanFromRadiusX", scanFromRadiusX);
        tag.putInt("scanFromRadiusZ", scanFromRadiusZ);
        tag.putInt("scanFromDepth", scanFromDepth);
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
