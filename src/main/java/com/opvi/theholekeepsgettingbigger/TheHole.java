package com.opvi.theholekeepsgettingbigger;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.opvi.theholekeepsgettingbigger.HoleConfig.Settings;
import com.opvi.theholekeepsgettingbigger.content.ModTriggers;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * The state of The Hole, saved with the overworld in {@code data/thehole/hole.dat}.
 * <p>
 * The hole runs a cycle: it waits {@link Settings#expandIntervalTicks()}, grows by one step
 * ({@link #expandHole}), scans for the blocks it swallowed ({@link #scanStep}), removes them a few at a
 * time ({@link #removeQueuedBlocks}), then sweeps the whole hole for stragglers ({@link #sweepStep})
 * while it waits for the next step. Each of those spreads its work over many ticks.
 * <p>
 * It stops growing at each {@link HoleStage} until the story moves on. Past the config's
 * fully dug radius it only digs chunks that are loaded, and digs out each other chunk inside it as
 * that chunk loads ({@link #catchUpStep}).
 */
public class TheHole extends SavedData {
    private static final Logger LOGGER = LogUtils.getLogger();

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
    private static final int SET_BLOCK_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /**
     * The sweep's budget per tick, in 16x16x16 chunk sections that hold blocks (up to 4,096 block checks
     * each). Sections that are all air, or in chunks that aren't loaded, cost almost nothing and are
     * skipped, up to {@link #SECTION_SKIPS_PER_TICK} of them a tick.
     */
    private static final int SWEEP_SECTIONS_PER_TICK = 8;
    private static final int SECTION_SKIPS_PER_TICK = 1024;
    /**
     * The catch-up's budget per tick, in time: the chunks it digs out are often solid rock, about a
     * millisecond per section, so a count of sections can't bound it. It finishes the section it is on,
     * so a tick can run over by about one section.
     */
    private static final long CATCH_UP_NANOS_PER_TICK = 2_000_000L;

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

    /** Advancement trigger events ({@code thehole:hole_event}) fired for every player in the Overworld. */
    public static final String EVENT_STOPPED = "hole_stopped";
    public static final String EVENT_RESUMED = "hole_resumed";

    public static final Codec<TheHole> CODEC = CompoundTag.CODEC.xmap(TheHole::fromTag, TheHole::toTag);
    public static final SavedDataType<TheHole> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath(TheHoleKeepsGettingBigger.MODID, "hole"), TheHole::new, CODEC);

    /** Blocks waiting to be removed, oldest first. A set, so duplicate checks are O(1). */
    public final Set<BlockPos> blocksToRemove = new LinkedHashSet<>();
    public boolean holeGenerated = false;
    public int holeX = 0;
    public int holeY = 0;
    public int holeZ = 0;
    public int holeDepth = 0;
    public int holeRadiusX = 0;
    public int holeRadiusZ = 0;
    public int rateX = 1;
    public int rateY = 1;
    public int rateZ = 1;
    /** Story flags set in this world. See {@link #setFlag}. */
    public final Set<String> storyFlags = new TreeSet<>();
    /** The id of the stage the hole is waiting at, or "" while it isn't stopped. */
    public String stoppedAtStage = "";
    /** The radius of the stage the hole is waiting at, or -1 while it isn't stopped. */
    public int stoppedAtRadius = -1;
    /** How many ticks the hole has waited at its stage, for {@link HoleStage#resumeAfterTicks()}. */
    public int stoppedTicks = 0;
    /**
     * Ids of the stages the hole has grown past, or waited out. They never stop it again, even if a flag
     * they needed is cleared later.
     */
    public final Set<String> passedStages = new TreeSet<>();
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
    /**
     * Whether the current expansion is past the fully dug radius, so its scan, removal and sweep only
     * touch chunks that are loaded.
     */
    public boolean digLoadedOnly = false;
    /** Ticks since the last expansion finished. Saved, so a restart doesn't reset the timer. */
    public int tickCounter = 0;
    /** How many queued blocks to remove each tick. Set at each expansion so the queue drains in about one interval. */
    public int blocksPerTick = 1;
    /** The last overworld day number seen, used to notice each new day. -1 until the first tick. */
    public long lastSeenDay = -1;

    // Not saved: rebuilt when needed.
    /** {@link #newRing()} worked out once per expansion. */
    private int @Nullable [] ringCache;
    /** When {@link #digLoadedOnly}: the loaded chunks inside the hole when the expansion started, in X then Z order. */
    private long @Nullable [] scanChunks;
    private @Nullable LongOpenHashSet scanChunkSet;
    /** How far {@link #requestChunks} has got. After a restart it starts over, which only re-asks for loaded chunks. */
    private int chunkRequestCursor = 0;
    /** Chunks inside the hole that loaded after it grew past them, waiting to be dug out. */
    private final Set<Long> catchUp = new LinkedHashSet<>();
    /** Which section of the first chunk in {@link #catchUp} to check next, counted from the hole's floor. */
    private int catchUpSection = 0;
    private final int[] sweepTops = new int[256];
    /** The rumble playing now, if any, and how many ticks into it. See {@link HoleEffects}. */
    private HoleEffects.@Nullable Kind effect;
    private int effectTick;
    private int floorRowDx = Integer.MIN_VALUE;
    private int floorRowHalfWidth;
    /**
     * Built blocks found inside the hole by the carve, sweep or catch-up, waiting for {@link HoleCollapse}
     * to check whether they're held up. Capped: any left out are found again by the next sweep.
     */
    private final Set<BlockPos> collapseCandidates = new LinkedHashSet<>();
    private static final int MAX_COLLAPSE_CANDIDATES = 65536;

    public static TheHole get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    /** Runs once per overworld tick. */
    public void tick(ServerLevel level) {
        Settings settings = HoleConfig.current();
        boolean enabled = HoleGameRules.holeEnabled(level);
        checkForNewDay(level, enabled);
        collectNewlyLoadedChunks(settings);
        if (!holeGenerated) return;

        if (effect != null && !HoleEffects.step(level, this, effect, effectTick++)) {
            effect = null;
        }
        if (!enabled) return; // frozen as it is until the game rule is turned back on
        if (!catchUp.isEmpty()) {
            catchUpStep(level);
        }
        if (scanPhase != SCAN_NONE) {
            scanStep(level);
        } else if (!blocksToRemove.isEmpty()) {
            removeQueuedBlocks(level);
        } else {
            // The sweep runs during the wait before the next expansion, so it doesn't slow the hole down.
            if (sweepCursor >= 0) {
                sweepStep(level);
            }
            int interval = intervalTicks(settings);
            if (tickCounter < interval) {
                tickCounter++;
            }
            if (tickCounter >= interval && sweepCursor < 0) {
                HoleStage stage = blockingStage(settings);
                if (stage == null) {
                    if (!stoppedAtStage.isEmpty()) {
                        leaveStage(level, settings);
                        LOGGER.info("The story has moved on: the hole is growing again");
                        fireEvent(level, EVENT_RESUMED);
                        startEffect(level, HoleEffects.Kind.RESUME);
                    }
                    expandHole(level);
                    tickCounter = 0;
                } else if (!stoppedAtStage.equals(stage.id().toString())) {
                    // Another stage at the same radius takes over without the hole moving: no rumble.
                    if (!stoppedAtStage.isEmpty()) leaveStage(level, settings);
                    stoppedAtStage = stage.id().toString();
                    stoppedAtRadius = stage.radius();
                    stoppedTicks = 0;
                    LOGGER.info("The hole stopped at radius {} for stage {}, waiting for story flags {}",
                        radius(), stage.id(), stage.missingFlags(storyFlags));
                    fireEvent(level, EVENT_STOPPED);
                    runFunction(level, stage, stage.onStop());
                } else if (stage.resumeAfterTicks().isPresent() && ++stoppedTicks >= stage.resumeAfterTicks().get()) {
                    LOGGER.info("The hole has waited out stage {}", stage.id());
                    passedStages.add(stage.id().toString());
                }
            }
        }
        setDirty();
    }

    /** Opens the hole at the first dawn after the mod is running. */
    private void checkForNewDay(ServerLevel level, boolean enabled) {
        long day = level.getOverworldClockTime() / TICKS_PER_DAY;
        boolean newDay = lastSeenDay >= 0 && day > lastSeenDay;
        if (day != lastSeenDay) {
            lastSeenDay = day;
            setDirty();
        }
        if (newDay && !holeGenerated && enabled) {
            BlockPos origin = level.players().isEmpty()
                ? level.getRespawnData().pos()
                : level.players().get(0).blockPosition();
            LOGGER.info("A new day has dawned. The Hole opens...");
            generateHole(level, origin.getX(), origin.getZ());
        }
    }

    public BlockPos center() {
        return new BlockPos(holeX, holeY, holeZ);
    }

    /** The hole's size, as stages measure it: the larger of its two radii. */
    public int radius() {
        return Math.max(holeRadiusX, holeRadiusZ);
    }

    // ---- Story flags and stages ----

    /** Sets a story flag. Returns false if it was already set. The hole carries on at its next tick if this was the last flag a stage needed. */
    public boolean setFlag(String flag) {
        boolean added = storyFlags.add(flag);
        if (added) {
            LOGGER.info("Story flag set: {}", flag);
            setDirty();
        }
        return added;
    }

    /** Clears a story flag. Returns false if it wasn't set. Stages the hole has already passed stay passed. */
    public boolean clearFlag(String flag) {
        boolean removed = storyFlags.remove(flag);
        if (removed) setDirty();
        return removed;
    }

    /** Whether a stage still holds the hole back: it hasn't been passed, and the story hasn't moved on far enough. */
    public boolean isWaitingFor(HoleStage stage) {
        return !passedStages.contains(stage.id().toString()) && !stage.flagsSet(storyFlags);
    }

    /** The stage the hole is held at now: the first one at or below its size that it's still waiting for. */
    public @Nullable HoleStage blockingStage(Settings settings) {
        for (HoleStage stage : settings.stages()) {
            if (stage.radius() <= radius() && isWaitingFor(stage)) return stage;
        }
        return null;
    }

    /** The next stage the hole will stop at, or null if there are none left that it would wait at. */
    public @Nullable HoleStage nextStage(Settings settings) {
        for (HoleStage stage : settings.stages()) {
            if (stage.radius() > radius() && isWaitingFor(stage)) return stage;
        }
        return null;
    }

    /**
     * The ticks between expansions: the {@link HoleStage#intervalTicks()} of the last stage passed that
     * sets one, otherwise the config's.
     */
    public int intervalTicks(Settings settings) {
        int interval = settings.expandIntervalTicks();
        for (HoleStage stage : settings.stages()) {
            if (stage.intervalTicks().isPresent() && passedStages.contains(stage.id().toString())) {
                interval = stage.intervalTicks().get();
            }
        }
        return interval;
    }

    /** Finishes waiting at {@link #stoppedAtStage}, running its on_resume function if it still exists. */
    private void leaveStage(ServerLevel level, Settings settings) {
        String id = stoppedAtStage;
        stoppedAtStage = "";
        stoppedAtRadius = -1;
        stoppedTicks = 0;
        for (HoleStage stage : settings.stages()) {
            if (stage.id().toString().equals(id)) runFunction(level, stage, stage.onResume());
        }
    }

    /**
     * Runs one of a stage's functions as the server would, at the centre of the hole's opening, so
     * {@code ~ ~ ~} and {@code @p} in it are relative to the hole.
     */
    private void runFunction(ServerLevel level, HoleStage stage, Optional<Identifier> function) {
        if (function.isEmpty()) return;
        MinecraftServer server = level.getServer();
        server.getFunctions().get(function.get()).ifPresentOrElse(
            found -> server.getFunctions().execute(found, server.createCommandSourceStack()
                .withLevel(level)
                .withPosition(Vec3.atBottomCenterOf(center()))
                .withPermission(LevelBasedPermissionSet.GAMEMASTER)
                .withSuppressedOutput()),
            () -> LOGGER.warn("Hole stage {} names function {}, which doesn't exist", stage.id(), function.get()));
    }

    /** Plays one of the hole's rumbles (sound, camera shake and particles) for the players near it. */
    public void startEffect(ServerLevel level, HoleEffects.Kind kind) {
        effect = kind;
        effectTick = 0;
        HoleEffects.start(level, this, kind);
    }

    private void fireEvent(ServerLevel level, String event) {
        for (ServerPlayer player : level.players()) {
            ModTriggers.HOLE_EVENT.get().trigger(player, event);
        }
    }

    // ---- Opening the hole ----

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
        stoppedAtStage = "";
        stoppedAtRadius = -1;
        stoppedTicks = 0;
        passedStages.clear();
        digLoadedOnly = false;
        catchUp.clear();
        tickCounter = 0;
        setDirty();
        startEffect(level, HoleEffects.Kind.OPEN);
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
                    if (isRemovable(level, pos) && !keepsForCollapse(pos, level.getBlockState(pos))) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), SET_BLOCK_FLAGS);
                    }
                }
            }
        }
        settleBuilds(level);
    }

    // ---- Expanding ----

    /**
     * Grows the hole by one step, no further than the next stage. The blocks it swallows are found by
     * a scan spread over the next few ticks ({@link #scanStep}), then removed gradually from
     * {@link #blocksToRemove}.
     */
    public void expandHole(ServerLevel level) {
        Settings settings = HoleConfig.current();
        // Every stage up to here has let the hole carry on, so it's passed for good.
        for (HoleStage stage : settings.stages()) {
            if (stage.radius() <= radius()) passedStages.add(stage.id().toString());
        }
        HoleStage next = nextStage(settings);
        int limit = next == null ? Integer.MAX_VALUE : next.radius();
        scanFromRadiusX = holeRadiusX;
        scanFromRadiusZ = holeRadiusZ;
        scanFromDepth = holeDepth;
        holeRadiusX = Math.max(holeRadiusX, Math.min(holeRadiusX + rateX, limit));
        holeRadiusZ = Math.max(holeRadiusZ, Math.min(holeRadiusZ + rateZ, limit));
        holeDepth += rateY;
        digLoadedOnly = radius() > settings.fullyDugRadius();
        LOGGER.info("Expanding hole to radius {}{}", radius(), digLoadedOnly ? " (digging loaded chunks only)" : "");
        scanPhase = SCAN_FLOOR;
        scanCursor = 0;
        chunkRequestCursor = 0;
        ringCache = null;
        scanChunks = null;
        scanChunkSet = null;
        floorRowDx = Integer.MIN_VALUE;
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
     * Up to the fully dug radius, when it reaches a chunk that isn't loaded yet it stops for the tick
     * and waits, rather than loading the chunk on the spot (which can take tens of milliseconds per
     * chunk), while {@link #requestChunks} asks for the chunks it will need, a few per tick. Past that
     * radius it only scans the chunks that were loaded when the expansion started, and skips any that
     * have unloaded since.
     */
    public void scanStep(ServerLevel level) {
        if (digLoadedOnly && scanChunks == null) {
            // First step of this expansion, or the first after a restart: start the scan over.
            buildScanChunks();
            scanPhase = SCAN_FLOOR;
            scanCursor = 0;
        }
        int newFloorY = holeY - holeDepth;
        int oldFloorY = holeY - scanFromDepth;
        int topY = Math.min(level.getMaxY(), holeY + CLEAR_HEIGHT_ABOVE);
        // Once the floor reaches the bottom of the world there's no floor left to dig.
        boolean hasFloor = oldFloorY - 1 >= Math.max(newFloorY, level.getMinY());
        if (!digLoadedOnly) {
            requestChunks(level, hasFloor);
        }
        int budget = SCAN_CHECKS_PER_TICK;
        while (budget > 0 && scanPhase != SCAN_NONE) {
            if (scanPhase == SCAN_FLOOR) {
                if (!hasFloor) {
                    scanPhase = SCAN_WALL;
                    scanCursor = 0;
                    continue;
                }
                int checked = digLoadedOnly
                    ? scanFloorInLoadedChunks(level, oldFloorY - 1, newFloorY)
                    : scanFloor(level, oldFloorY - 1, newFloorY);
                if (checked < 0) break; // waiting for a chunk to load
                budget -= checked;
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
                LevelChunk chunk = chunkToScan(level, x, z);
                if (chunk == null && !digLoadedOnly) break; // waiting for it to load
                if (chunk != null) {
                    budget -= wall
                        ? queueColumn(level, chunk, x, z, holeY, oldFloorY)
                        : queueColumn(level, chunk, x, z, holeY + 1 + scanCursor / columns, holeY + 1 + scanCursor / columns);
                } else {
                    budget--;
                }
                scanCursor++;
            }
        }
        setDirty();
    }

    /**
     * Scans the next column of the new floor, going across the whole hole in X then Z order. Returns
     * the blocks checked, or -1 to wait for a chunk to load.
     */
    private int scanFloor(ServerLevel level, int fromY, int toY) {
        int depthZ = 2 * holeRadiusZ + 1;
        if (scanCursor >= (2 * holeRadiusX + 1) * depthZ) {
            scanPhase = SCAN_WALL;
            scanCursor = 0;
            return 1;
        }
        int row = scanCursor / depthZ;
        int dx = row - holeRadiusX;
        int dz = scanCursor % depthZ - holeRadiusZ;
        if (dx != floorRowDx) {
            floorRowDx = dx;
            floorRowHalfWidth = halfWidth(dx, holeRadiusX, holeRadiusZ);
        }
        // Jump over the parts of the row outside the hole.
        if (dz < -floorRowHalfWidth) {
            scanCursor = row * depthZ + holeRadiusZ - floorRowHalfWidth;
            return 1;
        }
        if (dz > floorRowHalfWidth) {
            scanCursor = (row + 1) * depthZ;
            return 1;
        }
        LevelChunk chunk = chunkToScan(level, holeX + dx, holeZ + dz);
        if (chunk == null) return -1;
        scanCursor++;
        return queueColumn(level, chunk, holeX + dx, holeZ + dz, fromY, toY);
    }

    /** Like {@link #scanFloor}, but only over {@link #scanChunks}, one chunk at a time. Never waits. */
    private int scanFloorInLoadedChunks(ServerLevel level, int fromY, int toY) {
        long[] chunks = scanChunks;
        if (chunks == null || scanCursor >= chunks.length * 256) {
            scanPhase = SCAN_WALL;
            scanCursor = 0;
            return 1;
        }
        long chunkPos = chunks[scanCursor >> 8];
        int column = scanCursor & 255;
        LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(chunkPos), ChunkPos.getZ(chunkPos));
        if (chunk == null) {
            // Unloaded since the expansion started: it catches up when it loads again.
            scanCursor = ((scanCursor >> 8) + 1) << 8;
            return 1;
        }
        scanCursor++;
        int x = SectionPos.sectionToBlockCoord(ChunkPos.getX(chunkPos)) + (column >> 4);
        int z = SectionPos.sectionToBlockCoord(ChunkPos.getZ(chunkPos)) + (column & 15);
        if (!isInside(x - holeX, z - holeZ, holeRadiusX, holeRadiusZ)) return 1;
        return queueColumn(level, chunk, x, z, fromY, toY);
    }

    private void finishScan() {
        scanPhase = SCAN_NONE;
        scanCursor = 0;
        int interval = intervalTicks(HoleConfig.current());
        blocksPerTick = Math.max(1, (blocksToRemove.size() + interval - 1) / interval);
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
            // Built blocks are left for the sweep, which checks whether they're held up.
            if (!state.isAir() && state.getDestroySpeed(level, pos) >= 0 && !(collapsing() && HoleCollapse.isBuilt(state))) {
                blocksToRemove.add(pos.immutable());
            }
        }
        return Math.max(1, fromY - toY + 1);
    }

    /**
     * The columns inside the hole now that weren't before the current expansion, as (dx, dz) pairs in
     * X then Z order. When {@link #digLoadedOnly}, only the ones in {@link #scanChunks}.
     */
    private int[] newRing() {
        if (ringCache != null) return ringCache;
        int[] ring = new int[64];
        int size = 0;
        for (int dx = -holeRadiusX; dx <= holeRadiusX; dx++) {
            int outer = halfWidth(dx, holeRadiusX, holeRadiusZ);
            if (outer < 0) continue;
            int inner = halfWidth(dx, scanFromRadiusX, scanFromRadiusZ);
            // Inside the hole this row runs from -outer to outer; the old hole covered -inner to inner.
            for (int dz = -outer; dz <= outer; dz++) {
                if (inner >= 0 && dz == -inner) {
                    dz = inner; // skip the old hole's part of the row
                    continue;
                }
                if (digLoadedOnly && (scanChunkSet == null
                        || !scanChunkSet.contains(ChunkPos.pack(SectionPos.blockToSectionCoord(holeX + dx), SectionPos.blockToSectionCoord(holeZ + dz))))) {
                    continue;
                }
                if (size + 2 > ring.length) ring = Arrays.copyOf(ring, ring.length * 2);
                ring[size++] = dx;
                ring[size++] = dz;
            }
        }
        ringCache = Arrays.copyOf(ring, size);
        return ringCache;
    }

    /** The loaded chunks the hole reaches into, in X then Z order, as the scan and sweep go over them past the fully dug radius. */
    private void buildScanChunks() {
        long[] chunks = Arrays.stream(LoadedChunks.snapshot())
            .filter(pos -> reachesInto(ChunkPos.getX(pos), ChunkPos.getZ(pos)))
            .boxed()
            .sorted((a, b) -> {
                int byX = Integer.compare(ChunkPos.getX(a), ChunkPos.getX(b));
                return byX != 0 ? byX : Integer.compare(ChunkPos.getZ(a), ChunkPos.getZ(b));
            })
            .mapToLong(Long::longValue)
            .toArray();
        scanChunks = chunks;
        scanChunkSet = new LongOpenHashSet(chunks);
        ringCache = null;
    }

    /** Whether any column of the chunk is inside the hole's current outline. */
    private boolean reachesInto(int chunkX, int chunkZ) {
        int minX = SectionPos.sectionToBlockCoord(chunkX) - holeX;
        int minZ = SectionPos.sectionToBlockCoord(chunkZ) - holeZ;
        // The chunk's column closest to the centre decides it.
        return isInside(Math.clamp(0, minX, minX + 15), Math.clamp(0, minZ, minZ + 15), holeRadiusX, holeRadiusZ);
    }

    /**
     * Returns the chunk at block (x, z) if it is loaded. Otherwise, up to the fully dug radius, asks
     * for it to be loaded in the background, and returns null so the caller can wait for it instead
     * of loading it on the spot.
     */
    private @Nullable LevelChunk chunkToScan(ServerLevel level, int x, int z) {
        int chunkX = SectionPos.blockToSectionCoord(x);
        int chunkZ = SectionPos.blockToSectionCoord(z);
        LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        if (chunk == null && !digLoadedOnly) {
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
        if (!reachesInto(chunkX, chunkZ)) return false;
        if (hasFloor) return true;
        // Its farthest corner decides whether it reaches past the hole's old edge, into the new ring.
        int minX = SectionPos.sectionToBlockCoord(chunkX) - holeX;
        int minZ = SectionPos.sectionToBlockCoord(chunkZ) - holeZ;
        int farX = Math.abs(minX) > Math.abs(minX + 15) ? minX : minX + 15;
        int farZ = Math.abs(minZ) > Math.abs(minZ + 15) ? minZ : minZ + 15;
        return !isInside(farX, farZ, scanFromRadiusX, scanFromRadiusZ);
    }

    /**
     * Removes up to {@link #blocksPerTick} queued blocks. Up to the fully dug radius it waits for any
     * chunk that isn't loaded; past it, it drops blocks in unloaded chunks, which are dug out when
     * they load again ({@link #catchUpStep}).
     */
    public void removeQueuedBlocks(ServerLevel level) {
        Iterator<BlockPos> it = blocksToRemove.iterator();
        for (int i = 0; i < blocksPerTick && it.hasNext(); i++) {
            BlockPos pos = it.next();
            LevelChunk chunk = chunkToScan(level, pos.getX(), pos.getZ());
            if (chunk == null && !digLoadedOnly) break;
            it.remove();
            if (chunk == null) continue;
            BlockState state = chunk.getBlockState(pos);
            if (!state.isAir() && state.getDestroySpeed(level, pos) >= 0 && !(collapsing() && HoleCollapse.isBuilt(state))) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), SET_BLOCK_FLAGS);
            }
        }
        setDirty();
    }

    // ---- Sweeping and catching up ----

    /**
     * Does one tick's share of the shaft sweep, which goes over the whole hole after each expansion
     * and removes anything that ended up inside it (blocks placed by players, falling sand, and so on).
     * <p>
     * It walks the chunk sections overlapping the hole, one chunk column at a time from the floor up,
     * and stops for the tick after {@link #SWEEP_SECTIONS_PER_TICK} sections that hold blocks.
     * Sections that are all air (most of a dug-out hole) and chunks that aren't loaded are skipped.
     * Nothing can change in an unloaded chunk, and the expansion queue loads the ones it needs.
     * Past the fully dug radius it only walks {@link #scanChunks}. Sets {@link #sweepCursor} to -1 when
     * the sweep is done.
     */
    public void sweepStep(ServerLevel level) {
        if (digLoadedOnly && scanChunks == null) {
            buildScanChunks(); // after a restart
            sweepCursor = 0;
        }
        int bottomY = Math.max(level.getMinY(), holeY - holeDepth);
        int topY = Math.min(level.getMaxY(), holeY + CLEAR_HEIGHT_ABOVE);
        int minChunkX = SectionPos.blockToSectionCoord(holeX - holeRadiusX);
        int minChunkZ = SectionPos.blockToSectionCoord(holeZ - holeRadiusZ);
        int chunksX = SectionPos.blockToSectionCoord(holeX + holeRadiusX) - minChunkX + 1;
        int chunksZ = SectionPos.blockToSectionCoord(holeZ + holeRadiusZ) - minChunkZ + 1;
        long[] chunks = digLoadedOnly ? scanChunks : null;
        int chunkCount = chunks != null ? chunks.length : chunksX * chunksZ;
        int minSectionY = SectionPos.blockToSectionCoord(bottomY);
        int sectionsY = SectionPos.blockToSectionCoord(topY) - minSectionY + 1;
        int total = chunkCount * sectionsY;

        int scanned = 0;
        int skipped = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (sweepCursor >= 0 && sweepCursor < total
                && scanned < SWEEP_SECTIONS_PER_TICK && skipped < SECTION_SKIPS_PER_TICK) {
            int chunkIndex = sweepCursor / sectionsY;
            int sectionY = minSectionY + sweepCursor % sectionsY;
            int chunkX = chunks != null ? ChunkPos.getX(chunks[chunkIndex]) : minChunkX + chunkIndex % chunksX;
            int chunkZ = chunks != null ? ChunkPos.getZ(chunks[chunkIndex]) : minChunkZ + chunkIndex / chunksX;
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
            sweepSection(level, chunk, section, chunkX, sectionY, chunkZ, bottomY, topY, pos);
        }
        if (sweepCursor >= total) {
            sweepCursor = -1;
            settleBuilds(level);
        }
        setDirty();
    }

    /** Past the fully dug radius, queues each chunk that loads inside the hole to be dug out. */
    private void collectNewlyLoadedChunks(Settings settings) {
        boolean pastFullyDug = holeGenerated && radius() > settings.fullyDugRadius();
        for (Long pos = LoadedChunks.pollNewlyLoaded(); pos != null; pos = LoadedChunks.pollNewlyLoaded()) {
            if (pastFullyDug && reachesInto(ChunkPos.getX(pos), ChunkPos.getZ(pos))) {
                catchUp.add(pos);
            }
        }
    }

    /** Queues a chunk to be dug out to the hole's current size. Chunks are queued automatically as they load. */
    public void queueCatchUp(ChunkPos chunk) {
        catchUp.add(chunk.pack());
    }

    public boolean hasCatchUpQueued() {
        return !catchUp.isEmpty();
    }

    /**
     * Does one tick's share of digging out the chunks in {@link #catchUp}: everything inside the hole's
     * current outline, from its floor to the top of the shaft, like the sweep but one chunk at a time.
     * This is how the hole looks full-size past the fully dug radius: chunks it grew past while they
     * were unloaded are dug out as they load, usually at the edge of view distance, well before a player
     * gets close.
     */
    public void catchUpStep(ServerLevel level) {
        int bottomY = Math.max(level.getMinY(), holeY - holeDepth);
        int topY = Math.min(level.getMaxY(), holeY + CLEAR_HEIGHT_ABOVE);
        int minSectionY = SectionPos.blockToSectionCoord(bottomY);
        int sectionsY = SectionPos.blockToSectionCoord(topY) - minSectionY + 1;
        long deadline = System.nanoTime() + CATCH_UP_NANOS_PER_TICK;
        boolean outOfTime = false;
        int skipped = 0;
        int waiting = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (!catchUp.isEmpty() && !outOfTime && skipped < SECTION_SKIPS_PER_TICK) {
            long chunkPos = catchUp.iterator().next();
            int chunkX = ChunkPos.getX(chunkPos);
            int chunkZ = ChunkPos.getZ(chunkPos);
            LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
            if (chunk == null) {
                catchUp.remove(chunkPos);
                catchUpSection = 0;
                if (LoadedChunks.isLoaded(chunkPos)) {
                    // Still finishing loading: try again after the others.
                    catchUp.add(chunkPos);
                    if (++waiting >= catchUp.size()) break;
                }
                skipped++;
                continue;
            }
            while (catchUpSection < sectionsY && !outOfTime && skipped < SECTION_SKIPS_PER_TICK) {
                int sectionY = minSectionY + catchUpSection++;
                LevelChunkSection section = chunk.getSection(level.getSectionIndexFromSectionY(sectionY));
                if (section.hasOnlyAir()) {
                    skipped++;
                    continue;
                }
                sweepSection(level, chunk, section, chunkX, sectionY, chunkZ, bottomY, topY, pos);
                outOfTime = System.nanoTime() > deadline;
            }
            if (catchUpSection < sectionsY) break; // out of budget part-way through this chunk
            catchUp.remove(chunkPos);
            catchUpSection = 0;
            settleBuilds(level);
        }
    }

    /**
     * Removes the removable blocks of one chunk section that are inside the hole and between bottomY and
     * topY.
     * <p>
     * Sections can hold thousands of blocks to remove, so this doesn't go through {@code level.setBlock}
     * for each one (about a microsecond each: the 4,096 blocks of a solid section would take several
     * milliseconds). It writes air straight into the section and does the follow-up work once per column
     * instead of once per block: the heightmaps, the sky light sources and a light check at the column's
     * highest removed block, which re-lights the column. Clients get the changes as usual. Blocks that need
     * more than that (block entities like chests, blocks that give off light, villager workstations and
     * other points of interest) still go through {@code setBlock}.
     */
    private void sweepSection(ServerLevel level, LevelChunk chunk, LevelChunkSection section, int chunkX, int sectionY, int chunkZ,
                              int bottomY, int topY, BlockPos.MutableBlockPos pos) {
        int baseX = SectionPos.sectionToBlockCoord(chunkX);
        int baseY = SectionPos.sectionToBlockCoord(sectionY);
        int baseZ = SectionPos.sectionToBlockCoord(chunkZ);
        int fromY = Math.max(bottomY, baseY) - baseY;
        int toY = Math.min(topY, baseY + 15) - baseY;
        // The highest block removed in each column, indexed lx * 16 + lz; MIN_VALUE where none was.
        int[] topRemoved = sweepTops;
        Arrays.fill(topRemoved, Integer.MIN_VALUE);
        boolean changed = false;
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                if (!isInside(baseX + lx - holeX, baseZ + lz - holeZ, holeRadiusX, holeRadiusZ)) continue;
                for (int ly = fromY; ly <= toY; ly++) {
                    BlockState state = section.getBlockState(lx, ly, lz);
                    if (state.isAir()) continue;
                    pos.set(baseX + lx, baseY + ly, baseZ + lz);
                    if (state.getDestroySpeed(level, pos) < 0) continue;
                    if (keepsForCollapse(pos, state)) continue;
                    if (state.hasBlockEntity() || state.getLightEmission(level, pos) > 0 || PoiTypes.hasPoi(state)) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), SET_BLOCK_FLAGS);
                        continue;
                    }
                    section.setBlockState(lx, ly, lz, Blocks.AIR.defaultBlockState());
                    level.getChunkSource().blockChanged(pos);
                    topRemoved[lx * 16 + lz] = baseY + ly;
                    changed = true;
                }
            }
        }
        if (!changed) return;

        LevelLightEngine light = level.getChunkSource().getLightEngine();
        if (section.hasOnlyAir()) {
            light.updateSectionStatus(SectionPos.of(chunkX, sectionY, chunkZ), true);
        }
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int y = topRemoved[lx * 16 + lz];
                if (y == Integer.MIN_VALUE) continue;
                // Each of these only changes if the column's top block went, and then looks down for the new top.
                for (Map.Entry<Heightmap.Types, Heightmap> heightmap : chunk.getHeightmaps()) {
                    heightmap.getValue().update(lx, y, lz, Blocks.AIR.defaultBlockState());
                }
                chunk.getSkyLightSources().update(chunk, lx, y, lz);
                light.checkBlock(pos.set(baseX + lx, y, baseZ + lz));
            }
        }
        chunk.markUnsaved();
    }

    // ---- Player builds ----

    private static boolean collapsing() {
        return HoleConfig.current().collapseBuilds();
    }

    /**
     * Whether the hole should leave this block for {@link HoleCollapse} rather than eat it: it's a built
     * block and the rule is on. If so, remembers it to check once the current pass is done.
     */
    private boolean keepsForCollapse(BlockPos pos, BlockState state) {
        if (!collapsing() || !HoleCollapse.isBuilt(state)) return false;
        if (collapseCandidates.size() < MAX_COLLAPSE_CANDIDATES) collapseCandidates.add(pos.immutable());
        return true;
    }

    /** Collapses the built blocks found since the last check that nothing outside the hole holds up. */
    private void settleBuilds(ServerLevel level) {
        if (collapseCandidates.isEmpty()) return;
        List<BlockPos> candidates = new ArrayList<>(collapseCandidates);
        collapseCandidates.clear();
        int collapsed = HoleCollapse.settle(level, this, candidates);
        if (collapsed > 0) LOGGER.debug("{} built blocks collapsed into the hole", collapsed);
    }

    /** Whether the column at (x, z) is inside the hole's current outline. */
    public boolean isInsideOutline(int x, int z) {
        return isInside(x - holeX, z - holeZ, holeRadiusX, holeRadiusZ);
    }

    // ---- Geometry ----

    /** Air is already gone, and unbreakable blocks (bedrock, end portal frames...) are left alone. */
    private static boolean isRemovable(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return !state.isAir() && state.getDestroySpeed(level, pos) >= 0;
    }

    /** Whether the column at offset (dx, dz) from the centre is inside an ellipse with radii (rx, rz). */
    private static boolean isInside(int dx, int dz, int rx, int rz) {
        if (rx <= 0 || rz <= 0) return false;
        return ((double) dx * dx) / ((double) rx * rx) + ((double) dz * dz) / ((double) rz * rz) <= 1.0;
    }

    /** The largest dz for which (dx, dz) is inside the ellipse, or -1 if no column at this dx is. */
    private static int halfWidth(int dx, int rx, int rz) {
        if (!isInside(dx, 0, rx, rz)) return -1;
        double rest = 1.0 - ((double) dx * dx) / ((double) rx * rx);
        int half = (int) Math.floor(rz * Math.sqrt(Math.max(0.0, rest)));
        // Floating-point rounding can put the estimate one off either way.
        while (half > 0 && !isInside(dx, half, rx, rz)) half--;
        while (isInside(dx, half + 1, rx, rz)) half++;
        return half;
    }

    // ---- Saving ----

    private static TheHole fromTag(CompoundTag tag) {
        TheHole data = new TheHole();
        data.holeGenerated = tag.getBooleanOr("HoleGenerated", false);
        data.holeX = tag.getIntOr("holeX", 0);
        data.holeY = tag.getIntOr("holeY", 0);
        data.holeZ = tag.getIntOr("holeZ", 0);
        // Saves from before the gradual sweep stored a needsShaftClear flag instead of a cursor.
        data.sweepCursor = tag.getIntOr("sweepCursor", tag.getBooleanOr("needsShaftClear", false) ? 0 : -1);
        data.scanPhase = tag.getIntOr("scanPhase", SCAN_NONE);
        data.scanCursor = tag.getIntOr("scanCursor", 0);
        data.scanFromRadiusX = tag.getIntOr("scanFromRadiusX", 0);
        data.scanFromRadiusZ = tag.getIntOr("scanFromRadiusZ", 0);
        data.scanFromDepth = tag.getIntOr("scanFromDepth", 0);
        data.digLoadedOnly = tag.getBooleanOr("digLoadedOnly", false);
        data.stoppedAtStage = tag.getStringOr("stoppedAtStage", "");
        // Saves from before stages were data files have a radius but no stage: treat them as not stopped.
        data.stoppedAtRadius = data.stoppedAtStage.isEmpty() ? -1 : tag.getIntOr("stoppedAtRadius", -1);
        data.stoppedTicks = tag.getIntOr("stoppedTicks", 0);
        for (String flag : tag.getStringOr("storyFlags", "").split(",")) {
            if (!flag.isEmpty()) data.storyFlags.add(flag);
        }
        for (String stage : tag.getStringOr("passedStages", "").split(",")) {
            if (!stage.isEmpty()) data.passedStages.add(stage);
        }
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
        tag.putInt("sweepCursor", sweepCursor);
        tag.putInt("scanPhase", scanPhase);
        tag.putInt("scanCursor", scanCursor);
        tag.putInt("scanFromRadiusX", scanFromRadiusX);
        tag.putInt("scanFromRadiusZ", scanFromRadiusZ);
        tag.putInt("scanFromDepth", scanFromDepth);
        tag.putBoolean("digLoadedOnly", digLoadedOnly);
        tag.putString("stoppedAtStage", stoppedAtStage);
        tag.putInt("stoppedAtRadius", stoppedAtRadius);
        tag.putInt("stoppedTicks", stoppedTicks);
        tag.putString("storyFlags", String.join(",", storyFlags));
        tag.putString("passedStages", String.join(",", passedStages));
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
